package dev.flick

import android.app.Activity
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Opened from the launcher icon; never on the hot path. Onboarding to the assistant role, plugin
 * switches (permissions requested only when one is switched on) and section order.
 */
class SettingsActivity : Activity(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private var roleHeld by mutableStateOf(false)
    private var tick by mutableIntStateOf(0)
    private var message by mutableStateOf<String?>(null)
    private var pending: PluginInfo? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedState.performRestore(savedInstanceState)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        PluginRegistry.ensureLoaded(this) // the service may never have run yet (fresh install)
        Features.ensureLoaded(this)
        SearchIndex.start(this) // opening Settings also (re)loads the index if nothing else has
        window.setDecorFitsSystemWindows(false)
        window.decorView.setViewTreeLifecycleOwner(this)
        window.decorView.setViewTreeSavedStateRegistryOwner(this)
        setContentView(ComposeView(this).apply { setContent { Screen() } })
    }

    override fun onStart() { super.onStart(); lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START) }
    override fun onResume() {
        super.onResume()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        roleHeld = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        tick++ // refresh the Status card
    }
    override fun onPause() { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE); super.onPause() }
    override fun onStop() { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP); super.onStop() }
    override fun onDestroy() { lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY); super.onDestroy() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); savedState.performSave(outState) }

    private fun setUpAssistant() {
        // Ask RoleManager first; on this phone the assistant role isn't requestable (the request returns
        // immediately), so fall back to the system "Default digital assistant" screen.
        val rm = getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT)) {
            try {
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), REQ_ROLE)
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        openAssistantSettings()
    }

    private fun openAssistantSettings() {
        for (action in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) {
            try {
                startActivity(Intent(action))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_ROLE) return
        roleHeld = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        if (!roleHeld) openAssistantSettings()
    }

    private fun toggle(info: PluginInfo, on: Boolean) {
        message = null
        if (!on || PluginRegistry.hasPermissions(info)) {
            PluginRegistry.setOn(info.id, on)
            tick++
            return
        }
        pending = info
        requestPermissions(info.permissions, REQ_PERM)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val info = pending ?: return
        pending = null
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            PluginRegistry.setOn(info.id, true)
        } else {
            message = "${info.title} stays off: permission not granted."
        }
        tick++
    }

    // ---- UI (same tokens as the panel) ----

    private class Colors(val bg: Color, val card: Color, val text: Color, val secondary: Color, val accent: Color, val track: Color)

    private fun colors(): Colors {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val p = Design.FROST.let { if (night) it.dark else it.light }
        return if (night) Colors(Color(0xFF0E0F12), Color(0xFF1C1D22), p.text, p.secondary, p.accent, Color(0xFF3A3C44))
        else Colors(Color(0xFFF2F3F7), Color(0xFFFFFFFF), p.text, p.secondary, p.accent, Color(0xFFD5D8E0))
    }

    @Composable
    private fun Screen() {
        @Suppress("UNUSED_VARIABLE") val t = tick
        val c = colors()
        val title = TextStyle(color = c.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        val body = TextStyle(color = c.text, fontSize = 16.sp)
        val small = TextStyle(color = c.secondary, fontSize = 13.sp)
        val header = TextStyle(color = c.secondary, fontSize = 13.sp, letterSpacing = 0.6.sp)
        Column(
            Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.systemBars)
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText("Flick", style = title)
            BasicText("Swipe in diagonally from a bottom corner to search.", style = small)
            Spacer(Modifier.height(4.dp))
            Card(c) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(16.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (roleHeld) Color(0xFF34C759) else Color(0xFFFF9F0A)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText("Default digital assistant", style = body)
                        BasicText(if (roleHeld) "Flick is set. You're good to go." else "Not set yet, so the corner swipe won't open Flick.", style = small)
                    }
                    if (!roleHeld) Pill("Set up", c) { setUpAssistant() }
                }
            }
            BasicText("SEARCH", style = header, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            Card(c) {
                PluginRow("Apps", "Always on. Ranked by what you open most.", checked = true, enabled = false, c = c, onToggle = {})
                for (id in PluginRegistry.order) {
                    val info = PluginRegistry.optional.first { it.id == id }
                    val note = if (id == "files") info.rationale + " Documents would need All files access, which Flick doesn't use." else info.rationale
                    // A permission Android took back means it isn't searching: show it off, so switching it on asks again.
                    PluginRow(info.title, note, PluginRegistry.isOn(id) && PluginRegistry.hasPermissions(info), enabled = true, c = c, onToggle = { toggle(info, it) },
                        onUp = { PluginRegistry.move(id, -1); tick++ }, onDown = { PluginRegistry.move(id, +1); tick++ })
                }
            }
            message?.let { BasicText(it, style = small.copy(color = c.accent), modifier = Modifier.padding(start = 4.dp)) }
            BasicText("Results from sources lower in this list appear further from the search field.", style = small, modifier = Modifier.padding(start = 4.dp))
            BasicText("EXTRAS", style = header, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            Card(c) {
                PluginRow("Ask AI", aiNote(), Features.askAi, enabled = true, c = c, onToggle = { Features.setAskAi(this@SettingsActivity, it); tick++ })
                if (Features.askAi) {
                    AskAi.ordered().forEachIndexed { i, p ->
                        val note = when {
                            !installed(p.pkg) -> "Not installed"
                            i == firstInstalledIndex() -> "Go asks this one when nothing matches"
                            else -> "Installed"
                        }
                        OrderRow(p.name, note, c,
                            onUp = { Features.moveAi(this@SettingsActivity, p.pkg, -1); tick++ },
                            onDown = { Features.moveAi(this@SettingsActivity, p.pkg, +1); tick++ })
                    }
                }
                PluginRow(
                    "Open apps from their icon", "Apps grow out of the icon you tapped, using Android's own launch animation. Looks nicer, opens slower.",
                    Features.launchAnim == "scale", enabled = true, c = c,
                    onToggle = { Features.setLaunchAnim(this@SettingsActivity, if (it) "scale" else "quick"); tick++ },
                )
                PluginRow(
                    "Calculator", "Type 12*7 or 15% * 80 and the answer shows up. Tap it, or press Go, to copy it.",
                    Features.calculator, enabled = true, c = c, onToggle = { Features.setCalculator(this@SettingsActivity, it); tick++ },
                )
            }
            BasicText("Long-press any app in Flick to open its App info.", style = small, modifier = Modifier.padding(start = 4.dp))
            BasicText("STATUS", style = header, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
            Card(c) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (line in statusLines()) BasicText(line, style = small)
                }
            }
            BasicText("Flick $version", style = small, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
    }

    private val version by lazy {
        try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: PackageManager.NameNotFoundException) { "" }
    }

    /** What a screenshot of Settings should tell us when something's wrong (same facts as `dumpsys`). */
    private fun statusLines(): List<String> {
        val svc = if (FlickInteractionService.instance != null) "running" else "not running (Android hasn't started it yet)"
        val index = when (SearchIndex.state) {
            SearchIndex.State.READY -> "${SearchIndex.apps.size} apps ready"
            SearchIndex.State.LOADING, SearchIndex.State.IDLE -> "loading…"
            SearchIndex.State.DEGRADED -> "${SearchIndex.apps.size} apps (from cache; refresh failed, retrying)"
            SearchIndex.State.FAILED -> "failed, retrying"
        }
        return listOfNotNull(
            "Assistant service: $svc",
            "Apps: $index",
            SearchIndex.lastError?.let { "Last error: $it" },
            "Last open: ${Diag.lastStage}",
        )
    }

    /** Settings only (the panel uses the index): is this Ask AI app installed? */
    private fun installed(pkg: String) =
        try { packageManager.getApplicationInfo(pkg, 0); true } catch (_: PackageManager.NameNotFoundException) { false }

    private fun firstInstalledIndex() = AskAi.ordered().indexOfFirst { installed(it.pkg) }

    private fun aiNote(): String {
        val base = "Tap an AI app above the search field to send it what you typed. Long-press copies it and opens the app."
        return if (AskAi.PROVIDERS.none { installed(it.pkg) }) "$base None of them is installed yet." else base
    }

    @Composable
    private fun OrderRow(title: String, note: String, c: Colors, onUp: () -> Unit, onDown: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(title, style = TextStyle(color = c.text, fontSize = 15.sp))
                BasicText(note, style = TextStyle(color = c.secondary, fontSize = 12.sp))
            }
            Arrow("↑", c, onUp)
            Arrow("↓", c, onDown)
        }
    }

    @Composable
    private fun Card(c: Colors, content: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.card)) { content() }
    }

    @Composable
    private fun Pill(label: String, c: Colors, onClick: () -> Unit) {
        Box(
            Modifier.height(40.dp).clip(CircleShape).background(c.accent).clickable(onClick = onClick).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { BasicText(label, style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)) }
    }

    @Composable
    private fun PluginRow(
        title: String, note: String, checked: Boolean, enabled: Boolean, c: Colors,
        onToggle: (Boolean) -> Unit, onUp: (() -> Unit)? = null, onDown: (() -> Unit)? = null,
    ) {
        Row(
            Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(title, style = TextStyle(color = c.text, fontSize = 16.sp))
                BasicText(note, style = TextStyle(color = c.secondary, fontSize = 13.sp))
            }
            if (onUp != null && onDown != null) {
                Arrow("↑", c, onUp)
                Arrow("↓", c, onDown)
            }
            Spacer(Modifier.width(8.dp))
            // Visual switch; the whole row is the accessible toggle.
            Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(if (checked) c.accent else c.track).padding(4.dp)) {
                Box(Modifier.size(24.dp).align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).clip(CircleShape).background(Color.White))
            }
        }
    }

    @Composable
    private fun Arrow(glyph: String, c: Colors, onClick: () -> Unit) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            BasicText(glyph, style = TextStyle(color = c.secondary, fontSize = 18.sp))
        }
    }

    private companion object {
        const val REQ_ROLE = 1
        const val REQ_PERM = 2
    }
}
