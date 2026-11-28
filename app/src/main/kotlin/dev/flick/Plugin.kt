package dev.flick

import android.content.Context
import android.content.pm.PackageManager
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** One result row. App rows draw their icon from IconCache; other rows draw [glyph]. */
internal class Hit(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val app: AppEntry? = null,
    val glyph: Int = 0,
    val secondary: List<RowAction> = emptyList(),
    /** Long-press. Null on an app row = its App info page. */
    val onLongPress: ((FlickSession) -> Unit)? = null,
    val action: (FlickSession) -> Unit,
)

internal class RowAction(val glyph: Int, val label: String, val run: (FlickSession) -> Unit)

internal class Section(val pluginId: String, val title: String, val hits: List<Hit>)

/**
 * The only abstraction in Flick (CLAUDE.md #5). Apps is synchronous on the main thread; every other
 * plugin runs off the main thread with a deadline, and a crash or timeout only empties its own section.
 */
internal interface Plugin {
    val id: String
    val title: String
    val defaultEnabled: Boolean
    val requiredPermissions: Array<String>
    /** Off the main thread. [cancel] fires when the query is superseded; ContentResolver queries take it. */
    fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit>
}

internal object AppsPlugin : Plugin {
    override val id = "apps"
    override val title = "Apps"
    override val defaultEnabled = true
    override val requiredPermissions = emptyArray<String>()
    override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> = search(query, limit)
    fun search(query: String, limit: Int): List<Hit> = SearchIndex.search(query, limit).map { it.hit }
}

/** Static description of an optional plugin. Creating it is deferred until it's enabled. */
internal class PluginInfo(val id: String, val title: String, val permissions: Array<String>, val rationale: String, val limit: Int)

/**
 * Which plugins are on, and their order. Read from prefs on the Io thread at service start; changed only
 * from SettingsActivity (same process). A disabled plugin is never instantiated.
 */
internal object PluginRegistry {
    val optional = listOf(
        PluginInfo("contacts", "Contacts", arrayOf(android.Manifest.permission.READ_CONTACTS), "Find people by name and call or message them.", 2),
        PluginInfo("settings", "Settings", emptyArray(), "Jump straight to a settings screen.", 2),
        PluginInfo("files", "Files", arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES, android.Manifest.permission.READ_MEDIA_VIDEO, android.Manifest.permission.READ_MEDIA_AUDIO), "Find your photos, videos and music by name.", 3),
        PluginInfo("web", "Web search", emptyArray(), "Search the web in your browser.", 1),
        PluginInfo("play", "Play Store", emptyArray(), "Search the Play Store.", 1),
    )

    @Volatile var enabled: List<Plugin> = emptyList()
        private set
    @Volatile var order: List<String> = optional.map { it.id }
        private set
    @Volatile private var on: Set<String> = emptySet()
    private lateinit var app: Context
    @Volatile private var loaded = false

    /** SettingsActivity / DebugReceiver: load now if the service hasn't yet (not the hot path). */
    @Synchronized fun ensureLoaded(context: Context) {
        if (!loaded) load(context)
    }

    /** Io thread, at service start. */
    @Synchronized fun load(context: Context) {
        loaded = true
        app = context.applicationContext
        val p = prefs()
        on = p.getStringSet(KEY_ON, emptySet())!!.toSet()
        val saved = p.getString(KEY_ORDER, null)?.split(',')?.filter { id -> optional.any { it.id == id } }
        order = (saved.orEmpty() + optional.map { it.id }).distinct()
        rebuild()
    }

    fun isOn(id: String) = id in on

    /** Main thread (SettingsActivity). Caller has already obtained any permissions. */
    fun setOn(id: String, enable: Boolean) {
        on = if (enable) on + id else on - id
        prefs().edit().putStringSet(KEY_ON, on).apply()
        rebuild()
    }

    fun move(id: String, delta: Int) {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i < 0 || i == j) return
        list.add(j, list.removeAt(i))
        order = list
        prefs().edit().putString(KEY_ORDER, list.joinToString(",")).apply()
        rebuild()
    }

    fun hasPermissions(info: PluginInfo) =
        info.permissions.all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun rebuild() {
        enabled = order.filter { it in on }.mapNotNull { id ->
            val info = optional.first { it.id == id }
            // A plugin whose permission was revoked in system settings stays off instead of crashing.
            if (!hasPermissions(info)) null else create(id, info)
        }
    }

    /** The only place plugin classes are referenced: nothing loads until a plugin is switched on. */
    private fun create(id: String, info: PluginInfo): Plugin? = when (id) {
        "contacts" -> ContactsPlugin(app, info)
        "settings" -> SettingsPlugin(app, info)
        "files" -> FilesPlugin(app, info)
        "web" -> WebPlugin(app, info)
        "play" -> PlayStorePlugin(app, info)
        else -> null
    }

    fun limitOf(p: Plugin) = optional.firstOrNull { it.id == p.id }?.limit ?: 2

    private fun prefs() = app.getSharedPreferences("plugins", Context.MODE_PRIVATE)
    private const val KEY_ON = "on"
    private const val KEY_ORDER = "order"
}

