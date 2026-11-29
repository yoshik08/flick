package dev.flick

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens: color, type, shape, material, motion. The one design-token file (Phase 3: Frost). */
internal class Palette(
    val panel: Color,
    val field: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
    /** Top-hit highlight (the row Enter launches). */
    val selected: Color,
    /** Press highlight: drawn the instant a finger lands on a row, no ripple or fade. */
    val pressed: Color,
    val scrim: Color,
    val scrimAlpha: Float,
)

internal class Design(
    val id: String,
    val light: Palette,
    val dark: Palette,
    // Shape (Apple-style generous, concentric radii: inner = outer - padding).
    val panelRadius: Dp,
    val fieldRadius: Dp,
    val rowRadius: Dp,
    val iconRadiusFraction: Float,
    // Spacing on an 8 dp grid with 4 dp half-steps.
    val margin: Dp,
    val panelPadding: Dp,
    val gap: Dp,
    // Type.
    val fieldSize: TextUnit,
    val titleSize: TextUnit,
    val subtitleSize: TextUnit,
    val labelSize: TextUnit,
    val headerSize: TextUnit,
    val answerSize: TextUnit,
    val titleWeight: FontWeight,
    val headerTracking: TextUnit,
    // Sizes.
    val gridIcon: Dp,
    val rowIcon: Dp,
    val rowHeight: Dp,
    val fieldHeight: Dp,
    /** Ask AI card: height and its app icons. */
    val aiBarHeight: Dp,
    val aiIcon: Dp,
    // Material: progressive cross-window background blur, max radius (0 = solid panel).
    val blurDp: Dp,
    // Motion (Springs: critically damped, bounce 0).
    val enterDurationS: Float,
    val enterRise: Dp,
    val enterScaleFrom: Float,
    val enterAlphaFrom: Float,
) {
    fun palette(context: Context): Palette {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return if (night == Configuration.UI_MODE_NIGHT_YES) dark else light
    }

    companion object {
        /**
         * Frost: calm and premium. The screen behind blurs in with the spring; a translucent
         * panel floats on it; app icons are the hero. Neutral greys, one cool accent.
         */
        val FROST = Design(
            id = "frost",
            light = Palette(
                panel = Color(0xC7F8F9FB), field = Color(0xE6FFFFFF), text = Color(0xFF111216), secondary = Color(0xFF5E6270),
                accent = Color(0xFF2F6BFF), selected = Color(0x1F2F6BFF), pressed = Color(0x1A111216),
                scrim = Color(0xFFE9ECF2), scrimAlpha = 0.28f,
            ),
            dark = Palette(
                panel = Color(0xB31C1D22), field = Color(0xCC2A2C33), text = Color(0xFFF4F5F8), secondary = Color(0xFFA2A6B3),
                accent = Color(0xFF7FA3FF), selected = Color(0x297FA3FF), pressed = Color(0x24FFFFFF),
                scrim = Color(0xFF000000), scrimAlpha = 0.34f,
            ),
            panelRadius = 32.dp, fieldRadius = 24.dp, rowRadius = 16.dp, iconRadiusFraction = 0.24f,
            margin = 12.dp, panelPadding = 16.dp, gap = 8.dp,
            fieldSize = 18.sp, titleSize = 16.sp, subtitleSize = 13.sp, labelSize = 12.sp, headerSize = 12.sp, answerSize = 22.sp,
            titleWeight = FontWeight.Medium, headerTracking = 0.6.sp,
            gridIcon = 56.dp, rowIcon = 40.dp, rowHeight = 56.dp, fieldHeight = 52.dp, aiBarHeight = 56.dp, aiIcon = 34.dp,
            blurDp = 40.dp,
            // 1.3.2 "flick": twice as fast, half the travel (8 dp keeps every frame's step under 4 px), and
            // nearly opaque on frame 1, so the panel reads as there at once.
            enterDurationS = Springs.ENTER_DURATION_S, enterRise = 8.dp, enterScaleFrom = 0.985f, enterAlphaFrom = 0.85f,
        )

        /** Phase 3 pick. Ink and Tint are in git history (commit 243fcf3) and perf/phase3 sheets. */
        fun current(@Suppress("UNUSED_PARAMETER") context: Context): Design = FROST
    }
}
