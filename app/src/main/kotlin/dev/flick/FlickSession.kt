package dev.flick

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Trace
import android.service.voice.VoiceInteractionSession
import android.util.Log
import android.view.Display
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

/**
 * The panel's host. The system keeps this session (and its window) alive across hide/show, so the view
 * tree is built once and reused (Phase 1: rebuilding costs +9–14 ms); a show only resets state.
 */
class FlickSession(context: Context) : VoiceInteractionSession(context), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private var panel: SearchPanel? = null
    private var sessionT0Ns = 0L
    private var shows = 0
    private var visible = false
    private var blurOn = false
    private var blurApplied = -1
    private var blurMaxPx = 0

    override fun onCreate() {
        setTheme(R.style.Flick_Session) // must precede window creation
        super.onCreate()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        SearchIndex.setListener {
            panel?.onIndexChanged()
            Perf.onIconsApplied()
        }
        IconCache.onLoaded = { panel?.onIconsLoaded() }
        AskAi.onChanged = { panel?.onAiChanged() }
        SearchIndex.start(context) // idempotent; never rely on the assistant service having started it
        Diag.stage(Diag.currentInvocation(), "session_created")
        Log.i(Perf.TAG, "session created")
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        sessionT0Ns = System.nanoTime()
        super.onPrepareShow(args, showFlags)
        setUiEnabled(true) // undo hide()'s; a no-op flag check on the first show
    }

    override fun onCreateContentView(): View {
        Trace.beginSection("Flick.createContentView")
        try {
            val w = window.window!!
            w.setDecorFitsSystemWindows(false)
            w.setWindowAnimations(0)
            // The system animates the keyboard. Driving it ourselves (controlWindowInsetsAnimation) raced the
            // system's show-on-focus in Phase 1, so the panel is choreographed around the system keyboard.
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            )
            // Compose needs these on the window's root view; there's no Activity to provide them.
            w.decorView.setViewTreeLifecycleOwner(this)
            w.decorView.setViewTreeSavedStateRegistryOwner(this)
            requestPeakRefreshRate(w)
            Perf.attach(w)
            val p = SearchPanel(context, this)
            panel = p
            Motion.attach(w.decorView, p)
            // Cross-window blur can be switched off at runtime (battery saver, policy): fall back to a scrim.
            val wm = context.getSystemService(WindowManager::class.java)
            blurOn = wm.isCrossWindowBlurEnabled
            p.blurAvailable = blurOn
            // Process-wide registry: must be removed in onDestroy or it leaks this session.
            val l = java.util.function.Consumer<Boolean> { on ->
                blurOn = on
                panel?.blurAvailable = on
                if (!on) applyBlur(0)
            }
            wm.addCrossWindowBlurEnabledListener(context.mainExecutor, l)
            blurListener = l
            return p.view
        } finally {
            Trace.endSection()
        }
    }

    private var blurListener: java.util.function.Consumer<Boolean>? = null

    /**
     * SPEC: open, close and typing must hold 120 Hz, and OxygenOS may run third-party windows slower.
     * Ask for the panel's fastest mode at its current resolution. A static window attribute, set once
     * before the window is first added, so a show pays nothing for it.
     */
    private fun requestPeakRefreshRate(w: android.view.Window) {
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val now = display.mode
        val peak = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        w.attributes = w.attributes.apply { preferredDisplayModeId = peak.modeId }
        Log.i(Perf.TAG, "display mode ${peak.modeId} @ ${peak.refreshRate} Hz")
    }

    /** True only while a failed launch's `done` runs, so it may start its fallback although we're closed. */
    private var fallingBack = false

    /** Set by [hide]; cleared on show. Makes every dismiss path idempotent (launch, back, outside tap...). */
    private var closing = false

    /** Every user-initiated dismiss goes through here: hide once, in this frame. */
    internal fun close() {
        if (closing) return
        try {
            hide()
        } catch (e: IllegalStateException) {
            Log.w(Perf.TAG, "hide before create: $e") // only possible outside a real session (tests)
        }
    }

    /**
     * The framework's hide() only asks the system server; the window goes when the answer gets its turn on
     * this thread, which is late when the thread is busy launching, and never if the server already counts
     * the session as hidden. So take the window down ourselves first (public API, local), then tell the system.
     */
    override fun hide() {
        closing = true
        setUiEnabled(false)
        super.hide()
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        Trace.beginSection("Flick.onShow")
        super.onShow(args, showFlags)
        val id = args?.getInt(FlickInteractionService.EXTRA_REQUEST, 0)?.takeIf { it > 0 } ?: Diag.currentInvocation()
        val sessionNew = shows++ == 0
        // Stays RESUMED while hidden: a hidden window doesn't draw, and resuming on show would cost time.
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        val p = panel
        if (p == null) {
            // No content view: nothing can draw. Make it visible in diagnostics rather than crash.
            Diag.stage(id, "show_without_panel")
            Trace.endSection()
            return
        }
        if (visible && !closing) {
            // A second show while visible (double gesture, tile while open): keep what's on screen and the
            // query; just make sure the field has focus. Resetting here restarted the entrance mid-frame.
            // (After a close whose onHide never came, `closing` is still set: that's a fresh show, below.)
            Diag.shown(id, "already_visible")
            p.refocus()
            Trace.endSection()
            return
        }
        closing = false
        p.show()
        blurMaxPx = (p.currentDesign.blurDp.value * context.resources.displayMetrics.density).roundToInt()
        setBlurFraction(p.enterProgress)
        Motion.onShow()
        val a11y = context.getSystemService(AccessibilityManager::class.java).isEnabled
        Perf.onShow(args, sessionT0Ns, sessionNew, viewNew = sessionNew, iconsReady = SearchIndex.suggestions.isNotEmpty(), a11y = a11y)
        Diag.shown(id, "new=$sessionNew index=${SearchIndex.state} apps=${SearchIndex.apps.size}")
        SearchIndex.retryIfNeeded()
        visible = true
        Trace.endSection()
    }

    override fun onHide() {
        super.onHide()
        visible = false
        Perf.onHide() // a frame that never came for this show must not be credited to the next one
        Diag.stage(Diag.currentInvocation(), "hidden")
        panel?.hide()
    }

    override fun onDestroy() {
        SearchIndex.setListener(null)
        IconCache.onLoaded = null
        AskAi.onChanged = null
        blurListener?.let { context.getSystemService(WindowManager::class.java).removeCrossWindowBlurEnabledListener(it) }
        blurListener = null
        panel = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
        Log.i(Perf.TAG, "session destroyed after $shows shows")
    }

    /** Background blur follows the entrance spring (SurfaceFlinger blur region; no relayout). */
    internal fun setBlurFraction(p: Float) {
        applyBlur(if (blurOn) (blurMaxPx * p).roundToInt() else 0)
    }

    private fun applyBlur(px: Int) {
        if (px == blurApplied) return
        blurApplied = px
        window.window?.setBackgroundBlurRadius(px)
    }

    /**
     * [iconInWindow] = the tapped icon as drawn (null: none on screen). The launch options are built
     * before the hide, from the attached panel view, then the panel hides and the launch is handed off
     * in the same call: Android animates the app out of the icon (ActivityOptions scale-up).
     */
    internal fun launchApp(app: AppEntry, iconInWindow: Rect? = null) {
        Trace.beginSection("Flick.launch")
        val spec = panel?.let { LaunchAnim.build(it.view, iconInWindow) }
        val options = if (spec != null) spec.options else LaunchAnim.quick(context) // no icon on screen
        dismissThenStart(app.component, { started -> if (started) SearchIndex.recordLaunch(app) }) {
            context.getSystemService(LauncherApps::class.java).startMainActivity(app.component, app.user, spec?.sourceBounds, options)
        }
        Trace.endSection()
    }

    internal fun startIntent(intent: Intent, fallback: Intent? = null) {
        startIntent(intent) { started -> if (!started && fallback != null) startIntent(fallback) {} }
    }

    /** Hides, then starts [intent]. [done] (main thread): false if nothing could take it. */
    internal fun startIntent(intent: Intent, done: (started: Boolean) -> Unit) {
        dismissThenStart(intent, done) { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), LaunchAnim.quick(context)) }
    }

    /** Long-press on an app: its system App info page (LauncherApps covers work-profile apps too). */
    internal fun appInfo(app: AppEntry) {
        dismissThenStart(app.component, {}) {
            context.getSystemService(LauncherApps::class.java).startAppDetailsActivity(app.component, app.user, null, null)
        }
    }

    /**
     * Never visible on top of what it opens. [start] blocks until the system has processed the launch, and
     * the hidden window only leaves the screen on this thread's next frame, so [start] runs on its own
     * thread, right away. (The system lets a bound assistant start activities without a visible window.)
     */
    private fun dismissThenStart(what: Any, done: (started: Boolean) -> Unit, start: () -> Unit) {
        // One launch per show: a second tap can land before the hidden window's last frame. A fallback is
        // the same launch, still going.
        if (closing && !fallingBack) return
        close()
        Thread({
            val started = try {
                start()
                true
            } catch (e: RuntimeException) {
                // ActivityNotFound or a SecurityException: never let a result row kill the shared process.
                Log.w(Perf.TAG, "can't start $what: $e")
                false
            }
            Io.main.post {
                fallingBack = !started
                done(started)
                fallingBack = false
            }
        }, "flick-launch").start()
    }
}
