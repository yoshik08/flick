package dev.flick.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 20 opens via KEYCODE_ASSIST (the same path PhoneWindowManager takes for the assist gesture),
 * T_show read from the trace. Run with scripts\bench.ps1.
 *
 * Instrumentation args: compilation=partial|full|none|ignore, iterations=N.
 */
@OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
@RunWith(AndroidJUnit4::class)
class OpenBenchmark {

    @get:Rule val rule = MacrobenchmarkRule()

    private val args = InstrumentationRegistry.getArguments()
    private val compilation = when (args.getString("compilation", "partial")) {
        "full" -> CompilationMode.Full()
        "none" -> CompilationMode.None()
        "ignore" -> CompilationMode.Ignore()
        else -> CompilationMode.Partial()
    }

    @Test
    fun warmOpen() {
        var warmedUp = false
        rule.measureRepeated(
            packageName = Flick.PKG,
            metrics = listOf(FlickOpenMetric(), FrameTimingMetric()),
            iterations = args.getString("iterations", "20").toInt(),
            compilationMode = compilation,
            startupMode = null,
            setupBlock = {
                if (!warmedUp) {
                    Flick.ensureAssistant(device)
                    Thread.sleep(2500)
                    repeat(3) {
                        Flick.open(device)
                        Thread.sleep(900)
                        Flick.dismiss(device)
                        Thread.sleep(600)
                    }
                    warmedUp = true
                } else {
                    Flick.dismiss(device)
                    Thread.sleep(600)
                }
            },
        ) {
            Flick.open(device)
            // Fixed wait instead of polling the UI: polling would run in Flick's process mid-frame.
            Thread.sleep(700)
        }
    }

    @Test
    fun coldOpen() {
        rule.measureRepeated(
            packageName = Flick.PKG,
            metrics = listOf(FlickOpenMetric(), FrameTimingMetric()),
            iterations = args.getString("iterations", "8").toInt(),
            compilationMode = compilation,
            startupMode = null,
            setupBlock = {
                Flick.ensureAssistant(device)
                Flick.dismiss(device)
                Flick.killAndWaitForRestart(device)
            },
        ) {
            Flick.open(device)
            Thread.sleep(1500)
        }
    }
}
