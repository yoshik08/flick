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

/**
 * Fallback entry points (for when the corner gesture isn't available): a Quick Settings tile and a
 * launcher shortcut. Both go through this invisible trampoline, which asks the running assistant
 * service to show its session; the tile needs an activity so the shade collapses first.
 */
class OpenFlickActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!FlickInteractionService.open()) {
            // Not the assistant (yet): explain in Settings instead of doing nothing.
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        finish()
    }
}

class FlickTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            state = if (FlickInteractionService.instance != null) Tile.STATE_INACTIVE else Tile.STATE_UNAVAILABLE
            updateTile()
        }
    }

    override fun onClick() {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, OpenFlickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        startActivityAndCollapse(pi)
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
        Log.i(Perf.TAG, "debug: apps=${SearchIndex.apps.size} plugins=${PluginRegistry.enabled.map { it.id }}")
    }
}
