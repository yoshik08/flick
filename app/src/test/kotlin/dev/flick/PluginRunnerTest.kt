package dev.flick

import android.os.CancellationSignal
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fake delayed providers against the real PluginRunner (vNext step 3): deliveries carry their query,
 * stale ones never arrive, only the latest query is queued per plugin, and a superseded search is
 * cancelled through its CancellationSignal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PluginRunnerTest {

    /** Blocks each search until [release]; records what ran and what was cancelled. */
    private class GatedPlugin(override val id: String) : Plugin {
        override val title = id
        override val defaultEnabled = false
        override val requiredPermissions = emptyArray<String>()
        val started: MutableList<String> = Collections.synchronizedList(ArrayList())
        val cancelled: MutableList<String> = Collections.synchronizedList(ArrayList())
        val concurrent = AtomicInteger()
        val maxConcurrent = AtomicInteger()
        @Volatile var gate = CountDownLatch(1)

        override fun search(query: String, limit: Int, cancel: CancellationSignal): List<Hit> {
            started += query
            maxConcurrent.accumulateAndGet(concurrent.incrementAndGet(), ::maxOf)
            try {
                val g = gate
                while (!g.await(5, TimeUnit.MILLISECONDS)) {
                    if (cancel.isCanceled) {
                        cancelled += query
                        throw android.os.OperationCanceledException()
                    }
                }
                return listOf(Hit("$id:$query", "$id $query") {})
            } finally {
                concurrent.decrementAndGet()
            }
        }

        fun release() = gate.countDown()
    }

    private lateinit var web: GatedPlugin
    private val deliveries: MutableList<Pair<String, List<Section>>> = ArrayList()

    @Before fun setUp() {
        web = GatedPlugin("web")
        setEnabled(listOf(web))
    }

    @After fun tearDown() {
        web.release()
        PluginRunner.cancel()
        settle()
        setEnabled(emptyList())
    }

    private fun setEnabled(list: List<Plugin>) {
        PluginRegistry::class.java.getDeclaredField("enabled").apply { isAccessible = true }.set(null, list)
    }

    private fun search(q: String) = PluginRunner.search(q) { forQuery, sections -> deliveries += forQuery to sections }

    /** Let pool threads post back, then run the main looper (and its delayed deadline) to idle. */
    private fun settle(ms: Long = 200, advance: Boolean = true) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        // Advancing the looper clock fires the 150 ms deadline; tests that mean "before the deadline" don't.
        if (advance) shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(PluginRunner.DEADLINE_MS + 50))
    }

    @Test fun deliveryIsTaggedWithItsQuery() {
        web.release()
        search("zzqx")
        settle()
        assertEquals(listOf("zzqx"), deliveries.map { it.first })
        assertEquals("web zzqx", deliveries.single().second.single().hits.single().title)
    }

    @Test fun rapidEdits_onlyLatestQueryDelivered_staleOneCancelled_oneInFlightPerPlugin() {
        search("z")
        // Exercise cancel-while-RUNNING deterministically: wait until "z" is inside the provider.
        val until = System.currentTimeMillis() + 2000
        while ("z" !in web.started && System.currentTimeMillis() < until) Thread.sleep(2)
        search("zz")
        search("zzq")
        search("zzqx") // z is running (blocked); zz and zzq are dropped; zzqx is queued
        settle(100, advance = false)
        web.release()
        web.gate = CountDownLatch(0)
        settle()
        assertEquals(listOf("zzqx"), deliveries.filter { it.second.isNotEmpty() }.map { it.first })
        assertTrue("z should have been cancelled: ${web.cancelled}", "z" in web.cancelled)
        assertTrue("intermediate queries never ran: ${web.started}", "zz" !in web.started && "zzq" !in web.started)
        assertEquals(1, web.maxConcurrent.get())
    }

    @Test fun deadline_deliversWhatArrived_lateResultDropped() {
        search("slow") // stays blocked past the 150 ms deadline
        settle(50)
        assertEquals("deadline delivery with no sections", listOf("slow" to emptyList<Section>()), deliveries.map { it.first to it.second })
        web.release()
        settle()
        assertEquals(1, deliveries.size) // the late answer is not delivered a second time
    }

    @Test fun hideWithWorkInFlight_nothingDelivered() {
        search("zz")
        settle(30, advance = false)
        PluginRunner.cancel() // panel hide
        web.release()
        settle()
        assertTrue("nothing may arrive after hide: $deliveries", deliveries.isEmpty())
    }
}
