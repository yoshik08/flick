package dev.flick

import android.content.ComponentCallbacks2
import android.os.Bundle
import android.os.Trace
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.util.Log

/**
 * Bound by the system for as long as Flick holds the assistant role (process stays at oom_adj 100), so
 * its process is the warm home for the app index and icon cache.
 */
class FlickInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        instance = this
        // We never use the assist structure or screenshot; telling the system up front stops it from
        // collecting them before every show.
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
        SearchIndex.start(this)
        Log.i(Perf.TAG, "service ready")
    }

    override fun onShutdown() {
        instance = null
        super.onShutdown()
    }

    override fun onPrepareToShowSession(args: Bundle, showFlags: Int) {
        Trace.beginSection("Flick.T0")
        Perf.markServiceT0(args)
        Trace.endSection()
    }

    override fun onShowSessionFailed(args: Bundle) {
        Log.w(Perf.TAG, "show failed args=$args")
    }

    /** Memory pressure: keep only what the next instant open needs (suggestion icons). */
    @Deprecated("Deprecated in Java")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            IconCache.trimTo(SearchIndex.suggestions + AskAi.targets.map { it.app })
            Log.i(Perf.TAG, "trimMemory level=$level: icon cache trimmed to suggestions + Ask AI")
        }
    }

    companion object {
        /** The live service, for the Quick Settings tile and launcher shortcut (same process). */
        @Volatile var instance: FlickInteractionService? = null
            private set

        /** Fallback entry points: open Flick without the gesture. */
        fun open(): Boolean {
            val s = instance ?: return false
            s.showSession(Bundle(), 0)
            return true
        }
    }
}
