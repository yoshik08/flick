package dev.flick

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.SystemClock
import android.os.Trace
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal class AppEntry(
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    /** Changes when the app is updated (its install dir changes); keys the disk icon cache. */
    val version: Int,
    val match: MatchKey,
) {
    /** One row object per app, reused across keystrokes so unchanged rows skip recomposition. */
    val hit: Hit by lazy(LazyThreadSafetyMode.NONE) { Hit(key, label, app = this) { s -> s.launchApp(this) } }
}

/**
 * The in-memory app index (Apps plugin). Lives in the service process, loaded before any gesture:
 * 1. a compact on-disk snapshot (no PackageManager on a cold start's hot path), then
 * 2. a refresh from LauncherApps (work profile included), then
 * 3. LauncherApps.Callback keeps it fresh.
 * Readers get an immutable list swapped atomically; all loading happens on the Io thread.
 *
 * vNext robustness: start is idempotent with one worker in flight and is retried with backoff after an
 * expected failure (it used to set `started` before the work and never try again). The callback is
 * registered once, BEFORE the first LauncherApps query, so a package change during init is replayed
 * after it on the same thread. Bad snapshot rows are skipped; an unreadable snapshot is rebuilt from
 * LauncherApps; a failing LauncherApps query keeps the snapshot that was already published.
 */
internal object SearchIndex {
    const val SUGGESTIONS = 8

    enum class State { IDLE, LOADING, READY, DEGRADED, FAILED }

    @Volatile var apps: List<AppEntry> = emptyList()
        private set
    @Volatile var suggestions: List<AppEntry> = emptyList()
        private set
    @Volatile var imeHeightPx = 0
        private set
    @Volatile var state = State.IDLE
        private set
    @Volatile var lastError: String? = null
        private set

    private var listener: (() -> Unit)? = null // main thread only
    private val loading = AtomicBoolean(false)
    @Volatile private var attempts = 0
    @Volatile private var callbackRegistered = false
    private var padding = 0
    @Volatile private var appContext: Context? = null

    fun setListener(l: (() -> Unit)?) {
        listener = l
    }

    /**
     * Safe to call any number of times from any thread. Called from EVERY way Flick's process can be
     * entered (assistant service onReady, session service, session, Settings): v1.3.0 only started it from
     * the service's onReady, but Android can create and show the session without that service being ready
     * (e.g. right after an update, before it rebinds), which left the index empty: "Loading your apps…".
     */
    fun start(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        ensureLoaded()
    }

    /** Main thread, on every show: start/retry anything that isn't loaded (off the hot path, on Io). */
    fun retryIfNeeded() {
        when {
            state == State.IDLE || state == State.FAILED || state == State.DEGRADED -> ensureLoaded()
            loading.get() && SystemClock.elapsedRealtime() - loadStartedAt > 15_000 ->
                Diag.note("index load still running after ${(SystemClock.elapsedRealtime() - loadStartedAt) / 1000}s")
        }
    }

    @Volatile private var loadStartedAt = 0L

