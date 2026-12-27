package dev.flick

import android.app.role.RoleManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Bundle
import android.os.Trace
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.util.Log
import android.widget.Toast
import java.io.FileDescriptor
import java.io.PrintWriter

/**
 * Bound by the system for as long as Flick holds the assistant role (process stays at oom_adj 100), so
 * its process is the warm home for the app index and icon cache.
 *
 * Four different things are kept apart (vNext; the old code had one nullable reference):
 * - configured: Flick holds the assistant role ([isConfigured]);
 * - ready: this service got onReady and hasn't shut down ([instance] is only ever this live object);
 * - accepted: the system called onPrepareToShowSession for an invocation;
 * - displayed: the session's onShow ran and its first frame was drawn (Diag stages).
 */
class FlickInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        // We never use the assist structure or screenshot; telling the system up front stops it from
        // collecting them before every show.
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
        instance = this
        Diag.serviceReady()
        SearchIndex.start(this)
        // Its own short-lived thread: a slow system call here must never delay or block the index on Io.
        val app = applicationContext
        Thread({ Diag.captureProcessHistory(app) }, "flick-diag").start()
        Log.i(Perf.TAG, "service ready")
        // Explicit entry points that arrived during a rebind are waiting for exactly this.
        val waiting = synchronized(readyWaiters) { readyWaiters.toList().also { readyWaiters.clear() } }
        for (w in waiting) w()
    }

    override fun onShutdown() {
        release("shutdown")
        super.onShutdown()
    }

    override fun onDestroy() {
        release("destroyed")
        super.onDestroy()
    }

    /** Only this object may clear the reference: a stale callback from an old binding must not null a new one. */
    private fun release(how: String) {
        if (instance === this) instance = null
        Diag.serviceShutdown(how)
    }

    override fun onPrepareToShowSession(args: Bundle, showFlags: Int) {
        Trace.beginSection("Flick.T0")
        Perf.markServiceT0(args)
        // Explicit opens carry their id in the args we passed; a system show (gesture) gets a new one. The
        // session's onShow receives its own copy of the args, so it correlates by the latest invocation.
        val id = args.getInt(EXTRA_REQUEST, 0).takeIf { it > 0 } ?: Diag.newInvocation()
        Diag.stage(id, "prepare", "flags=$showFlags source=${if (args.containsKey(EXTRA_SOURCE)) args.getString(EXTRA_SOURCE) else "system"}")
        Trace.endSection()
    }

    override fun onShowSessionFailed(args: Bundle) {
        val id = args.getInt(EXTRA_REQUEST, Diag.currentInvocation())
        Diag.stage(id, "show_failed")
        Log.w(Perf.TAG, "show failed args=${args.keySet()}")
    }

    /**
     * Memory pressure: keep only what the next instant open needs (suggestion icons + Ask AI). Since Android 14
     * only UI_HIDDEN and BACKGROUND are sent, and UI_HIDDEN isn't pressure (it follows closing Settings):
     * trimming on it made icons pop in on the next search.
     */
    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            IconCache.trimTo(SearchIndex.suggestions + AskAi.resolvedApps())
            Log.i(Perf.TAG, "trimMemory level=$level: icon cache trimmed to suggestions + Ask AI")
        }
    }

    override fun dump(fd: FileDescriptor?, pw: PrintWriter, args: Array<out String>?) {
        Diag.dump(pw)
    }

    /** Result of an explicit open (tile / launcher shortcut). */
    enum class Open { REQUESTED, NOT_READY, NOT_CONFIGURED }

    companion object {
        const val EXTRA_REQUEST = "dev.flick.request"
        const val EXTRA_SOURCE = "dev.flick.source"

        /** The live, ready service (same process). Null while not bound or between shutdown and rebind. */
        @Volatile var instance: FlickInteractionService? = null
            private set

        private val readyWaiters = ArrayList<() -> Unit>()

        /** Flick holds the assistant role (what Settings → Default digital assistant shows). */
        fun isConfigured(context: Context): Boolean = try {
            context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        } catch (e: RuntimeException) {
            false
        }

        /** Main thread. Ask the ready service to show; says why not otherwise. */
        fun open(context: Context, source: String): Open {
            val s = instance
            if (s == null) return if (isConfigured(context)) Open.NOT_READY else Open.NOT_CONFIGURED
            val id = Diag.newInvocation()
            Diag.stage(id, "requested", "source=$source")
            s.showSession(Bundle().apply { putInt(EXTRA_REQUEST, id); putString(EXTRA_SOURCE, source) }, 0)
            // "Called showSession" is not "shown": report it if no show arrives for this request.
            Io.main.postDelayed({
                if (Diag.lastShownRequest < id && instance != null) {
                    Diag.stage(id, "not_displayed", "no onShow within ${SHOW_TIMEOUT_MS}ms")
                    Toast.makeText(context.applicationContext, "Flick couldn't open. Try again.", Toast.LENGTH_SHORT).show()
                }
            }, SHOW_TIMEOUT_MS)
            return Open.REQUESTED
        }

        /** Main thread. Run [then] when the service becomes ready (or now). Returns a cancel handle. */
        fun whenReady(then: () -> Unit): () -> Unit {
            if (instance != null) {
                then()
                return {}
            }
            synchronized(readyWaiters) { readyWaiters += then }
            return { synchronized(readyWaiters) { readyWaiters.remove(then) } }
        }

        private const val SHOW_TIMEOUT_MS = 1500L
    }
}
