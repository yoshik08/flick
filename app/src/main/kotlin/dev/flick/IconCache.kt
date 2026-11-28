package dev.flick

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import java.io.File

/**
 * App icons decoded once at display size as HARDWARE bitmaps (no decode or texture upload on the hot
 * path). Memory: LRU keyed by app + version (an update never shows a stale icon). Disk: PNG per app
 * version, so a cold process never asks PackageManager to render icons for the suggestions.
 */
internal object IconCache {
    /**
     * SPEC: ~60 icons. HARDWARE bitmaps live in DMA-BUF, which `dumpsys meminfo` does NOT count in Flick's
     * PSS: each 168 px icon is ~113 KB, so 60 = ~6.8 MB on top of the reported PSS. The most-used ones are
     * preloaded; the rest decode from the disk cache in ~2 ms when first shown.
     *
     * v1.1: 60/48 → 100/96. The target phone has 89 launchable apps, so every real icon is resident
     * before the gesture and none pops in from a placeholder while typing (~+4 MB DMA-BUF, not PSS).
     * Memory pressure still trims to the 8 suggestions (onTrimMemory).
     */
    private const val MAX_ICONS = 100
    const val PRELOAD_LIMIT = 96

    private val mem = LruCache<String, Bitmap>(MAX_ICONS)
    private lateinit var app: Context
    private lateinit var dir: File
    @Volatile private var ready = false
    private var iconPx = 0
    private var dpi = 0

    /** Main thread: new icons arrived (panel bumps a state counter to redraw placeholders). */
    @Volatile var onLoaded: (() -> Unit)? = null

    /** Io thread (does file-system work). */
    fun init(context: Context) {
        app = context
        dir = File(context.cacheDir, "icons").apply { mkdirs() }
        iconPx = context.resources.getDimensionPixelSize(R.dimen.flick_icon)
        dpi = context.resources.displayMetrics.densityDpi
        ready = true
    }

    /** Main thread. Null = not loaded yet; call [request]. */
    fun get(e: AppEntry): Bitmap? = mem.get(memKey(e))

    /** Main thread. Loads off-thread and calls [onLoaded] on main when done. */
    fun request(e: AppEntry) {
        if (mem.get(memKey(e)) != null) return
        Io.handler.post {
            // Several placeholders may ask for the same icon before it lands: load it once.
            // (Not `load()?.let { mem.put() } ?: return`: put() returns the PREVIOUS value, null for a new icon.)
            val k = memKey(e)
            if (mem.get(k) == null) {
                val b = load(e) ?: return@post
                mem.put(k, b)
            }
            Io.main.post { onLoaded?.invoke() }
        }
    }

    /** Io thread: make these drawable before they're needed. */
    fun preload(entries: List<AppEntry>) {
        var loaded = 0
        for (e in entries) {
            if (mem.get(memKey(e)) == null) load(e)?.let { mem.put(memKey(e), it); loaded++ }
        }
        if (loaded > 0) Io.main.post { onLoaded?.invoke() }
    }

    /** Memory pressure: keep only what the next instant open draws. */
    fun trimTo(keep: List<AppEntry>) {
        val kept = keep.mapNotNull { e -> mem.get(memKey(e))?.let { memKey(e) to it } }
        mem.evictAll()
        for ((k, b) in kept) mem.put(k, b)
    }

    fun pruneDisk(live: List<AppEntry>) {
        if (!ready) return
        val names = live.mapTo(HashSet()) { memKey(it) }
        dir.listFiles()?.forEach { if (it.name !in names) it.delete() }
    }

    /** Never throws: an icon that can't be loaded is a placeholder, not a crash in the shared process. */
    private fun load(e: AppEntry): Bitmap? {
        if (!ready) return null
        return try {
            loadOrThrow(e)
        } catch (t: RuntimeException) {
            android.util.Log.w(Perf.TAG, "icon ${e.component}: $t")
            null
        } catch (t: OutOfMemoryError) {
            null
        }
    }

    private fun loadOrThrow(e: AppEntry): Bitmap? {
        val f = File(dir, memKey(e))
        if (f.exists()) {
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE })?.let { return it }
        }
        if (e.version == 0) return null // synthetic benchmark entry
        val launcher = app.getSystemService(LauncherApps::class.java)
        val info = launcher.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(e.component), e.user)
            ?: return null
        val soft = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
        info.getBadgedIcon(dpi).apply { setBounds(0, 0, iconPx, iconPx) }.draw(Canvas(soft))
        runCatching { f.outputStream().use { soft.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val hw = soft.copy(Bitmap.Config.HARDWARE, false)
        soft.recycle()
        return hw
    }

    /** Memory key == disk file name: app + version. */
    private fun memKey(e: AppEntry) = "${e.key.hashCode()}_${e.version}.png"
}
