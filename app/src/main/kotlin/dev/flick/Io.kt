package dev.flick

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process

/** One background thread for index, icon and disk work. Never touched by the hot path except via post(). */
internal object Io {
    private val thread = HandlerThread("flick-io", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    val handler = Handler(thread.looper)
    val main = Handler(Looper.getMainLooper())

    /**
     * On the Io thread only. Background priority also means the small cores, which is wrong for the few
     * milliseconds when a cold open is waiting for the apps and their icons.
     */
    fun urgent(on: Boolean) =
        Process.setThreadPriority(if (on) Process.THREAD_PRIORITY_DEFAULT else Process.THREAD_PRIORITY_BACKGROUND)
}
