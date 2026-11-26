package dev.flick.benchmark

import android.util.Log
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.TraceMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.traceprocessor.TraceProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T_key with 300 index entries: open with the corner swipe, tap real Gboard keys (touch boost + IME
 * commitText, like a thumb). Reports T_key from the app's `Flick.key` async slices and logs (tag
 * FlickBench) the top slices inside them, for breaking down a regression.
 */
@OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class TypingBenchmark {

    @get:Rule val rule = MacrobenchmarkRule()

    // Gboard QWERTY key centres on the target phone (1080x2414 @ 480 dpi).
    private fun key(c: Char): Pair<Int, Int> {
        val rows = listOf(Triple(1736, 59, "qwertyuiop"), Triple(1888, 113, "asdfghjkl"), Triple(2043, 219, "zxcvbnm"))
        for ((y, x0, keys) in rows) keys.indexOf(c).let { if (it >= 0) return (x0 + (107.2 * it).toInt()) to y }
        error("no key for $c")
    }

    @Test
    fun typeWords() {
        var prepared = false
        val words = listOf("maps", "cam", "gall", "set", "phot")
        rule.measureRepeated(
            packageName = Flick.PKG,
            metrics = listOf(KeyMetric(), FrameTimingMetric()),
            iterations = words.size,
            compilationMode = CompilationMode.Ignore(),
            startupMode = null,
            setupBlock = {
                if (!prepared) {
                    Flick.ensureAssistant(device)
                    device.executeShellCommand("am broadcast -n dev.flick/.DebugReceiver --ei pad 300 --es plugins none")
                    Thread.sleep(2500)
                    prepared = true
                }
                Flick.dismiss(device)
                Thread.sleep(600)
                device.swipe(15, 2400, 300, 2120, 6)
                Thread.sleep(900)
            },
        ) {
            for (c in words[iteration!! % words.size]) {
                val (x, y) = key(c)
                device.click(x, y)
                Thread.sleep(150)
            }
        }
    }

    private class KeyMetric : TraceMetric() {
        override fun getMeasurements(captureInfo: CaptureInfo, traceSession: TraceProcessor.Session): List<Measurement> {
            val pkg = captureInfo.targetPackageName
            val keys = traceSession.query(
                """
                select s.ts as ts, s.dur as dur from slice s join process_track pt on s.track_id = pt.id join process p using(upid)
                where s.name = 'Flick.key' and p.name like '$pkg%' and s.dur > 0 order by s.ts
                """,
            ).map { it.long("ts") to it.long("dur") }.toList()
            if (keys.isEmpty()) return emptyList()
            val within = keys.joinToString(" or ") { (ts, dur) -> "(s.ts >= $ts and s.ts < ${ts + dur})" }
            val top = traceSession.query(
                """
                select t.name as thread, s.name as name, sum(s.dur) as d, count(*) as n from slice s
                  join thread_track tt on s.track_id = tt.id join thread t using(utid) join process p using(upid)
                where p.name like '$pkg%' and s.depth < 8 and ($within)
                group by 1, 2 order by d desc limit 40
                """,
            ).joinToString("\n") { r -> "  %7.2f ms  x%-3d %s  %s".format(r.long("d") / 1e6 / keys.size, r.long("n"), r.string("thread"), r.string("name")) }
            Log.i("FlickBench", "typing keys=${keys.size} (per-key average)\n$top")
            return listOf(Measurement("tKeyMs", keys.map { it.second / 1e6 }))
        }
    }
}
