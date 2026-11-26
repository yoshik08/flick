package dev.flick.benchmark

import android.view.KeyEvent
import androidx.test.uiautomator.UiDevice

/** Driving Flick from a test: open the way the system does, dismiss the way a user does. */
internal object Flick {
    const val PKG = "dev.flick"

    fun ensureAssistant(device: UiDevice) {
        // Installing the APK can clear the role; re-apply it every run.
        device.executeShellCommand("cmd role add-role-holder android.app.role.ASSISTANT $PKG 0")
        waitForProcess(device)
    }

    fun waitForProcess(device: UiDevice): String {
        repeat(80) {
            val pid = device.executeShellCommand("pidof $PKG").trim()
            if (pid.isNotEmpty()) return pid
            Thread.sleep(250)
        }
        error("$PKG did not start; is it the assistant role holder?")
    }

    /** Kill everything; the system rebinds the assistant service within ~0.5 s. */
    fun killAndWaitForRestart(device: UiDevice) {
        device.executeShellCommand("am force-stop $PKG")
        waitForProcess(device)
        Thread.sleep(2500) // index + icons load; we measure a cold process, not a race with loading
    }

    fun open(device: UiDevice) {
        device.pressKeyCode(KeyEvent.KEYCODE_ASSIST)
    }

    /** Outside tap = Flick's own dismiss path. */
    fun dismiss(device: UiDevice) {
        device.click(device.displayWidth / 2, device.displayHeight / 10)
    }
}
