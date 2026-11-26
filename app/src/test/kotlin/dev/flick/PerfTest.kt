package dev.flick

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerfTest {
    private val ms = 1_000_000L

    @Test fun usesServiceT0WhenItPrecedesTheSessionShortly() {
        assertTrue(chooseServiceT0(serviceT0Ns = 1_000 * ms, sessionT0Ns = 1_004 * ms))
    }

    @Test fun ignoresMissingServiceT0() {
        assertFalse(chooseServiceT0(serviceT0Ns = 0, sessionT0Ns = 1_004 * ms))
    }

    @Test fun ignoresServiceT0FromAnEarlierOpen() {
        assertFalse(chooseServiceT0(serviceT0Ns = 1_000 * ms, sessionT0Ns = 4_000 * ms))
    }

    @Test fun ignoresServiceT0AfterTheSessionT0() {
        // Separate-process builds never set it, but a stale value must not produce negative times.
        assertFalse(chooseServiceT0(serviceT0Ns = 1_005 * ms, sessionT0Ns = 1_004 * ms))
    }
}