/**
 * Runs the enabled async plugins for each query. One delivery per query (one recomposition): when every
 * plugin has answered, or at the deadline with whatever arrived. Deliveries carry their query so the
 * panel can refuse anything that isn't for the text currently in the field.
 *
 * vNext scheduling: each plugin has a lane with at most ONE search running. A keystroke while it runs
 * cancels that (now stale) search through its CancellationSignal and queues only the latest query;
 * intermediate queries are dropped instead of piling up on the pool.
 */
internal object PluginRunner {
    const val DEADLINE_MS = 150L

    /** Production: [DEADLINE_MS]. Tests raise it so a gated provider, not the clock, decides the timing. */
    @Volatile internal var deadlineMs = DEADLINE_MS

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "flick-plugin").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val generation = AtomicInteger()

    private class Job(val plugin: Plugin, val query: String, val gen: Int, val onResult: (List<Hit>) -> Unit)
    private class Lane {
        var running: CancellationSignal? = null
        var next: Job? = null
    }

    /** Main thread only. */
    private val lanes = HashMap<String, Lane>()

    /** Main thread. [deliver] gets (query, ordered non-empty sections) at most once for this query. */
    fun search(query: String, deliver: (String, List<Section>) -> Unit) {
        val gen = generation.incrementAndGet()
        val plugins = PluginRegistry.enabled
        if (plugins.isEmpty() || query.isBlank()) {
            deliver(query, emptyList())
            return
        }
        val results = arrayOfNulls<Section>(plugins.size)
        var pending = plugins.size // main thread only
        var delivered = false
        val flush = {
            if (!delivered && gen == generation.get()) {
                delivered = true
                deliver(query, results.filterNotNull().filter { it.hits.isNotEmpty() })
            }
        }
        val start = SystemClock.uptimeMillis()
        plugins.forEachIndexed { i, p ->
            submit(Job(p, query, gen) { hits ->
                if (gen != generation.get()) return@Job
                if (delivered) {
                    Log.w(Perf.TAG, "plugin ${p.id} missed deadline: ${SystemClock.uptimeMillis() - start}ms")
                    return@Job
                }
                results[i] = Section(p.id, p.title, hits)
                if (--pending == 0) flush()
            })
        }
        Io.main.postDelayed(flush, deadlineMs)
    }

    private fun submit(job: Job) {
        val lane = lanes.getOrPut(job.plugin.id) { Lane() }
        val running = lane.running
        if (running != null) {
            lane.next = job // latest query wins; anything queued before it is dropped
            running.cancel()
            return
        }
        run(lane, job)
    }

    private fun run(lane: Lane, job: Job) {
        val signal = CancellationSignal()
        lane.running = signal
        pool.execute {
            val hits = if (job.gen != generation.get() || signal.isCanceled) {
                emptyList()
            } else {
                try {
                    job.plugin.search(job.query, PluginRegistry.limitOf(job.plugin), signal)
                } catch (e: OperationCanceledException) {
                    emptyList()
                } catch (t: Throwable) {
                    Log.w(Perf.TAG, "plugin ${job.plugin.id} failed: $t")
                    emptyList()
                }
            }
            Io.main.post {
                lane.running = null
                if (!signal.isCanceled) job.onResult(hits)
                val next = lane.next
                lane.next = null
                if (next != null && next.gen == generation.get()) run(lane, next)
            }
        }
    }

    /** Main thread: hide, or a new session. Drops queued work and cancels running searches. */
    fun cancel() {
        generation.incrementAndGet()
        for (lane in lanes.values) {
            lane.next = null
            lane.running?.cancel()
        }
    }
}
