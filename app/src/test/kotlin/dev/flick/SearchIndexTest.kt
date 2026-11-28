package dev.flick

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Regression for the 1.3.0 "Loading your apps…" bug: the index must load when started from ANY part of
 * Flick (here: a plain context, as the session does), and a partly corrupt snapshot must still give the
 * readable apps instead of an empty, forever-loading panel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SearchIndexTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before fun reset() {
        fun set(name: String, v: Any?) = SearchIndex::class.java.getDeclaredField(name).apply { isAccessible = true }.set(null, v)
        set("apps", emptyList<AppEntry>())
        set("suggestions", emptyList<AppEntry>())
        set("state", SearchIndex.State.IDLE)
        set("lastError", null)
        set("appContext", null)
        set("attempts", 0)
        set("callbackRegistered", false)
        (SearchIndex::class.java.getDeclaredField("loading").apply { isAccessible = true }.get(null) as AtomicBoolean).set(false)
    }

    private fun waitWhileLoading() {
        val until = System.currentTimeMillis() + 5000
        while ((SearchIndex.state == SearchIndex.State.LOADING || SearchIndex.state == SearchIndex.State.IDLE) && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        Thread.sleep(50) // let the Io thread finish the publish it is in
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun startedFromTheSessionPath_loadsReadableSnapshotRows_skipsCorruptOnes() {
        File(app.filesDir, "apps.tsv").writeText(
            listOf(
                "com.example.brave\tcom.example.brave.Main\t0\t11\tBrave",
                "garbage line",
                "com.example.maps\tcom.example.maps.Main\tNaN\t12\tMaps", // bad serial: skipped, not fatal
                "com.example.camera\tcom.example.camera.Main\t0\t13\tCamera",
            ).joinToString("\n") + "\n",
        )
        SearchIndex.start(app) // not the assistant service: the session / Settings path
        waitWhileLoading()

        assertNotEquals("never stuck in loading", SearchIndex.State.LOADING, SearchIndex.state)
        assertNotEquals(SearchIndex.State.IDLE, SearchIndex.state)
        val labels = SearchIndex.apps.map { it.label }.toSet()
        assertTrue("readable rows survive: $labels", "Brave" in labels && "Camera" in labels)
        assertTrue("corrupt rows are skipped: $labels", "Maps" !in labels)
        assertEquals("brave is findable", "Brave", SearchIndex.search("brave", 1).single().label)
    }

    @Test fun startIsIdempotent_secondCallIsHarmless() {
        SearchIndex.start(app)
        SearchIndex.start(app)
        SearchIndex.start(app)
        waitWhileLoading()
        assertNotEquals(SearchIndex.State.LOADING, SearchIndex.state)
    }
}
