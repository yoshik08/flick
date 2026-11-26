package dev.flick

import org.junit.Assert.assertEquals
import org.junit.Test

class FrecencyTest {
    private val day = 24 * 3600 * 1000L

    @Test fun halvesEveryHalfLife() {
        assertEquals(2.0, Frecency.decayed(4.0, 0, 7 * day), 1e-9)
        assertEquals(1.0, Frecency.decayed(4.0, 0, 14 * day), 1e-9)
    }

    @Test fun noDecayInThePastOrNow() {
        assertEquals(3.0, Frecency.decayed(3.0, 10, 10), 0.0)
        assertEquals(3.0, Frecency.decayed(3.0, 10, 5), 0.0)
    }

    @Test fun recentUseBeatsOldHeavyUse() {
        // 10 launches a month ago vs 2 launches today.
        val old = Frecency.decayed(10.0, 0, 30 * day)
        val recent = Frecency.decayed(2.0, 30 * day, 30 * day)
        assert(recent > old) { "recent=$recent old=$old" }
    }
}