    private fun ensureLoaded() {
        val app = appContext ?: return
        if (state == State.READY) return
        if (!loading.compareAndSet(false, true)) return // one worker in flight
        loadStartedAt = SystemClock.elapsedRealtime()
        state = if (apps.isEmpty()) State.LOADING else state
        Io.handler.post {
            Trace.beginSection("Flick.indexStart")
            Io.urgent(true) // a swipe may be waiting for this (cold start); lowered once the panel can be drawn
            try {
                load(app)
            } catch (t: Throwable) {
                // Anything at all: record it (dumpsys + Settings → Status) and retry, never leave "loading".
                Log.e(Perf.TAG, "index load failed", t)
                fail("index load: $t")
            } finally {
                Io.urgent(false)
                loading.set(false)
                Trace.endSection()
            }
            if (state == State.FAILED || state == State.DEGRADED) scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        val n = ++attempts
        if (n > 6) return // ~2 min of backoff; the next show retries again
        val delay = (1000L shl (n - 1)).coerceAtMost(30_000L)
        Io.main.postDelayed({ ensureLoaded() }, delay)
    }

    /** Main thread, per keystroke. */
    fun search(query: CharSequence, limit: Int): List<AppEntry> {
        val now = System.currentTimeMillis()
        return Matcher.rank(query, apps, { it.match }, { Frecency.value(it.key, now) }, limit)
    }

    /** Main thread, after a launch. */
    fun recordLaunch(entry: AppEntry) {
        val app = appContext ?: return
        Frecency.record(app, entry.key)
        Io.handler.post { recomputeSuggestions(apps, notify = true) } // read on Io: a queued refresh may replace it first
    }

    fun rememberImeHeight(px: Int) {
        if (px <= 0 || px == imeHeightPx) return
        imeHeightPx = px
        appContext?.let { prefs(it).edit().putInt(KEY_IME, px).apply() }
    }

    /** Benchmarks only (DebugReceiver): pad the index with synthetic entries to reach [total]. */
    fun debugPad(total: Int) {
        val app = appContext ?: return
        Io.handler.post {
            padding = total
            safely("debugPad") { publish(app, queryLauncher(app)) }
        }
    }

    // ---- Io thread below ----

    private fun load(app: Context) {
        val t = System.nanoTime()
        safely("icon cache") { IconCache.init(app) }
        safely("prefs") { imeHeightPx = prefs(app).getInt(KEY_IME, 0) }
        safely("frecency") { Frecency.load(app) }
        safely("plugins") { PluginRegistry.ensureLoaded(app) }
        safely("features") { Features.ensureLoaded(app) }
        registerCallbackOnce(app)
        val snap = if (apps.isEmpty()) readSnapshot(app) else apps // a retry keeps what's already live
        if (snap.isNotEmpty() && snap !== apps) publish(app, snap)
        if (snap.isNotEmpty()) Io.urgent(false) // apps + suggestion icons are live: the rest is housekeeping
        // OxygenOS's memory guard (Athena) kills this process every few minutes on the Nord 4 and the system
        // restarts it. Loading 93 labels meant creating 93 AssetManagers (~1 s of Io, every restart); an app
        // whose install dir is unchanged keeps its snapshot label, unless the system locale changed.
        val reuse = reusableLabels(app, snap)
        val fresh = try {
            queryLauncher(app, reuse)
        } catch (e: RuntimeException) {
            // Keep the snapshot (if any) usable and retry later.
            if (snap.isNotEmpty()) degrade("launcher query: $e") else fail("launcher query: $e")
            return
        }
        if (fresh.isEmpty() && snap.isNotEmpty()) {
            degrade("launcher returned no apps; keeping the snapshot")
            return
        }
        if (fingerprint(fresh) != fingerprint(snap)) {
            publish(app, fresh)
            writeSnapshot(app, fresh)
        }
        if (reuse.isEmpty()) labelsLoaded(app)
        state = State.READY
        lastError = null
        attempts = 0
        Io.main.post { listener?.invoke() } // the panel drops any "loading" text even when nothing changed
        Log.i(Perf.TAG, "index apps=${apps.size} snapshot=${snap.size} ms=${(System.nanoTime() - t) / 1_000_000}")
    }

    private fun registerCallbackOnce(app: Context) {
        if (callbackRegistered) return
        try {
            app.getSystemService(LauncherApps::class.java).registerCallback(callback, Io.handler)
            callbackRegistered = true
        } catch (e: RuntimeException) {
            Log.w(Perf.TAG, "registerCallback: $e") // the retry registers it
        }
    }

    private fun fingerprint(list: List<AppEntry>) = list.map { it.key + it.label + it.version }

    private fun fail(msg: String) {
        lastError = msg
        state = if (apps.isNotEmpty()) State.DEGRADED else State.FAILED
        Diag.note("index $state: $msg")
        Io.main.post { listener?.invoke() } // the panel shows a recoverable state instead of nothing
    }

    private fun degrade(msg: String) {
        lastError = msg
        state = State.DEGRADED
        Diag.note("index DEGRADED: $msg")
    }

    private inline fun safely(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.w(Perf.TAG, "index $what failed: $e")
        }
    }

    private fun publish(app: Context, list: List<AppEntry>) {
        val padded = if (padding > list.size) list + synthetic(padding - list.size, list.firstOrNull()?.user) else list
        apps = padded
        // Core first: suggestions (their icons load before they're published) and the panel.
        recomputeSuggestions(padded, notify = false)
        Io.main.post { listener?.invoke() }
        // Then, as separate Io work, everything that must not delay the core snapshot.
        AskAi.requestRefresh(app) // skipped while Ask AI is off; drops itself if overtaken
        Io.handler.post {
            // Shape every label now so typing finds them in the text layout cache (TextWarmup).
            safely("text warmup") { TextWarmup.run(app, apps.map { it.label } + AskAi.PROVIDERS.map { "Ask ${it.name}" }) }
            // Then the most-used apps, so likely results don't pop in while typing.
            val now = System.currentTimeMillis()
            safely("icon preload") {
                IconCache.preload(apps.filter { it.version != 0 }.sortedByDescending { Frecency.value(it.key, now) }.take(IconCache.PRELOAD_LIMIT))
            }
        }
    }

    private fun recomputeSuggestions(list: List<AppEntry>, notify: Boolean) {
        val now = System.currentTimeMillis()
        val next = list.sortedWith(compareByDescending<AppEntry> { Frecency.value(it.key, now) }.thenBy { it.match.norm })
            .take(SUGGESTIONS)
        // Suggestions must be drawable on frame 1: load their icons BEFORE publishing them.
        safely("suggestion icons") { IconCache.preload(next) }
        suggestions = next
        if (notify) Io.main.post { listener?.invoke() }
    }

    /** Labels are localized: reuse [candidates] only if every label was loaded under the current locale. */
    private fun reusableLabels(app: Context, candidates: List<AppEntry>): List<AppEntry> =
        if (prefs(app).getString(KEY_LABEL_LOCALE, null) == localeTag(app)) candidates else emptyList()

