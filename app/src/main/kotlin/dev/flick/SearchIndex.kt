package dev.flick

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Trace
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import java.io.File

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
 */
internal object SearchIndex {
    const val SUGGESTIONS = 8

    @Volatile var apps: List<AppEntry> = emptyList()
        private set
    @Volatile var suggestions: List<AppEntry> = emptyList()
        private set
    @Volatile var imeHeightPx = 0
        private set

    private var listener: (() -> Unit)? = null // main thread only
    @Volatile private var started = false
    private var padding = 0
    private lateinit var app: Context

    fun setListener(l: (() -> Unit)?) {
        listener = l
    }

    fun start(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        Io.handler.post {
            Trace.beginSection("Flick.indexStart")
            IconCache.init(app)
            val t = System.nanoTime()
            imeHeightPx = prefs().getInt(KEY_IME, 0)
            Frecency.load(app)
            PluginRegistry.ensureLoaded(app)
            Features.ensureLoaded(app)
            val snap = readSnapshot()
            if (snap.isNotEmpty()) publish(snap)
            val fresh = queryLauncher()
            if (fresh.map { it.key + it.label + it.version } != snap.map { it.key + it.label + it.version }) {
                publish(fresh)
                writeSnapshot(fresh)
            }
            Trace.endSection()
            Log.i(Perf.TAG, "index apps=${apps.size} snapshot=${snap.size} ms=${(System.nanoTime() - t) / 1_000_000}")
            app.getSystemService(LauncherApps::class.java).registerCallback(callback, Io.handler)
        }
    }

    /** Main thread, per keystroke. */
    fun search(query: CharSequence, limit: Int): List<AppEntry> {
        val now = System.currentTimeMillis()
        return Matcher.rank(query, apps, { it.match }, { Frecency.value(it.key, now) }, limit)
    }

    /** Main thread, after a launch. */
    fun recordLaunch(entry: AppEntry) {
        Frecency.record(app, entry.key)
        val list = apps
        Io.handler.post { recomputeSuggestions(list, notify = true) }
    }

    fun rememberImeHeight(px: Int) {
        if (px <= 0 || px == imeHeightPx) return
        imeHeightPx = px
        prefs().edit().putInt(KEY_IME, px).apply()
    }

    /** Benchmarks only (DebugReceiver): pad the index with synthetic entries to reach [total]. */
    fun debugPad(total: Int) {
        if (!started) return
        Io.handler.post {
            padding = total
            publish(queryLauncher())
        }
    }

    // ---- Io thread below ----

    private fun publish(list: List<AppEntry>) {
        val padded = if (padding > list.size) list + synthetic(padding - list.size, list.firstOrNull()?.user) else list
        apps = padded
        AskAi.resolve(app, padded) // its icons are preloaded inside, before the targets are published
        recomputeSuggestions(padded, notify = false) // icons loaded before suggestions are published
        Io.main.post { listener?.invoke() }
        // Shape every label now so typing finds them in the text layout cache (TextWarmup).
        TextWarmup.run(app, padded.map { it.label } + AskAi.PROVIDERS.map { "Ask ${it.name}" })
        // Then the most-used apps, still on the Io thread, so likely results don't pop in while typing.
        val now = System.currentTimeMillis()
        IconCache.preload(
            padded.filter { it.version != 0 }.sortedByDescending { Frecency.value(it.key, now) }.take(IconCache.PRELOAD_LIMIT),
        )
    }

    private fun recomputeSuggestions(list: List<AppEntry>, notify: Boolean) {
        val now = System.currentTimeMillis()
        val next = list.sortedWith(compareByDescending<AppEntry> { Frecency.value(it.key, now) }.thenBy { it.match.norm })
            .take(SUGGESTIONS)
        // Suggestions must be drawable on frame 1: load their icons BEFORE publishing them.
        IconCache.preload(next)
        suggestions = next
        if (notify) Io.main.post { listener?.invoke() }
    }

    private fun queryLauncher(): List<AppEntry> {
        val launcher = app.getSystemService(LauncherApps::class.java)
        val users = app.getSystemService(UserManager::class.java)
        return launcher.profiles.flatMap { user ->
            val serial = users.getSerialNumberForUser(user)
            launcher.getActivityList(null, user)
                .filter { it.componentName.packageName != app.packageName }
                .map { info ->
                    val label = info.label.toString()
                    val c = info.componentName
                    AppEntry(key(c, serial), label, c, user, info.applicationInfo.sourceDir.hashCode(), MatchKey.of(label))
                }
        }.sortedBy { it.match.norm }
    }

    private fun readSnapshot(): List<AppEntry> {
        val f = File(app.filesDir, SNAPSHOT)
        if (!f.exists()) return emptyList()
        val users = app.getSystemService(UserManager::class.java)
        val bySerial = HashMap<Long, UserHandle?>() // one binder call per profile, not per app
        return f.readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size != 5) return@mapNotNull null
            val serial = p[2].toLong()
            val user = bySerial.getOrPut(serial) { users.getUserForSerialNumber(serial) } ?: return@mapNotNull null
            val c = ComponentName(p[0], p[1])
            AppEntry(key(c, serial), p[4], c, user, p[3].toInt(), MatchKey.of(p[4]))
        }
    }

    private fun writeSnapshot(list: List<AppEntry>) {
        val users = app.getSystemService(UserManager::class.java)
        val f = File(app.filesDir, SNAPSHOT)
        val tmp = File(app.filesDir, "$SNAPSHOT.tmp")
        tmp.bufferedWriter().use { w ->
            for (e in list) {
                w.append(e.component.packageName).append('\t').append(e.component.className).append('\t')
                    .append(users.getSerialNumberForUser(e.user).toString()).append('\t').append(e.version.toString()).append('\t')
                    .append(e.label.replace('\t', ' ').replace('\n', ' ')).append('\n')
            }
        }
        tmp.renameTo(f)
        IconCache.pruneDisk(list)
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
        private fun refresh() {
            val fresh = queryLauncher()
            publish(fresh)
            writeSnapshot(fresh)
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) = refresh()
        override fun onPackageAdded(packageName: String, user: UserHandle) = refresh()
        override fun onPackageChanged(packageName: String, user: UserHandle) = refresh()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
    }

    private fun key(c: ComponentName, serial: Long) = "${c.packageName}/${c.className}/$serial"
    private fun prefs() = app.getSharedPreferences("flick", Context.MODE_PRIVATE)
    private const val KEY_IME = "imeHeightPx"
    private const val SNAPSHOT = "apps.tsv"
}
