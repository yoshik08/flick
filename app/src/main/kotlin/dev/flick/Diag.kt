package dev.flick

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.ApplicationStartInfo
import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Why didn't the corner swipe open Flick? Records each layer separately, so a failure can be placed:
 * service bound/ready, show requested by the system (prepare), show failed, session created, onShow,
 * first panel frame, index state. Read it without polling:
 *
 *   adb shell dumpsys activity service dev.flick/.FlickInteractionService
 *
 * Never records query text. No wake locks, no timers: everything here is written by callbacks that
 * happen anyway.
 */
internal object Diag {
    const val TAG = "FlickDiag"
    private const val RING = 48

    private class Event(val atMs: Long, val text: String)
    private val ring = ArrayDeque<Event>(RING)

    @Volatile var serviceReadyAt = 0L // elapsedRealtime; 0 = never in this process
        private set
    @Volatile var serviceShutdownAt = 0L
        private set
    @Volatile var readyCount = 0
        private set
    @Volatile private var invocation = 0
    @Volatile var lastStage = "none"
        private set
    @Volatile var lastStageAt = 0L
        private set
    /** Highest invocation id whose session onShow ran (explicit opens check this to report "not displayed"). */
    @Volatile var lastShownRequest = 0
        private set
    @Volatile var startInfo = "unknown"
        private set
    @Volatile var exitInfo: List<String> = emptyList()
        private set

    /** Service lifecycle (main thread). */
    fun serviceReady() {
        serviceReadyAt = SystemClock.elapsedRealtime()
        readyCount++
        record("service", "ready #$readyCount")
    }

    fun serviceShutdown(how: String) {
        serviceShutdownAt = SystemClock.elapsedRealtime()
        record("service", how)
    }

    /** A new invocation (the system's prepare, or an explicit open). Returns its id. */
    fun newInvocation(): Int = ++invocation

    fun currentInvocation(): Int = invocation

    /** One stage of invocation [id]. [detail] must never contain query text. */
    fun stage(id: Int, stage: String, detail: String = "") {
        lastStage = stage
        lastStageAt = SystemClock.elapsedRealtime()
        record("inv=$id", if (detail.isEmpty()) stage else "$stage $detail")
    }

    fun shown(id: Int, detail: String) {
        if (id > lastShownRequest) lastShownRequest = id
        stage(id, "show", detail)
    }

    fun note(what: String) = record("note", what)

    private fun record(scope: String, what: String) {
        val line = "$scope $what"
        Log.i(TAG, line)
        synchronized(ring) {
            if (ring.size == RING) ring.removeFirst()
            ring.addLast(Event(System.currentTimeMillis(), line)) // formatted in dump(): this runs on the hot path
        }
    }

    /**
     * Io thread, once per process: why this process started (Android 15+ records whether the package
     * had been force-stopped) and how the previous ones ended. Explains "no PID" without guessing.
     */
    fun captureProcessHistory(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        try {
            startInfo = am.getHistoricalProcessStartReasons(1).firstOrNull()?.let(::describeStart) ?: "none recorded"
        } catch (e: RuntimeException) {
            startInfo = "unavailable: ${e.javaClass.simpleName}"
        }
        try {
            exitInfo = am.getHistoricalProcessExitReasons(context.packageName, 0, 5).map(::describeExit)
        } catch (e: RuntimeException) {
            exitInfo = listOf("unavailable: ${e.javaClass.simpleName}")
        }
        record("process", "start: $startInfo")
        exitInfo.firstOrNull()?.let { record("process", "last exit: $it") }
    }

    private fun describeStart(s: ApplicationStartInfo): String {
        val reason = when (s.reason) {
            ApplicationStartInfo.START_REASON_LAUNCHER_RECENTS -> "launcher_recents"
            ApplicationStartInfo.START_REASON_LAUNCHER -> "launcher"
            ApplicationStartInfo.START_REASON_START_ACTIVITY -> "start_activity"
            ApplicationStartInfo.START_REASON_BROADCAST -> "broadcast"
            ApplicationStartInfo.START_REASON_BOOT_COMPLETE -> "boot_complete"
            ApplicationStartInfo.START_REASON_SERVICE -> "service(bind/start)"
            else -> "reason=${s.reason}"
        }
        val type = when (s.startType) {
            ApplicationStartInfo.START_TYPE_COLD -> "cold"
            ApplicationStartInfo.START_TYPE_WARM -> "warm"
            ApplicationStartInfo.START_TYPE_HOT -> "hot"
            else -> "type=${s.startType}"
        }
        return "$reason $type wasForceStopped=${s.wasForceStopped()}"
    }

    private fun describeExit(e: ApplicationExitInfo): String {
        val reason = when (e.reason) {
            ApplicationExitInfo.REASON_CRASH -> "crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash_native"
            ApplicationExitInfo.REASON_ANR -> "anr"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "user_requested(force-stop/swipe)"
            ApplicationExitInfo.REASON_USER_STOPPED -> "user_stopped"
            ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "package_updated"
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package_state_change"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency_died"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_usage"
            ApplicationExitInfo.REASON_FREEZER -> "freezer"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission_change"
            ApplicationExitInfo.REASON_SIGNALED -> "signaled(${e.status})"
            ApplicationExitInfo.REASON_EXIT_SELF -> "exit_self"
            ApplicationExitInfo.REASON_OTHER -> "other"
            else -> "reason=${e.reason}"
        }
        return "${wall(e.timestamp)} $reason importance=${e.importance} desc=${e.description ?: "-"}"
    }

    /** `dumpsys activity service dev.flick/.FlickInteractionService`. */
    fun dump(pw: PrintWriter) {
        val now = SystemClock.elapsedRealtime()
        fun ago(t: Long) = if (t == 0L) "never" else "${(now - t) / 1000}s ago"
        pw.println("FLICK DIAGNOSTICS")
        pw.println("  service ready: ${ago(serviceReadyAt)} (count $readyCount), last shutdown: ${ago(serviceShutdownAt)}")
        pw.println("  instance published: ${FlickInteractionService.instance != null}")
        pw.println("  last stage: $lastStage ${ago(lastStageAt)}, invocations this process: $invocation")
        pw.println("  index: ${SearchIndex.state} apps=${SearchIndex.apps.size} suggestions=${SearchIndex.suggestions.size}")
        pw.println("  ask ai: enabled=${Features.askAi} resolved=${AskAi.resolvedCount()}")
        pw.println("  process start: $startInfo")
        pw.println("  previous exits:")
        for (e in exitInfo) pw.println("    $e")
        pw.println("  recent events (wall clock):")
        synchronized(ring) { val f = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT); for (e in ring) pw.println("    ${f.format(Date(e.atMs))} ${e.text}") }
    }

    private fun wall(ms: Long?) = if (ms == null || ms <= 0) "?" else SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(Date(ms))
}
