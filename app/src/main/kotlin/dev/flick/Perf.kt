package dev.flick

import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.FrameMetrics
import android.view.Window

/**
 * Per-open timing. One `FlickPerf` log line per open, plus trace sections/counters that the
 * macrobenchmark reads. Everything here is O(1) and allocation-light; the frame callback runs on
 * its own thread so it never competes with the UI thread for the next frame.
 */
internal object Perf {
    const val TAG = "FlickPerf"

    /** Set by the service in onPrepareToShowSession. Only meaningful when the session shares the process. */
    @Volatile var serviceT0Ns = 0L
    /** System latency: input event / invocation → T0, if the show args carry a timestamp. -1 if unknown. */
    @Volatile var serviceSysMs = -1.0

    private var opensInProcess = 0
    private var argsLogged = false

    private val thread = HandlerThread("flick-perf").apply { start() }
    private val handler = Handler(thread.looper)

    private class Show(
        val n: Int,
        val t0Ns: Long,
        val t0Source: String,
        val sysMs: Double,
        val onShowNs: Long,
        val sessionNew: Boolean,
        val viewNew: Boolean,
        val firstInProcess: Boolean,
        val procAgeMs: Long,
        /** Accessibility on (e.g. a UiAutomation connection) makes views/Compose do extra work. */
        val a11y: Boolean,
    ) {
        @Volatile var iconsReady = false
        /** First frame whose intended vsync is at or after this counts as "content visible". */
        @Volatile var targetNs = Long.MAX_VALUE
    }

    @Volatile private var pending: Show? = null

    /** Called by the service at T0 (system hands us the show). */
    fun markServiceT0(args: Bundle?) {
        serviceT0Ns = System.nanoTime()
        serviceSysMs = systemLatencyMs(args)
        logArgsOnce(args)
    }

    // T_key: keystroke (edit arrives on the main thread) → end of the frame that shows its results.
    @Volatile private var keyNs = 0L

    /** Main thread, from the field's InputTransformation, synchronously as each user edit arrives. */
    fun onKey() {
        if (keyNs != 0L) Trace.endAsyncSection("Flick.key", 0) // previous key never got a frame
        keyNs = System.nanoTime()
        Trace.beginAsyncSection("Flick.key", 0)
    }

    /** Called from FlickSession.onShow. Arms the frame listener for this open. */
    fun onShow(args: Bundle?, sessionT0Ns: Long, sessionNew: Boolean, viewNew: Boolean, iconsReady: Boolean, a11y: Boolean) {
        val now = System.nanoTime()
        val svc = serviceT0Ns
        val useSvc = chooseServiceT0(svc, sessionT0Ns)
        val t0 = if (useSvc) svc else sessionT0Ns
        val sys = if (useSvc) serviceSysMs else systemLatencyMs(args)
        if (!useSvc) logArgsOnce(args)
        val n = ++opensInProcess
        val show = Show(
            n = n,
            t0Ns = t0,
            t0Source = if (useSvc) "svc" else "session",
            sysMs = sys,
            onShowNs = now,
            sessionNew = sessionNew,
            viewNew = viewNew,
            firstInProcess = n == 1,
            procAgeMs = SystemClock.uptimeMillis() - Process.getStartUptimeMillis(),
            a11y = a11y,
        )
        show.iconsReady = iconsReady
        if (iconsReady) show.targetNs = now
        pending = show
    }

    /** Hidden before its first frame: drop the pending measurement (and an unfinished keystroke). */
    fun onHide() {
        pending = null
        if (keyNs != 0L) {
            keyNs = 0L
            Trace.endAsyncSection("Flick.key", 0)
        }
    }

    /** The icons arrived after the panel was shown (cold start). Measure to the frame that has them. */
    fun onIconsApplied() {
        val p = pending ?: return
        if (!p.iconsReady) {
            p.iconsReady = true
            p.targetNs = System.nanoTime()
        }
    }

    fun attach(window: Window) {
        window.addOnFrameMetricsAvailableListener(frameListener, handler)
    }

    // Entrance smoothness: frames of our window during the 700 ms after the first frame (perf thread only).
    private var motionUntilNs = 0L
    private var motionFrames = 0
    private var motionJanky = 0
    private var motionWorstNs = 0L
    private val motionReport = Runnable {
        Log.i(TAG, "motion panel frames=$motionFrames janky=$motionJanky worst=${ms(motionWorstNs)}")
        motionUntilNs = 0L
    }

