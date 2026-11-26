package dev.flick

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

/** Same process as FlickInteractionService (Phase 1 decision), so the index is already in memory. */
class FlickSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = FlickSession(this)
}
