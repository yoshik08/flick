package dev.flick

import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

class FlickSessionService : VoiceInteractionSessionService() {

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SEPARATE_PROCESS) AppStore.ensureLoaded(this)
    }

    override fun onNewSession(args: Bundle?): VoiceInteractionSession = FlickSession(this)
}
