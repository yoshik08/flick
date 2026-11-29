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
    /**
     * Panel entrance: rise + scale + fade, bounce 0. v1.1: 0.4 → 0.24 s; 1.3.2: 0.12 s. 79% there after
     * 58 ms (7 frames), settled (99.9%) at ~0.18 s: half the blur and dim frames, too.
     */
    const val ENTER_DURATION_S = 0.12f

    /** Swipe-down released short of dismissing: back to rest, carrying the finger's velocity. */
    const val DRAG_BACK_DURATION_S = 0.2f

    const val FRAME_NS = 8_333_333L // 120 Hz panel on the target phone

    fun criticallyDamped(elapsedS: Float, durationS: Float): Float {
        if (elapsedS <= 0f) return 0f
        val wt = (2.0 * PI / durationS * elapsedS).toFloat()
        return 1f - (1f + wt) * exp(-wt)
    }

    fun settled(progress: Float) = progress >= 0.999f

    /**
     * Critically damped return to 0 from displacement [x0] with initial velocity [v0] (units/s):
     *   x(t) = (x0 + (v0 + ω·x0)·t)·e^(−ωt)
     * Used when a gesture ends: the spring picks up exactly where the finger left off.
     */
    fun criticallyDampedFrom(x0: Float, v0: Float, elapsedS: Float, durationS: Float): Float {
        val w = (2.0 * PI / durationS).toFloat()
        return (x0 + (v0 + w * x0) * elapsedS) * exp(-w * elapsedS)
    }
}
