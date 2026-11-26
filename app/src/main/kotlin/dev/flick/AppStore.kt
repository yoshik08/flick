package dev.flick

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.Trace
import android.os.UserHandle
import android.util.Log
import java.text.Collator

internal class AppEntry(
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    /** Pre-rendered at display size as a HARDWARE bitmap: no decode or texture upload on the hot path. */
    val icon: Bitmap,
)

/**
 * Phase 1 stand-in for SearchIndex + icon cache: loads launcher apps and renders the 8 suggestion
 * icons once, on a background thread, when the process's assistant component starts. The UI only
 * ever reads [suggestions] (an immutable list swapped atomically).
 */
internal object AppStore {
    const val SUGGESTIONS = 8

    @Volatile var suggestions: List<AppEntry> = emptyList()
        private set

    /**
     * Last seen keyboard height (bottom inset, px), so the panel can sit where it will rest before the
     * keyboard arrives. Read from disk on the loader thread, written after a keyboard animation ends.
     */
    @Volatile var imeHeightPx = 0
        private set

    private const val PREFS = "flick"
    private const val KEY_IME = "imeHeightPx"

    /** Main thread, after a keyboard show animation (never on the hot path). */
    fun rememberImeHeight(context: Context, px: Int) {
        if (px <= 0 || px == imeHeightPx) return
        imeHeightPx = px
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_IME, px).apply()
    }

    private val main = Handler(Looper.getMainLooper())
    private var listener: (() -> Unit)? = null
    @Volatile private var started = false

    /** Main thread only. Called when [suggestions] changes. */
    fun setListener(l: (() -> Unit)?) {
        listener = l
    }

    fun ensureLoaded(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        Thread({ load(app) }, "flick-index").start()
    }

    private fun load(context: Context) {
        Trace.beginSection("Flick.loadApps")
        val t = System.nanoTime()
        try {
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_IME, 0)
            if (imeHeightPx == 0) imeHeightPx = stored
            val launcher = context.getSystemService(LauncherApps::class.java)
            val res = context.resources
            val iconPx = res.getDimensionPixelSize(R.dimen.flick_icon)
            val dpi = res.displayMetrics.densityDpi
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            val all = launcher.profiles
                .flatMap { launcher.getActivityList(null, it) }
                .filter { it.componentName.packageName != context.packageName }
                .sortedWith { a, b -> collator.compare(a.label.toString(), b.label.toString()) }
            // Phase 1: first 8 alphabetically. Phase 2 replaces this with frecency.
            val picked = all.take(SUGGESTIONS).map { info ->
                val drawable = info.getBadgedIcon(dpi)
                val soft = Bitmap.createBitmap(iconPx, iconPx, Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, iconPx, iconPx)
                drawable.draw(Canvas(soft))
                val hw = soft.copy(Bitmap.Config.HARDWARE, false)
                soft.recycle()
                AppEntry(info.label.toString(), info.componentName, info.user, hw)
            }
            suggestions = picked
            Log.i(Perf.TAG, "index apps=${all.size} icons=${picked.size} ms=${(System.nanoTime() - t) / 1_000_000}")
        } finally {
            Trace.endSection()
        }
        main.post { listener?.invoke() }
    }
}
