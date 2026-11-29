package dev.flick

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.service.voice.VoiceInteractionSession
import android.view.Display
import android.view.View
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The real FlickSession against a stand-in system server. `VoiceInteractionSession.hide()` only ASKS the
 * server; the framework hides the window when the server's answer is handled on our main thread. The panel
 * must be gone without that answer: it can be late (main thread busy launching) or never come.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h805dp-xxhdpi")
class FlickSessionTest {
    private lateinit var session: FlickSession
    private var hideRequests = 0
    private val launches = CopyOnWriteArrayList<String>()

    @Before fun setUp() {
        val iface = Class.forName("com.android.internal.app.IVoiceInteractionManagerService")
        val server = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, m, _ ->
            if (m.name == "hideSessionFromSession") hideRequests++ // and never answers
            when (m.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }
        // Built inside a service on the phone; any visual context does here.
        val visual = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        session = FlickSession(object : ContextWrapper(visual) {
            // The framework wraps the session's context in a window context: keep it this recording one.
            override fun createWindowContext(display: Display, type: Int, options: Bundle?): Context = this
            override fun createWindowContext(type: Int, options: Bundle?): Context = this
            override fun startActivity(intent: Intent, options: Bundle?) {
                launches += "${intent.action} main=${Looper.myLooper() == Looper.getMainLooper()}"
                if (intent.action == "nobody.takes.this") throw ActivityNotFoundException()
            }
        })
        call("doCreate", iface to server, IBinder::class.java to Binder())
    }

    @After fun tearDown() = call("doDestroy")

    @Test fun launchingAnApp_hidesThePanelInTheSameCall() {
        show()
        session.launchApp(app)
        assertTrue("gone before the call returns, with no answer from the system", !onScreen())
        assertEquals(1, hideRequests)
    }

    @Test fun openingAnIntent_andBack_hideInTheSameCall() {
        show()
        session.startIntent(Intent(Intent.ACTION_VIEW))
        assertTrue("web / Play row", !onScreen())
        show()
        session.onBackPressed()
        assertTrue("back", !onScreen())
    }

    @Test fun reopens_whetherOrNotTheSystemAnsweredTheHide() {
        show()
        session.close()
        show() // no hide ever arrived: the framework still thinks the window is up
        session.close()
        assertTrue("and it can be dismissed again", !onScreen())
        call("doHide") // the normal case: the answer arrives after we're already gone
        assertTrue(!onScreen())
        show()
    }

    /** A launch can take the system a while; on the main thread it would hold back the frame that hides us. */
    @Test fun launchesOffTheMainThread_andStillFallsBack() {
        show()
        session.startIntent(Intent("nobody.takes.this"), fallback = Intent("fallback"))
        settle(3000) { launches.size == 2 }
        assertEquals(listOf("nobody.takes.this main=false", "fallback main=false"), launches)
        assertEquals("one dismiss", 1, hideRequests)
    }

    /** Two fingers, or a second tap before the hidden window's last frame: one launch, not two. */
    @Test fun secondTapAfterALaunch_isIgnored() {
        show()
        session.startIntent(Intent("first"))
        session.startIntent(Intent("second"))
        settle { false }
        assertEquals(listOf("first main=false"), launches)
        show()
        session.startIntent(Intent("third"))
        settle { launches.size == 2 }
        assertEquals("the next open launches again", "third main=false", launches.last())
    }

    private fun settle(ms: Long = 300, done: () -> Boolean) {
        val end = System.nanoTime() + ms * 1_000_000
        while (!done() && System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private val app = AppEntry("app.clash/Main/0", "Clash Royale", ComponentName("app.clash", "app.clash.Main"), Process.myUserHandle(), 1, MatchKey.of("Clash Royale"))

    private fun show() {
        val cb = Class.forName("com.android.internal.app.IVoiceInteractionSessionShowCallback")
        call("doShow", Bundle::class.java to Bundle(), Int::class.javaPrimitiveType!! to 0, cb to null)
        shadowOf(Looper.getMainLooper()).idle() // first frame. Never idled after a dismiss: that's the point.
        assertTrue("panel up", onScreen())
    }

    private fun onScreen() = session.window.window!!.decorView.let { it.isAttachedToWindow && it.visibility == View.VISIBLE }

    /** The framework's own entry points (package-private), as its message handler calls them. */
    private fun call(name: String, vararg args: Pair<Class<*>, Any?>) {
        VoiceInteractionSession::class.java.getDeclaredMethod(name, *args.map { it.first }.toTypedArray())
            .apply { isAccessible = true }
            .invoke(session, *args.map { it.second }.toTypedArray())
    }
}
