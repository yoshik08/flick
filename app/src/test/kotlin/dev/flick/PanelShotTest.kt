package dev.flick

import android.app.Activity
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.Process
import android.util.LruCache
import android.view.View
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the real SearchPanel (Robolectric native graphics) with a fake index, so UI changes can be
 * looked at without the phone. Skipped unless run with `-Pflick.shots=1`; PNGs land in perf/shots.
 * Icons are flat stand-ins (no brand artwork); the phone draws the real app icons.
 *
 *   .\gradlew.bat :app:testDebugUnitTest --tests dev.flick.PanelShotTest -Pflick.shots=1
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h805dp-xxhdpi")
class PanelShotTest {

    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        private val reg = LifecycleRegistry.createUnsafe(this)
        private val ss = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = reg
        override val savedStateRegistry: SavedStateRegistry get() = ss.savedStateRegistry
        init {
            ss.performRestore(null)
            reg.currentState = Lifecycle.State.RESUMED
        }
    }

    private val labels = listOf(
        "Maps" to 0xFF34A853, "Camera" to 0xFF5F6368, "Photos" to 0xFFFBBC04, "Spotify" to 0xFF1DB954,
        "WhatsApp" to 0xFF25D366, "Instagram" to 0xFFE1306C, "Chrome" to 0xFF4285F4, "Settings" to 0xFF607D8B,
        "Mail" to 0xFFD93025, "Calendar" to 0xFF1A73E8, "Clock" to 0xFF3C4043, "Files" to 0xFF0B57D0,
        "Magisk" to 0xFF00AF9C, "Market" to 0xFF01875F, "Messages" to 0xFF0B57D0,
    )
    private val ai = listOf(
        "ChatGPT" to 0xFF10A37F, "Claude" to 0xFFD97757, "Gemini" to 0xFF4C8DF6, "Muse" to 0xFF7B61FF,
    )

    @Test fun shots() {
        assumeTrue(System.getProperty("flick.shots") == "1")
        // "Remove animations": the panel shows its settled frame directly (Choreo.motionEnabled()).
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        val out = File(System.getProperty("flick.shotsDir") ?: "perf/shots").apply { mkdirs() }
        for (night in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            render(night, out)
        }
    }

    @Test fun settingsShots() {
        assumeTrue(System.getProperty("flick.shots") == "1")
        val out = File(System.getProperty("flick.shotsDir") ?: "perf/shots").apply { mkdirs() }
        for (night in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
            shadowOf(Looper.getMainLooper()).idle()
            val root = activity.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3200, View.MeasureSpec.AT_MOST))
            save(root, File(out, "v1.2-${if (night) "dark" else "light"}-settings.png"), root.measuredHeight.coerceAtLeast(2415))
            activity.finish()
        }
    }

    private fun render(night: Boolean, out: File) {
        val ctx = RuntimeEnvironment.getApplication()
        val me = Process.myUserHandle()
        fun entry(label: String, pkg: String) = AppEntry("$pkg/Main/0", label, ComponentName(pkg, "$pkg.Main"), me, 1, MatchKey.of(label))
        val apps = labels.map { (l, _) -> entry(l, "app.${l.lowercase()}") }
        val aiApps = AskAi.PROVIDERS.map { entry(it.name, it.pkg) }
        setStatic(SearchIndex::class.java, "apps", apps + aiApps)
        setStatic(SearchIndex::class.java, "suggestions", apps.take(8))
        setStatic(SearchIndex::class.java, "imeHeightPx", 0)
        setStatic(AskAi::class.java, "targets", AskAi.PROVIDERS.mapIndexed { i, p -> AiTarget(p, aiApps[i], null) })
        @Suppress("UNCHECKED_CAST")
        val mem = getStatic(IconCache::class.java, "mem") as LruCache<String, Bitmap>
        (labels + ai).forEachIndexed { i, (l, color) ->
            val e = if (i < labels.size) apps[i] else aiApps[i - labels.size]
            mem.put("${e.key.hashCode()}_${e.version}.png", fakeIcon(l, color.toInt()))
        }

        val ctl = Robolectric.buildActivity(Activity::class.java)
        ctl.get().setTheme(R.style.Flick_Session) // no title bar: just the panel over a wallpaper
        val activity = ctl.setup().get()
        val owner = Owner()
        activity.window.decorView.setViewTreeLifecycleOwner(owner)
        activity.window.decorView.setViewTreeSavedStateRegistryOwner(owner)
        activity.window.setBackgroundDrawable(wallpaper(night))
        val session = FlickSession(activity)
        val panel = SearchPanel(activity, session)
        activity.setContentView(panel.view)
        panel.show()
        settle(panel)

        val query = field(panel, "query") as TextFieldState
        val mode = if (night) "dark" else "light"
        for ((name, q) in listOf("suggestions" to "", "typing" to "ma", "calculator" to "12*7", "empty" to "how tall is everest")) {
            query.setTextAndPlaceCursorAtEnd(q)
            shadowOf(Looper.getMainLooper()).idle()
            settle(panel)
            save(activity.window.decorView, File(out, "v1.2-$mode-$name.png"))
        }
        activity.finish()
    }

    private fun settle(@Suppress("UNUSED_PARAMETER") panel: SearchPanel) {
        repeat(4) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(16)) }
    }

    private fun save(root: View, f: File, height: Int = 2415) {
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, height)
        val bmp = Bitmap.createBitmap(1080, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun wallpaper(night: Boolean) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (night) intArrayOf(0xFF1B2A4A.toInt(), 0xFF3B1F4F.toInt(), 0xFF0E3B3A.toInt()) else intArrayOf(0xFF9CC3F5.toInt(), 0xFFF3B7C9.toInt(), 0xFFA8E6CF.toInt()),
    )

    private fun fakeIcon(label: String, color: Int): Bitmap {
        val px = 168
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), color, darker(color), Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), px * 0.24f, px * 0.24f, p)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE; textSize = px * 0.46f; typeface = Typeface.create(Typeface.DEFAULT, 600, false); textAlign = Paint.Align.CENTER
        }
        c.drawText(label.take(1), px / 2f, px / 2f - (t.descent() + t.ascent()) / 2f, t)
        return b
    }

    private fun darker(c: Int) = Color.rgb((Color.red(c) * 0.7f).toInt(), (Color.green(c) * 0.7f).toInt(), (Color.blue(c) * 0.7f).toInt())

    private fun field(o: Any, name: String): Any = o.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(o)!!
    private fun getStatic(c: Class<*>, name: String): Any = c.getDeclaredField(name).apply { isAccessible = true }.get(null)!!
    private fun setStatic(c: Class<*>, name: String, v: Any) {
        c.getDeclaredField(name).apply { isAccessible = true }.set(null, v)
    }
}
