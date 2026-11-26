package dev.flick.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline + startup profile for the hot path, generated on the target phone:
 * service start → session show (corner swipe) → typing (real Gboard key taps) → results → dismiss.
 *   .\gradlew.bat :app:generateBaselineProfile   (from C:\Kalej\flick)
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule val rule = BaselineProfileRule()

    // Gboard QWERTY key centres on the target phone (1080x2414 @ 480 dpi).
    private fun key(c: Char): Pair<Int, Int> {
        val rows = listOf(Triple(1736, 59, "qwertyuiop"), Triple(1888, 113, "asdfghjkl"), Triple(2043, 219, "zxcvbnm"))
        for ((y, x0, keys) in rows) keys.indexOf(c).let { if (it >= 0) return (x0 + (107.2 * it).toInt()) to y }
        error("no key for $c")
    }

    @Test
    fun hotPath() = rule.collect(packageName = PKG, includeInStartupProfile = true) {
        device.executeShellCommand("cmd role add-role-holder android.app.role.ASSISTANT $PKG 0")
        for (i in 0 until 80) {
            if (device.executeShellCommand("pidof $PKG").isNotBlank()) break
            Thread.sleep(250)
        }
        Thread.sleep(2500) // index + icons
        for (word in listOf("maps", "cam", "set", "wh")) {
            device.swipe(15, 2400, 300, 2120, 6) // the assistant corner gesture
            Thread.sleep(900)
            for (c in word) {
                val (x, y) = key(c)
                device.click(x, y)
                Thread.sleep(150)
            }
            Thread.sleep(300)
            device.click(device.displayWidth / 2, 120) // tap outside = dismiss
            Thread.sleep(600)
        }
    }

    private companion object {
        const val PKG = "dev.flick"
    }
}