    private val frameListener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val vsync = m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        val key = keyNs
        if (key != 0L && vsync >= key) {
            keyNs = 0L
            Trace.endAsyncSection("Flick.key", 0)
            val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
            val end = vsync + total
            Log.i(
                TAG,
                "key tKey=${ms(end - key)} frame=${ms(total)} janky=${total > m.getMetric(FrameMetrics.DEADLINE)} " +
                    "unk=${ms(m.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION))} in=${ms(m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION))} " +
                    "anim=${ms(m.getMetric(FrameMetrics.ANIMATION_DURATION))} layout=${ms(m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION))} " +
                    "draw=${ms(m.getMetric(FrameMetrics.DRAW_DURATION))} sync=${ms(m.getMetric(FrameMetrics.SYNC_DURATION))} " +
                    "cmd=${ms(m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION))} swap=${ms(m.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION))} " +
                    "gpu=${ms(m.getMetric(FrameMetrics.GPU_DURATION))} apps=${SearchIndex.apps.size}",
            )
        }
        if (vsync < motionUntilNs) {
            val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
            motionFrames++
            if (total > m.getMetric(FrameMetrics.DEADLINE)) motionJanky++
            if (total > motionWorstNs) motionWorstNs = total
        }
        val p = pending ?: return@OnFrameMetricsAvailableListener
        if (vsync < p.targetNs) return@OnFrameMetricsAvailableListener
        pending = null
        motionUntilNs = vsync + 700_000_000L
        motionFrames = 0; motionJanky = 0; motionWorstNs = 0L
        handler.removeCallbacks(motionReport)
        handler.postDelayed(motionReport, 800)
        val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
        val end = vsync + total
        val showUs = (end - p.t0Ns) / 1000
        Trace.setCounter("Flick.tShowUs", showUs)
        Diag.stage(Diag.currentInvocation(), "first_frame", "show=${ms(end - p.t0Ns)}ms icons=${p.iconsReady}")
        Log.i(
            TAG,
            "open n=${p.n} t0=${p.t0Source} " +
                "sys=${fmt(p.sysMs)} onShow=${ms(p.onShowNs - p.t0Ns)} frameStart=${ms(vsync - p.t0Ns)} " +
                "show=${ms(end - p.t0Ns)} frame=${ms(total)} gpu=${ms(m.getMetric(FrameMetrics.GPU_DURATION))} " +
                "[unk=${ms(m.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION))} in=${ms(m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION))} " +
                "anim=${ms(m.getMetric(FrameMetrics.ANIMATION_DURATION))} layout=${ms(m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION))} " +
                "draw=${ms(m.getMetric(FrameMetrics.DRAW_DURATION))} sync=${ms(m.getMetric(FrameMetrics.SYNC_DURATION))} " +
                "cmd=${ms(m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION))} swap=${ms(m.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION))}] " +
                "sessionNew=${p.sessionNew} viewNew=${p.viewNew} icons=${p.iconsReady} " +
                "firstInProc=${p.firstInProcess} procAgeS=${p.procAgeMs / 1000} a11y=${p.a11y} endNs=$end",
        )
    }

    private fun systemLatencyMs(args: Bundle?): Double {
        if (args == null) return -1.0
        // SystemUI AssistManager stamps elapsedRealtime; PhoneWindowManager's key path stamps the
        // KeyEvent time (uptimeMillis) as Intent.EXTRA_TIME.
        val inv = args.getLong("invocation_time_ms", -1L)
        if (inv > 0) return (SystemClock.elapsedRealtime() - inv).toDouble()
        val key = args.getLong("android.intent.extra.TIME", -1L)
        if (key > 0) return (SystemClock.uptimeMillis() - key).toDouble()
        return -1.0
    }

    private fun logArgsOnce(args: Bundle?) {
        if (argsLogged || args == null) return
        argsLogged = true
        val keys = args.keySet().joinToString { k -> "$k=${args.get(k)}" }
        Log.i(TAG, "show args: $keys")
    }

    private fun ms(ns: Long) = fmt(ns / 1_000_000.0)
    private fun fmt(v: Double) = if (v < 0) "?" else String.format(java.util.Locale.ROOT, "%.1f", v)
}

/**
 * Use the service's T0 only if it belongs to this show: set, not later than the session's own
 * T0, and no more than 2 s earlier (otherwise it's from a previous open or a failed show).
 */
internal fun chooseServiceT0(serviceT0Ns: Long, sessionT0Ns: Long): Boolean =
    serviceT0Ns > 0 && serviceT0Ns <= sessionT0Ns && sessionT0Ns - serviceT0Ns < 2_000_000_000L
