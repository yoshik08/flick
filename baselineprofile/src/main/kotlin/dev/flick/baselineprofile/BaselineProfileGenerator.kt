package dev.flick.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Covers the hot path: service start → session show → typing → dismiss.
 * Run on the target phone: gradlew :app:generateBaselineProfile (Phase 5).
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun hotPath() = rule.collect(packageName = PKG, includeInStartupProfile = true) {
        device.executeShellCommand("cmd role add-role-holder android.app.role.ASSISTANT $PKG 0")
        repeat(80) { if (device.executeShellCommand("pidof $PKG").isNotBlank()) return@repeat; Thread.sleep(250) }
        Thread.sleep(2500)
        repeat(5) {
            device.pressKeyCode(KeyEvent.KEYCODE_ASSIST)
            Thread.sleep(900)
            device.pressKeyCode(KeyEvent.KEYCODE_M)
            device.pressKeyCode(KeyEvent.KEYCODE_A)
            Thread.sleep(300)
            device.click(device.displayWidth / 2, device.displayHeight / 10)
            Thread.sleep(600)
        }
    }

    private companion object {
        const val PKG = "dev.flick"
    }
}