    private fun labelsLoaded(app: Context) = prefs(app).edit().putString(KEY_LABEL_LOCALE, localeTag(app)).apply()
    private fun localeTag(app: Context) = app.resources.configuration.locales.toLanguageTags()

    /**
     * Throws if LauncherApps itself fails; a single unavailable profile (quiet/locked) is skipped.
     * [reuse]: entries whose label is still valid when key and install dir match (no resource load for them).
     */
    private fun queryLauncher(app: Context, reuse: List<AppEntry> = emptyList()): List<AppEntry> {
        val launcher = app.getSystemService(LauncherApps::class.java)
        val users = app.getSystemService(UserManager::class.java)
        val known = if (reuse.isEmpty()) emptyMap() else reuse.associateBy { it.key }
        return launcher.profiles.flatMap { user ->
            try {
                val serial = users.getSerialNumberForUser(user)
                launcher.getActivityList(null, user)
                    .filter { it.componentName.packageName != app.packageName }
                    .map { info ->
                        val c = info.componentName
                        val k = key(c, serial)
                        val version = info.applicationInfo.sourceDir.hashCode()
                        known[k]?.takeIf { it.version == version && it.user == user } ?: run {
                            val label = info.label.toString() // loads that app's resources
                            AppEntry(k, label, c, user, version, MatchKey.of(label))
                        }
                    }
            } catch (e: RuntimeException) {
                Log.w(Perf.TAG, "profile $user unavailable: $e")
                emptyList()
            }
        }.sortedBy { it.match.norm }
    }

    private fun readSnapshot(app: Context): List<AppEntry> {
        val f = File(app.filesDir, SNAPSHOT)
        val lines = IndexFiles.readLines(f) ?: return emptyList() // unreadable: LauncherApps rebuilds it
        val users = app.getSystemService(UserManager::class.java)
        val bySerial = HashMap<Long, UserHandle?>() // one binder call per profile, not per app
        var bad = 0
        val out = lines.mapNotNull { line ->
            val r = IndexFiles.parseSnapshotLine(line) ?: run { bad++; return@mapNotNull null }
            val user = bySerial.getOrPut(r.serial) {
                try { users.getUserForSerialNumber(r.serial) } catch (e: RuntimeException) { null }
            } ?: return@mapNotNull null
            val c = ComponentName(r.pkg, r.cls)
            AppEntry(key(c, r.serial), r.label, c, user, r.version, MatchKey.of(r.label))
        }
        if (bad > 0) Diag.note("snapshot: skipped $bad unreadable rows of ${lines.size}")
        return out
    }

    private fun writeSnapshot(app: Context, list: List<AppEntry>) {
        val users = app.getSystemService(UserManager::class.java)
        val rows = list.asSequence().mapNotNull { e ->
            val serial = try { users.getSerialNumberForUser(e.user) } catch (ex: RuntimeException) { return@mapNotNull null }
            IndexFiles.snapshotLine(IndexFiles.SnapshotRow(e.component.packageName, e.component.className, serial, e.version, e.label))
        }
        if (IndexFiles.writeLines(File(app.filesDir, SNAPSHOT), rows)) safely("icon prune") { IconCache.pruneDisk(list) }
    }

    private fun synthetic(n: Int, user: UserHandle?): List<AppEntry> {
        val u = user ?: return emptyList()
        val words = listOf("Alpha", "Bravo", "Cargo", "Delta", "Echo", "Forma", "Grid", "Halo", "Index", "Jolt", "Kilo", "Lumen", "Mango", "Nova", "Orbit")
        return (0 until n).map { i ->
            val label = "${words[i % words.size]} ${words[(i / words.size) % words.size]} $i"
            val c = ComponentName("synthetic.app$i", "Main")
            AppEntry("synthetic/$i", label, c, u, 0, MatchKey.of(label))
        }
    }

    private val callback = object : LauncherApps.Callback() {
        /** Only the [changed] packages reload their labels (one app update used to reload all of them). */
        private fun refresh(vararg changed: String) {
            val app = appContext ?: return
            try {
                val reuse = reusableLabels(app, apps.filter { it.component.packageName !in changed })
                val fresh = queryLauncher(app, reuse)
                if (fresh.isEmpty() && apps.isNotEmpty()) { // same rule as load(): never wipe a working index
                    degrade("package change: launcher returned no apps; keeping the index")
                    Io.main.post { ensureLoaded() }
                    return
                }
                if (reuse.isEmpty()) labelsLoaded(app)
                publish(app, fresh)
                writeSnapshot(app, fresh)
            } catch (e: RuntimeException) {
                degrade("package change refresh: $e")
                Io.main.post { ensureLoaded() }
            }
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackageAdded(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackageChanged(packageName: String, user: UserHandle) = refresh(packageName)
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*packageNames)
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh(*packageNames)
    }

    private fun key(c: ComponentName, serial: Long) = "${c.packageName}/${c.className}/$serial"
    private fun prefs(app: Context) = app.getSharedPreferences("flick", Context.MODE_PRIVATE)
    private const val KEY_IME = "imeHeightPx"
    private const val KEY_LABEL_LOCALE = "labelLocale"
    private const val SNAPSHOT = "apps.tsv"
}
