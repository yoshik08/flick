package dev.flick

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.view.View

/**
 * Phase 1 experiment seam only (Compose vs Views). Deleted once Phase 1 picks a toolkit.
 */
internal interface Panel : ImeListener {
    val view: View
    /** Reset to the empty-query state, bind suggestions, focus the field, arm the entrance. Window is not yet visible. */
    fun show(apps: List<AppEntry>)
    fun bind(apps: List<AppEntry>)
    fun hide()
}

/**
 * Open choreography shared by both toolkits (Apple timing & spacing):
 * - The panel is anchored where it will rest, just above the keyboard's final top, from frame 1.
 *   The keyboard glides in underneath; the panel is never shoved by it.
 * - Entrance: one critically damped spring (Springs.ENTER_DURATION_S) drives rise, scale, fade and
 *   the background dim together. Content is visible on frame 1 (alpha starts at ENTER_ALPHA_FROM).
 * - Layer properties only, so the UI thread stays free to drive the keyboard animation.
 */
internal object Choreo {
    const val ENTER_RISE_DP = 24f
    const val ENTER_SCALE_FROM = 0.96f
    const val ENTER_ALPHA_FROM = 0.55f
    const val SCRIM_ALPHA = 0.32f
    const val MARGIN_DP = 12

    /** "Remove animations" / animator scale 0 → no entrance motion. */
    fun motionEnabled() = ValueAnimator.areAnimatorsEnabled()

    /** Where the panel's bottom edge rests above the screen bottom, in px. */
    fun anchorPx(imeExpected: Boolean, imeTargetPx: Int, imeNowPx: Int, navPx: Int): Int {
        val ime = if (imeExpected) maxOf(imeTargetPx, imeNowPx) else imeNowPx
        return maxOf(ime, navPx)
    }
}

/** Placeholder palette (ARGB). Phase 3 replaces it with design tokens. */
internal class PanelColors(val panel: Int, val field: Int, val text: Int, val hint: Int, val accent: Int) {
    companion object {
        private val light = PanelColors(0xF2F7F7FA.toInt(), 0xFFE9EAF0.toInt(), 0xFF15161A.toInt(), 0xFF6B6E78.toInt(), 0xFF3D5AFE.toInt())
        private val dark = PanelColors(0xF21C1D22.toInt(), 0xFF2A2B32.toInt(), 0xFFF2F3F7.toInt(), 0xFF9A9DA8.toInt(), 0xFF8C9EFF.toInt())

        fun of(context: Context): PanelColors {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) dark else light
        }
    }
}
