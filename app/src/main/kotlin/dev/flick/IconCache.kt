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
 * path). Memory: LRU of ~60 icons. Disk: PNG per app version, so a cold process never asks
 * PackageManager to render icons for the suggestions.
 */
internal object IconCache {
    /** All of this phone's ~90 launcher apps fit, so typing never shows a placeholder or pays a decode. */
    private const val MAX_ICONS = 128

    const val PRELOAD_LIMIT = MAX_ICONS - 8

    private val mem = LruCache<String, Bitmap>(MAX_ICONS)
    private val inFlight = HashSet<String>() // Io thread only
    private lateinit var app: Context
    private lateinit var dir: File
    private var iconPx = 0
    private var dpi = 0

    /** Main thread: new icons arrived (panel bumps a state counter to redraw). */
    @Volatile var onLoaded: (() -> Unit)? = null

    fun init(context: Context) {
        app = context
        dir = File(context.cacheDir, "icons").apply { mkdirs() }
        iconPx = context.resources.getDimensionPixelSize(R.dimen.flick_icon)
        dpi = context.resources.displayMetrics.densityDpi
    }

    /** Main thread. Null = not loaded yet; call [request]. */
    fun get(e: AppEntry): Bitmap? = mem.get(e.key)

    /** Main thread. Loads off-thread and calls [onLoaded] on main when done. */
    fun request(e: AppEntry) {
        if (mem.get(e.key) != null) return
        Io.handler.post {
            if (!inFlight.add(e.key)) return@post
            val b = load(e)
            inFlight.remove(e.key)
            if (b != null) {
                mem.put(e.key, b)
                Io.main.post { onLoaded?.invoke() }
            }
        }
    }

    /** Io thread: make these drawable before they're needed (suggestions, at service start). */
    fun preload(entries: List<AppEntry>) {
        for (e in entries) if (mem.get(e.key) == null) load(e)?.let { mem.put(e.key, it) }
    }

    /** Memory pressure: keep only what the next instant open draws. */
    fun trimTo(keep: List<AppEntry>) {
        val kept = keep.mapNotNull { e -> mem.get(e.key)?.let { e.key to it } }
        mem.evictAll()
        for ((k, b) in kept) mem.put(k, b)
    }

    fun pruneDisk(live: List<AppEntry>) {
        val names = live.mapTo(HashSet()) { fileName(it) }
        dir.listFiles()?.forEach { if (it.name !in names) it.delete() }
    }

    private fun load(e: AppEntry): Bitmap? {
        val f = File(dir, fileName(e))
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

    private fun fileName(e: AppEntry) = "${e.key.hashCode()}_${e.version}.png"
}
