package dev.flick

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Trace
import android.service.voice.VoiceInteractionSession
import android.util.Log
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

/**
 * The panel. The system keeps this session (and its window) alive across hide/show, so after the
 * first open the view tree is reused and a show is just "reset state + make visible".
 */
class FlickSession(context: Context) : VoiceInteractionSession(context), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private var panel: Panel? = null
    private var sessionT0Ns = 0L
    private var shows = 0
    private var viewBuiltForThisShow = false
    private var visible = false

    override fun onCreate() {
        setTheme(R.style.Flick_Session) // must precede window creation
        super.onCreate()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        AppStore.setListener {
            panel?.bind(AppStore.suggestions)
            Perf.onIconsApplied()
        }
        Log.i(Perf.TAG, "session created")
    }

    override fun onPrepareShow(args: Bundle?, showFlags: Int) {
        sessionT0Ns = System.nanoTime()
        super.onPrepareShow(args, showFlags)
    }

    override fun onCreateContentView(): View {
        Trace.beginSection("Flick.createContentView")
        try {
            val w = window.window!!
            w.setDecorFitsSystemWindows(false)
            w.setWindowAnimations(0)
            // The system animates the keyboard (285 ms). Driving it ourselves via
            // controlWindowInsetsAnimation races the system's own show on focus and loses intermittently
            // (Phase 1 finding), so the panel is choreographed around the system keyboard instead.
            w.setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            )
            // Compose needs these on the window's root view; there's no Activity to provide them.
            w.decorView.setViewTreeLifecycleOwner(this)
            w.decorView.setViewTreeSavedStateRegistryOwner(this)
            Perf.attach(w)
            Motion.attach(w.decorView, object : ImeListener {
                override fun onImeStart(showing: Boolean) { panel?.onImeStart(showing) }
                override fun onImeEnd(showing: Boolean, finalPx: Int) { panel?.onImeEnd(showing, finalPx) }
            })
            return newPanel().view
        } finally {
            Trace.endSection()
        }
    }

    private fun newPanel(): Panel {
        Trace.beginSection("Flick.buildPanel")
        val p = if (BuildConfig.UI_COMPOSE) ComposePanel(context, this) else ViewPanel(context, this)
        panel = p
        viewBuiltForThisShow = true
        Trace.endSection()
        return p
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        Trace.beginSection("Flick.onShow")
        super.onShow(args, showFlags)
        val sessionNew = shows++ == 0
        if (!BuildConfig.REUSE_VIEW && !viewBuiltForThisShow) setContentView(newPanel().view)
        val viewNew = viewBuiltForThisShow
        viewBuiltForThisShow = false
        // Stays RESUMED while hidden: a hidden window doesn't draw, and resuming on show would cost time.
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        val apps = AppStore.suggestions
        panel!!.show(apps)
        // A show while already visible draws no new frame, so there is nothing to time.
        if (!visible) {
            Motion.onShow()
            val a11y = context.getSystemService(AccessibilityManager::class.java).isEnabled
            Perf.onShow(args, sessionT0Ns, sessionNew, viewNew, iconsReady = apps.isNotEmpty(), a11y = a11y)
        }
        visible = true
        Trace.endSection()
    }

    override fun onHide() {
        super.onHide()
        visible = false
        panel?.hide()
    }

    override fun onDestroy() {
        AppStore.setListener(null)
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
        Log.i(Perf.TAG, "session destroyed after $shows shows")
    }

    internal fun launch(app: AppEntry) {
        Trace.beginSection("Flick.launch")
        hide() // never visible on top of the launched app's start animation
        context.getSystemService(LauncherApps::class.java).startMainActivity(app.component, app.user, null, null)
        Trace.endSection()
    }
}
