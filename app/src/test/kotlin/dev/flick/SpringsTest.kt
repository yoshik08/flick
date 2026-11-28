package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringsTest {
    private val d = Springs.ENTER_DURATION_S

    @Test fun startsAtRest() {
        assertEquals(0f, Springs.criticallyDamped(0f, d), 0f)
        assertEquals(0f, Springs.criticallyDamped(-1f, d), 0f)
    }

    @Test fun neverOvershoots_andIsMonotonic() {
        var prev = 0f
        for (i in 1..240) { // 2 s at 120 Hz
            val p = Springs.criticallyDamped(i / 120f, d)
            assertTrue("overshoot at frame $i: $p", p <= 1f)
            assertTrue("went backwards at frame $i", p >= prev)
            prev = p
        }
    }

    @Test fun perceptualDurationMeansAlmostThere() {
        assertTrue(Springs.criticallyDamped(d, d) > 0.98f)
    }

    @Test fun settlesWithinOneAndAHalfDurations() {
        assertTrue(Springs.settled(Springs.criticallyDamped(d * 1.5f, d)))
        assertTrue(!Springs.settled(Springs.criticallyDamped(d, d)))
    }

    @Test fun springBackCarriesReleaseVelocityAndSettlesAtZero() {
        val x0 = 100f
        // Released while still moving down (positive velocity): it keeps going a little first...
        assertTrue(Springs.criticallyDampedFrom(x0, 2000f, 1 / 120f, d) > x0)
        // ...then returns and settles without crossing below zero.
        for (i in 1..240) assertTrue(Springs.criticallyDampedFrom(x0, 2000f, i / 120f, d) >= -0.01f)
        assertEquals(0f, Springs.criticallyDampedFrom(x0, 2000f, 2f, d), 0.5f)
    }

    @Test fun snappy_mostOfTheWayIn100ms_settledBy400ms() {
        assertTrue(Springs.criticallyDamped(0.1f, d) > 0.7f)
        assertTrue(Springs.settled(Springs.criticallyDamped(0.4f, d)))
    }

    @Test fun designUsesTheSpringDuration() {
        assertEquals(d, Design.FROST.enterDurationS, 0f)
    }

    @Test fun evenSpacing_noFrameMovesMoreThanAFewPixelsOverTheRise() {
        // The rise at 480 dpi (3 px/dp). Apple-like motion: no lurches. Peak step must stay small.
        val px = Design.FROST.enterRise.value * 3f
        var maxStep = 0f
        var prev = 0f
        for (i in 1..120) {
            val p = Springs.criticallyDamped(i / 120f, d)
            maxStep = maxOf(maxStep, (p - prev) * px)
            prev = p
        }
        assertTrue("max step $maxStep px", maxStep < 4f)
    }
}
