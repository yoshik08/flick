package dev.flick

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.util.TypedValue

/** The panel's non-plugin extras (Ask AI, calculator, icon launch). On by default; switched in Settings. */
internal object Features {
    @Volatile var askAi = true
        private set
    @Volatile var calculator = true
        private set
    /**
     * App launch animation: "quick" (Flick's own, 120 ms), "scale" (Android's scale-up from the tapped icon,
     * ~1/3 s), "clip" (clip reveal), "off" (system default).
     */
    @Volatile var launchAnim = "quick"
        private set
    /** Ask AI order by package: the bar's order, and the first installed one is what Go asks. */
    @Volatile var aiOrder: List<String> = AskAi.PROVIDERS.map { it.pkg }
        private set
    @Volatile private var loaded = false

    /** Io thread at service start; SettingsActivity if the service hasn't run yet. */
    @Synchronized fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        askAi = p.getBoolean(KEY_AI, true)
        calculator = p.getBoolean(KEY_CALC, true)
        launchAnim = p.getString(KEY_ANIM, "quick").takeIf { it in ANIMS && it != "off" } ?: "quick" // "off" was the old switch: quick now
        val known = AskAi.PROVIDERS.map { it.pkg }
        val saved = p.getString(KEY_AI_ORDER, null)?.split(',')?.filter { it in known }.orEmpty()
        aiOrder = (saved + known).distinct()
    }

    /** SettingsActivity: move one provider up (-1) or down (+1). */
    fun moveAi(context: Context, pkg: String, delta: Int) {
        val list = aiOrder.toMutableList()
        val i = list.indexOf(pkg)
        val j = (i + delta).coerceIn(0, list.lastIndex)
        if (i < 0 || i == j) return
        list.add(j, list.removeAt(i))
        aiOrder = list // AskAi.current() re-sorts on the next read; no re-resolve needed
        prefs(context).edit().putString(KEY_AI_ORDER, list.joinToString(",")).apply()
    }

    fun setAskAi(context: Context, on: Boolean) {
        askAi = on
        prefs(context).edit().putBoolean(KEY_AI, on).apply()
        // Re-enabling refreshes now (no process restart); disabling drops in-flight work and the targets.
        if (on) AskAi.requestRefresh(context.applicationContext) else AskAi.clear()
    }

    fun setLaunchAnim(context: Context, mode: String) {
        if (mode !in ANIMS) return
        launchAnim = mode
        prefs(context).edit().putString(KEY_ANIM, mode).apply()
    }

    fun setCalculator(context: Context, on: Boolean) {
        calculator = on
        prefs(context).edit().putBoolean(KEY_CALC, on).apply()
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("features", Context.MODE_PRIVATE)
    private const val KEY_AI = "askAi"
    private const val KEY_CALC = "calculator"
    private const val KEY_AI_ORDER = "aiOrder"
    private const val KEY_ANIM = "launchAnim"
    private val ANIMS = setOf("quick", "scale", "clip", "off")
}

/**
 * Pre-shapes every app label on the Io thread so a keystroke that brings in new rows finds their words
 * already in the process-wide text layout cache (Minikin's LayoutCache, ~5000 words, shared by all
 * threads). Same idea as Compose 1.9's background text prefetch, but done once per index publish instead
 * of racing a single frame.
 *
 * The paints mirror what Compose 1.13 builds for BasicText with the default TextMotion.Static (read from
 * its bytecode): ANTI_ALIAS, hinting on, Typeface.create(DEFAULT, weight), size = sp → px through the
 * same non-linear font-scale converter. If a key differs, the only cost is a wasted ~1 ms on Io.
 */
internal object TextWarmup {
    fun run(context: Context, labels: List<String>) {
        val d = Design.FROST
        val dm = context.resources.displayMetrics
        val title = paint(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, d.titleSize.value, dm), d.titleWeight.weight)
        val label = paint(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, d.labelSize.value, dm), 400)
        for (l in labels) {
            title.measureText(l) // result rows
            label.measureText(l) // suggestion grid
        }
    }

    private fun paint(px: Float, weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = px
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
        hinting = Paint.HINTING_ON
    }
}
