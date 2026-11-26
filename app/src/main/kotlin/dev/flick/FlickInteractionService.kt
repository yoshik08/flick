package dev.flick

import android.os.Bundle
import android.os.Trace
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.util.Log

/**
 * Bound by the system for as long as Flick holds the assistant role, so its process is the warm
 * home for the app index and icon cache.
 */
class FlickInteractionService : VoiceInteractionService() {

    override fun onReady() {
        super.onReady()
        // We never use the assist structure or screenshot; telling the system up front stops it from
        // collecting them before every show.
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST or VoiceInteractionSession.SHOW_WITH_SCREENSHOT)
        // In the separate-process experiment the session process loads its own copy instead.
        if (!BuildConfig.SEPARATE_PROCESS) AppStore.ensureLoaded(this)
        Log.i(Perf.TAG, "service ready exp=${BuildConfig.EXPERIMENT}")
    }

    override fun onPrepareToShowSession(args: Bundle, showFlags: Int) {
        Trace.beginSection("Flick.T0")
        Perf.markServiceT0(args)
        Trace.endSection()
    }

    override fun onShowSessionFailed(args: Bundle) {
        Log.w(Perf.TAG, "show failed args=$args")
    }
}
