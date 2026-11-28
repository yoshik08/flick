package dev.flick

import android.content.Context
import android.content.pm.PackageManager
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
    fun search(query: String, limit: Int): List<Hit>
}

internal object AppsPlugin : Plugin {
    override val id = "apps"
    override val title = "Apps"
    override val defaultEnabled = true
    override val requiredPermissions = emptyArray<String>()
    override fun search(query: String, limit: Int): List<Hit> = SearchIndex.search(query, limit).map { it.hit }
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
 * Runs the enabled async plugins for each query. Results for a stale query, or arriving after the
 * deadline, are dropped. Sections are delivered on the main thread in the configured order.
 */
internal object PluginRunner {
    const val DEADLINE_MS = 150L

    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "flick-plugin").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val generation = AtomicInteger()

    /** Main thread. [deliver] gets the full, ordered list of non-empty sections each time one arrives. */
    fun search(query: String, deliver: (List<Section>) -> Unit) {
        val gen = generation.incrementAndGet()
        val plugins = PluginRegistry.enabled
        if (plugins.isEmpty() || query.isBlank()) {
            deliver(emptyList())
            return
        }
        // One delivery per query (one recomposition): when every plugin has answered, or at the deadline
        // with whatever arrived. Late or stale answers are dropped.
        val results = arrayOfNulls<Section>(plugins.size)
        var pending = plugins.size // main thread only
        var delivered = false
        val flush = {
            if (!delivered && gen == generation.get()) {
                delivered = true
                deliver(results.filterNotNull().filter { it.hits.isNotEmpty() })
            }
        }
        val start = SystemClock.uptimeMillis()
        plugins.forEachIndexed { i, p ->
            pool.execute {
                if (gen != generation.get()) return@execute // a newer keystroke or a hide already superseded this
                val hits = try {
                    p.search(query, PluginRegistry.limitOf(p))
                } catch (t: Throwable) {
                    Log.w(Perf.TAG, "plugin ${p.id} failed: $t")
                    emptyList()
                }
                val took = SystemClock.uptimeMillis() - start
                Io.main.post {
                    if (gen != generation.get()) return@post
                    if (delivered) {
                        Log.w(Perf.TAG, "plugin ${p.id} missed deadline: ${took}ms")
                        return@post
                    }
                    results[i] = Section(p.id, p.title, hits)
                    if (--pending == 0) flush()
                }
            }
        }
        Io.main.postDelayed(flush, DEADLINE_MS)
    }

    fun cancel() {
        generation.incrementAndGet()
    }
}
