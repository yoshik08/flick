package dev.flick

import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation

/** Panel's view of the keyboard animation. */
internal interface ImeListener {
    /** A keyboard animation started; [showing] = it ends visible. */
    fun onImeStart(showing: Boolean)
    /** It ended at [finalPx] (bottom inset). */
    fun onImeEnd(showing: Boolean, finalPx: Int)
}

/**
 * Tracks the keyboard animation and probes its smoothness. The IME slide-in is driven by OUR UI
 * thread (InsetsController moves the IME surface each frame), so main-thread work during it drops
 * keyboard frames. Logs one `motion` line per keyboard animation: cadence, dropped frames, biggest
 * per-frame jump.
 */
internal object Motion {
    private var startNs = 0L
    private var lastNs = 0L
    private var lastPx = 0
    private var samples = 0
    private var drops = 0
    private var maxGapNs = 0L
    private var maxStepPx = 0
    private var durationMs = 0L
    private var showing = false
    private var running = false
    private var showNs = 0L

    fun onShow() {
        showNs = System.nanoTime()
    }

    fun attach(decor: View, listener: ImeListener) {
        decor.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onStart(a: WindowInsetsAnimation, bounds: WindowInsetsAnimation.Bounds): WindowInsetsAnimation.Bounds {
                if (a.typeMask and WindowInsets.Type.ime() != 0) {
                    running = true
                    // By onStart the root insets already hold the end state.
                    showing = decor.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) ?: true
                    startNs = System.nanoTime()
                    lastNs = startNs
                    lastPx = 0
                    samples = 0; drops = 0; maxGapNs = 0; maxStepPx = 0
                    durationMs = a.durationMillis
                    listener.onImeStart(showing)
                }
                return bounds
            }

            override fun onProgress(insets: WindowInsets, list: MutableList<WindowInsetsAnimation>): WindowInsets {
                if (!running) return insets
                val now = System.nanoTime()
                val px = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (samples > 0) {
                    val gap = now - lastNs
                    val frame = Springs.FRAME_NS
                    if (gap > frame * 3 / 2) drops += ((gap + frame / 2) / frame - 1).toInt()
                    if (gap > maxGapNs) maxGapNs = gap
                    val step = kotlin.math.abs(px - lastPx)
                    if (step > maxStepPx) maxStepPx = step
                }
                samples++
                lastNs = now
                lastPx = px
                return insets
            }

            override fun onEnd(a: WindowInsetsAnimation) {
                if (!running || a.typeMask and WindowInsets.Type.ime() == 0) return
                running = false
                val end = System.nanoTime()
                val finalPx = decor.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: lastPx
                listener.onImeEnd(showing, finalPx)
                Log.i(
                    Perf.TAG,
                    "motion ime ${if (showing) "show" else "hide"} start=${(startNs - showNs) / 1_000_000}ms dur=${durationMs}ms " +
                        "frames=$samples dropped=$drops maxGap=${"%.1f".format(maxGapNs / 1e6)}ms " +
                        "maxStep=${maxStepPx}px finalPx=$finalPx total=${(end - startNs) / 1_000_000}ms",
                )
            }
        })
    }
}
