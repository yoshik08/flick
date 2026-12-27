package dev.flick

import android.app.Activity
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.CancellationSignal
import android.os.Process
import android.util.LruCache
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The real SearchPanel (Robolectric native graphics + Compose UI test idling) with a fake index.
 * Behaviour regressions for vNext steps 1 and 3 run in every test pass. With `-Pflick.shots=1` the
 * screenshot tests also write PNGs to perf/shots, and only AFTER asserting what is on screen (the v1.2
 * harness drew before Compose settled and saved stale frames).
 *
 *   .\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelTest -Pflick.shots=1
 *
 * Icons are flat stand-ins (no brand artwork); the phone draws the real app icons.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h805dp-xxhdpi")
class PanelTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var panel: SearchPanel
    private val gate = Gate()

    /** A delayed "web" provider: answers when the gate is open. */
    private class Gate {
        @Volatile var latch = CountDownLatch(0)
        fun close() { latch = CountDownLatch(1) }
        fun open() = latch.countDown()
    }

    private inner class FakeWeb : Plugin {
        override val id = "web"
        override val title = "Web search"
        override val defaultEnabled = false
        override val requiredPermissions = emptyArray<String>()
        override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
            val l = gate.latch
            while (!l.await(5, TimeUnit.MILLISECONDS)) cancel.throwIfCanceled()
            return listOf(Hit("web:$query", "Search the web for “$query”") { s ->
                s.startIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://search.example/?q=" + Uri.encode(query))))
            })
        }
    }

    private val labels = listOf(
        "Maps" to 0xFF34A853, "Camera" to 0xFF5F6368, "Photos" to 0xFFFBBC04, "Spotify" to 0xFF1DB954,
        "WhatsApp" to 0xFF25D366, "Instagram" to 0xFFE1306C, "Chrome" to 0xFF4285F4, "Settings" to 0xFF607D8B,
        "Mail" to 0xFFD93025, "Calendar" to 0xFF1A73E8, "Clock" to 0xFF3C4043, "Files" to 0xFF0B57D0,
        "Magisk" to 0xFF00AF9C, "Market" to 0xFF01875F, "Messages" to 0xFF0B57D0,
    )
    private val aiColors = listOf(0xFF10A37F, 0xFFD97757, 0xFF4C8DF6, 0xFF7B61FF)
    private lateinit var aiTargets: List<AiTarget>

    @After fun tearDown() {
        PluginRunner.deadlineMs = PluginRunner.DEADLINE_MS
        gate.open()
        PluginRunner.cancel()
        setStatic(PluginRegistry::class.java, "enabled", emptyList<Plugin>())
        setStatic(Features::class.java, "askAi", true)
        setStatic(Features::class.java, "aiOrder", AskAi.PROVIDERS.map { it.pkg })
        setStatic(AskAi::class.java, "resolved", emptyList<AiTarget>())
    }

    // ---------------- setup ----------------

    private fun open(plugins: List<Plugin> = emptyList(), order: List<String>? = null) {
        val me = Process.myUserHandle()
        fun entry(label: String, pkg: String) = AppEntry("$pkg/Main/0", label, ComponentName(pkg, "$pkg.Main"), me, 1, MatchKey.of(label))
        val apps = labels.map { (l, _) -> entry(l, "app.${l.lowercase()}") }
        val aiApps = AskAi.PROVIDERS.map { entry(it.name, it.pkg) }
        setStatic(SearchIndex::class.java, "apps", apps + aiApps)
        setStatic(SearchIndex::class.java, "suggestions", apps.take(8))
        setStatic(SearchIndex::class.java, "state", SearchIndex.State.READY)
        setStatic(SearchIndex::class.java, "imeHeightPx", 0)
        aiTargets = AskAi.PROVIDERS.mapIndexed { i, p -> AiTarget(p, aiApps[i], null) }
        setStatic(AskAi::class.java, "resolved", aiTargets)
        if (order != null) setStatic(Features::class.java, "aiOrder", order)
        setStatic(PluginRegistry::class.java, "enabled", plugins)
        @Suppress("UNCHECKED_CAST")
        val mem = getStatic(IconCache::class.java, "mem") as LruCache<String, Bitmap>
        (apps + aiApps).forEachIndexed { i, e ->
            val color = if (i < labels.size) labels[i].second else aiColors[i - labels.size]
            mem.put("${e.key.hashCode()}_${e.version}.png", fakeIcon(e.label, color.toInt()))
        }
        rule.runOnUiThread {
            val a = rule.activity
            a.actionBar?.hide()
            a.window.setBackgroundDrawable(wallpaper(night(a)))
            panel = SearchPanel(a, FlickSession(a))
            a.setContentView(panel.view)
            panel.show()
        }
        rule.waitForIdle()
    }

    private fun field() = rule.onNode(hasSetTextAction())
    private fun type(text: String) {
        if (text.isEmpty()) field().performTextClearance() else field().performTextReplacement(text)
        rule.waitForIdle()
    }
    private fun exists(text: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun topOf(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
    private fun clipboard() = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()
    private fun started(): Intent? {
        // Launches run on their own thread: wait for any in flight, so "nothing launched" means it.
        Thread.getAllStackTraces().keys.filter { it.name == "flick-launch" }.forEach { it.join(3000) }
        return shadowOf(rule.activity as Activity).nextStartedActivity
    }
    private fun aiChanged() = rule.runOnUiThread { panel.onAiChanged() }

    // ---------------- step 1: Ask AI hidden until typed ----------------

    @Test fun askAi_hiddenUntilTyped_shownWithOrWithoutMatches_heightReclaimed() {
        open()
        assertTrue("blank open: no Ask AI card", !exists("Ask AI"))
        assertTrue(exists("Maps"))
        val gridTop = topOf("Maps")

        type("m")
        assertTrue("one character shows it", exists("Ask AI"))
        type("ma")
        assertTrue("continued typing keeps it", exists("Ask AI") && exists("Magisk"))
        type("how tall is everest")
        assertTrue("no app match: card + Ask row", exists("Ask AI") && exists("Ask ChatGPT"))
        type("12*7")
        assertTrue("calculation: card + answer", exists("Ask AI") && exists("84"))

        type("   ")
        assertTrue("whitespace-only hides it", !exists("Ask AI"))
        assertEquals("whitespace: grid back where it was", gridTop, topOf("Maps"), 0.5f)

        type("ma")
        type("")
        assertTrue("cleared: hidden", !exists("Ask AI"))
        assertEquals("cleared: the whole AI row and spacer are given back", gridTop, topOf("Maps"), 0.5f)

        type("ma")
        rule.runOnUiThread { panel.hide(); panel.show() }
        rule.waitForIdle()
        assertTrue("dismiss + reopen: blank and hidden", !exists("Ask AI") && exists("Maps"))
        assertEquals(gridTop, topOf("Maps"), 0.5f)
    }

    @Test fun askAi_offOrNoTargets_neverShown_reEnableShowsAgain() {
        open()
        setStatic(Features::class.java, "askAi", false)
        aiChanged()
        type("ma")
        assertTrue("feature off", !exists("Ask AI"))
        type("how tall is everest")
        assertTrue("feature off: no Ask row, plain empty state", !exists("Ask ChatGPT") && exists("No apps match “how tall is everest”"))

        setStatic(Features::class.java, "askAi", true)
        setStatic(AskAi::class.java, "resolved", emptyList<AiTarget>())
        aiChanged()
        type("ma")
        assertTrue("no AI app installed", !exists("Ask AI"))

        setStatic(AskAi::class.java, "resolved", aiTargets)
        aiChanged()
        rule.waitForIdle()
        assertTrue("re-enabled without restart", exists("Ask AI"))
    }

    // ---------------- step 3: row, highlight and Go agree ----------------

    @Test fun zzqx_goNeverOpensTheOldQuery_waitsForTheCurrentOne() {
        PluginRunner.deadlineMs = 60_000 // the gate, not the test clock, decides when the provider answers
        open(plugins = listOf(FakeWeb()))
        type("zzqx")
        rule.waitUntil(3000) { exists("Search the web for “zzqx”") }

        gate.close() // the next query's provider is slow
        type("zzqxy")
        assertTrue("old query's row is gone with the keystroke", !exists("Search the web for “zzqx”"))
        assertTrue("no AI fallback while this query's plugins run", !exists("Ask ChatGPT"))

        field().performImeAction() // Go before the provider answers
        rule.waitForIdle()
        assertNull("nothing launched for a destination that isn't on screen", started())
        assertNull("and nothing copied", clipboard())

        gate.open()
        rule.waitUntil(3000) { shadowOf(rule.activity as Activity).peekNextStartedActivity() != null }
        assertEquals("Go acted on the CURRENT query once it answered", "zzqxy", started()!!.data!!.getQueryParameter("q"))
        assertNull("exactly one launch", started())
    }

    @Test fun slowProviderPastDeadline_goDoesWhatIsThenPresented() {
        open(plugins = listOf(FakeWeb()))
        gate.close()
        type("zzqx") // the provider never answers in time; the deadline delivers no web section
        rule.mainClock.advanceTimeBy(PluginRunner.DEADLINE_MS + 50)
        rule.waitUntil(3000) { exists("Ask ChatGPT") }
        assertTrue(!exists("Search the web for “zzqx”"))
        field().performImeAction()
        rule.waitForIdle()
        assertEquals("the presented row (Ask ChatGPT) is what Go did", "zzqx", clipboard())
        assertNull(started())
    }

    @Test fun go_noMatch_asksPreferredAi_inTheUsersOrder() {
        open(order = listOf("com.anthropic.claude", "com.openai.chatgpt", "com.google.android.apps.bard", "com.facebook.aura"))
        type("how tall is everest")
        assertTrue("reordered: Claude is first", exists("Ask Claude") && !exists("Ask ChatGPT"))
        field().performImeAction()
        rule.waitForIdle()
        // No share target in the fake: the presented action falls back to copy + open, with the current text.
        assertEquals("how tall is everest", clipboard())
    }

    /** Scrolled up to see more, then typed on: the new best match (what Go does) must be on screen. */
    @Test fun typingAfterScrolling_bringsTheBestMatchBack() {
        val many = object : Plugin {
            override val id = "files"
            override val title = "Files"
            override val defaultEnabled = false
            override val requiredPermissions = emptyArray<String>()
            override fun search(query: String, limit: Int, cancel: CancellationSignal) = List(20) { Hit("file:$it", "File $it") {} }
        }
        open(plugins = listOf(many))
        type("ma")
        rule.waitUntil(3000) { exists("File 0") }
        val best = rule.onNodeWithText("Magisk")
        best.assertIsDisplayed()
        rule.onNodeWithText("File 19").performScrollTo()
        best.assertIsNotDisplayed()
        type("mag")
        rule.waitUntil(3000) { exists("File 0") }
        rule.waitForIdle()
        best.assertIsDisplayed()
    }

    @Test fun hardwareEnter_onCalculation_copiesTheAnswer() {
        open()
        type("12*7")
        field().requestFocus()
        field().performKeyInput { pressKey(Key.Enter) }
        rule.waitForIdle()
        assertEquals("84", clipboard())
    }

    @Test fun hideAndReopen_withPluginWorkInFlight_dropsIt() {
        open(plugins = listOf(FakeWeb()))
        gate.close()
        type("zz")
        field().performImeAction() // pending Go
        rule.runOnUiThread { panel.hide() }
        gate.open()
        Thread.sleep(50)
        rule.waitForIdle()
        rule.runOnUiThread { panel.show() }
        rule.waitForIdle()
        assertTrue("no late rows after reopen", !exists("Search the web for “zz”"))
        assertNull("the pending Go died with the hide", started())
    }

    // ---------------- screenshots (-Pflick.shots=1) ----------------

    @Test fun shotsLight() = shots()

    @Config(qualifiers = "+night")
    @Test fun shotsDark() = shots()

    private fun shots() {
        // "Remove animations": the settled frame (Choreo.motionEnabled()).
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        open()
        val mode = if (night(rule.activity)) "dark" else "light"
        fun shot(name: String, vararg mustShow: String, mustNotShow: List<String> = emptyList()) {
            rule.waitForIdle()
            for (t in mustShow) assertTrue("$name: expected \"$t\" on screen", exists(t))
            for (t in mustNotShow) assertTrue("$name: \"$t\" must not be on screen", !exists(t))
            save("vnext-$mode-$name")
        }
        shot("blank", "Maps", "Spotify", mustNotShow = listOf("Ask AI"))
        type("ma")
        shot("typing-ai", "Magisk", "Maps", "Ask AI", mustNotShow = listOf("Spotify"))
        type("how tall is everest")
        shot("no-match", "Ask ChatGPT", "Ask AI")
        type("12*7")
        shot("calculator", "84", "Tap to copy", "Ask AI")
        setStatic(Features::class.java, "askAi", false)
        aiChanged()
        type("ma")
        shot("ai-off", "Magisk", mustNotShow = listOf("Ask AI"))
    }

    @Test fun settingsShots() {
        if (System.getProperty("flick.shots") != "1") return
        for (night in listOf(false, true)) {
            org.robolectric.RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val root = activity.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3600, View.MeasureSpec.AT_MOST))
            write(root, "vnext-${if (night) "dark" else "light"}-settings", root.measuredHeight.coerceAtLeast(2415))
            activity.finish()
        }
    }

    private fun save(name: String) {
        if (System.getProperty("flick.shots") != "1") return
        var done = false
        rule.runOnUiThread { write(rule.activity.window.decorView, name, 2415); done = true }
        assertTrue(done)
    }

    private fun write(root: View, name: String, height: Int) {
        val out = File(System.getProperty("flick.shotsDir") ?: "perf/shots").apply { mkdirs() }
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, height)
        val bmp = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ---------------- helpers ----------------

    private fun night(a: Activity) =
        a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun wallpaper(night: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (night) intArrayOf(0xFF1B2A4A.toInt(), 0xFF3B1F4F.toInt(), 0xFF0E3B3A.toInt()) else intArrayOf(0xFF9CC3F5.toInt(), 0xFFF3B7C9.toInt(), 0xFFA8E6CF.toInt()),
    )

    private fun fakeIcon(label: String, color: Int): Bitmap {
        val px = 168
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val dark = Color.rgb((Color.red(color) * 0.7f).toInt(), (Color.green(color) * 0.7f).toInt(), (Color.blue(color) * 0.7f).toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), color, dark, Shader.TileMode.CLAMP) }
        c.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), px * 0.24f, px * 0.24f, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE; textSize = px * 0.46f; typeface = Typeface.create(Typeface.DEFAULT, 600, false); textAlign = Paint.Align.CENTER
        }
        c.drawText(label.take(1), px / 2f, px / 2f - (t.descent() + t.ascent()) / 2f, t)
        return b
    }

    private fun getStatic(c: Class<*>, name: String): Any = c.getDeclaredField(name).apply { isAccessible = true }.get(null)!!
    private fun setStatic(c: Class<*>, name: String, v: Any) {
        c.getDeclaredField(name).apply { isAccessible = true }.set(null, v)
    }
}
