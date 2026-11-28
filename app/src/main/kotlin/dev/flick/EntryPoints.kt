package dev.flick

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.view.WindowManager
import android.widget.Toast

/**
 * Fallback entry points (for when the corner gesture isn't available): a Quick Settings tile and a
 * launcher shortcut. Both go through this trampoline, which asks the running assistant service to show
 * its session; the tile needs an activity so the shade collapses first.
 *
 * vNext: "service not ready" and "Flick isn't the assistant" are different. Not ready (a rebind after the
 * process died, or right after an update/force-stop: launching this activity is itself what lets Android
 * bind a stopped package again) waits up to [WAIT_MS] for the service, invisible and touch-through, then
 * opens once. Not the assistant goes to setup. The corner gesture never comes here: it stays on Android's
 * assistant binding.
 */
class OpenFlickActivity : Activity() {
    private var cancelWait: (() -> Unit)? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        val source = intent.getStringExtra(EXTRA_FROM) ?: "shortcut"
        when (FlickInteractionService.open(this, source)) {
            FlickInteractionService.Open.REQUESTED -> finishOnce()
            FlickInteractionService.Open.NOT_CONFIGURED -> {
                Diag.note("explicit open from $source: Flick is not the assistant, opening setup")
                startActivity(Intent(this, SettingsActivity::class.java))
                finishOnce()
            }
            FlickInteractionService.Open.NOT_READY -> {
                Diag.note("explicit open from $source: assistant role held but service not ready, waiting")
                // One handoff only: whichever comes first, ready or timeout, finishes the trampoline.
                cancelWait = FlickInteractionService.whenReady {
                    if (!done) {
                        FlickInteractionService.open(this, "$source-after-rebind")
                        finishOnce()
                    }
                }
                Io.main.postDelayed({
                    if (!done) {
                        Diag.note("explicit open from $source: service still not ready after ${WAIT_MS}ms")
                        Toast.makeText(applicationContext, "Flick is starting up. Try again in a moment.", Toast.LENGTH_SHORT).show()
                        finishOnce()
                    }
                }, WAIT_MS)
            }
        }
    }

    private fun finishOnce() {
        if (done) return
        done = true
        cancelWait?.invoke()
        finish()
        overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
    }

    override fun onDestroy() {
        done = true
        cancelWait?.invoke()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FROM = "dev.flick.from"
        private const val WAIT_MS = 2500L
    }
}

class FlickTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            // Clickable whenever Flick is the assistant, even mid-rebind (the trampoline waits for it).
            val configured = FlickInteractionService.isConfigured(this@FlickTileService)
            state = if (configured) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
            subtitle = when {
                !configured -> "Set up in Flick"
                FlickInteractionService.instance == null -> "Starting…"
                else -> null
            }
            updateTile()
        }
    }

    override fun onClick() {
        val intent = Intent(this, OpenFlickActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(OpenFlickActivity.EXTRA_FROM, "tile")
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    }
}

/**
 * Benchmarks and screenshots only. Protected by android.permission.DUMP, so only the shell (adb) can
 * send it:  adb shell am broadcast -n dev.flick/.DebugReceiver --ei pad 300 --es plugins settings,web
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("pad")) SearchIndex.debugPad(intent.getIntExtra("pad", 0))
        if (intent.getBooleanExtra("gc", false)) { // leak checks: count only objects that are really alive
            Runtime.getRuntime().gc()
            System.runFinalization()
            Runtime.getRuntime().gc()
        }
        intent.getStringExtra("plugins")?.let { ids ->
            PluginRegistry.ensureLoaded(context)
            val wanted = ids.split(',').filter { it.isNotBlank() }.toSet()
            for (info in PluginRegistry.optional) {
                val on = info.id in wanted && PluginRegistry.hasPermissions(info)
                if (PluginRegistry.isOn(info.id) != on) PluginRegistry.setOn(info.id, on)
            }
        }
        // On-device A/B of the launch animation: --es launchAnim scale|clip|off
        intent.getStringExtra("launchAnim")?.let { Features.setLaunchAnim(context, it) }
        // Diagnostics into logcat (same text as dumpsys activity service dev.flick/.FlickInteractionService).
        if (intent.getBooleanExtra("status", false)) {
            val sw = java.io.StringWriter()
            Diag.dump(java.io.PrintWriter(sw))
            sw.toString().lineSequence().forEach { Log.i(Diag.TAG, it) }
        }
        Log.i(Perf.TAG, "debug: apps=${SearchIndex.apps.size} plugins=${PluginRegistry.enabled.map { it.id }} launchAnim=${Features.launchAnim}")
    }
}
