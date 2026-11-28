package dev.flick

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Same process as FlickInteractionService (Phase 1 decision), so the index is already in memory. */
class FlickSessionService : VoiceInteractionSessionService() {
    override fun onCreate() {
        super.onCreate()
        // The system may bind this before (or without) the assistant service's onReady: load the index anyway.
        SearchIndex.start(this)
    }

    override fun onNewSession(args: Bundle?): VoiceInteractionSession = FlickSession(this)
}
