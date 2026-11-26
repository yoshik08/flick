package dev.flick

import kotlin.math.PI
import kotlin.math.exp

/**
 * Apple-style springs (WWDC23 "Animate with springs"): described by a perceptual duration and a
 * bounce. Flick uses bounce 0 ("when you're not sure, use bounce 0"), i.e. critically damped:
 * the motion starts at once and decelerates without overshoot.
 *
 *   stiffness = (2π / duration)², damping ratio = 1 − bounce = 1   (mass = 1)
 *
 * Closed form for a critically damped spring from rest at 0 to rest at 1:
 *   x(t) = 1 − (1 + ωt)·e^(−ωt),  ω = 2π / duration
 * At t = duration it's ~98.6% of the way there; it's settled (99.9%) at ~1.47 × duration.
 * Positions are always computed from frame (vsync) timestamps so per-frame spacing is even.
 */
internal object Springs {
    /** Panel entrance: rise + scale + fade. WWDC23's snappy example duration, bounce 0. */
    const val ENTER_DURATION_S = 0.4f

    const val FRAME_NS = 8_333_333L // 120 Hz panel on the target phone

    fun criticallyDamped(elapsedS: Float, durationS: Float): Float {
        if (elapsedS <= 0f) return 0f
        val wt = (2.0 * PI / durationS * elapsedS).toFloat()
        return 1f - (1f + wt) * exp(-wt)
    }

    fun settled(progress: Float) = progress >= 0.999f
}
