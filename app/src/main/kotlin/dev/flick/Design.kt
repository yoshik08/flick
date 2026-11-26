package dev.flick

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens: color, type, shape, material, motion. One file; Phase 3 directions are instances. */
internal class Palette(
    val panel: Color,
    val field: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
    /** Top-hit highlight (the row Enter launches). */
    val selected: Color,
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
    val titleWeight: FontWeight,
    val headerTracking: TextUnit,
    // Sizes.
    val gridIcon: Dp,
    val rowIcon: Dp,
    val rowHeight: Dp,
    val fieldHeight: Dp,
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
         * Frost (chosen): calm and premium. The screen behind blurs in with the spring; a translucent
         * panel floats on it; app icons are the hero. Neutral greys, one cool accent.
         */
        val FROST = Design(
            id = "frost",
            light = Palette(
                panel = Color(0xC7F8F9FB), field = Color(0xE6FFFFFF), text = Color(0xFF111216), secondary = Color(0xFF5E6270),
                accent = Color(0xFF2F6BFF), selected = Color(0x1F2F6BFF), scrim = Color(0xFFE9ECF2), scrimAlpha = 0.28f,
            ),
            dark = Palette(
                panel = Color(0xB31C1D22), field = Color(0xCC2A2C33), text = Color(0xFFF4F5F8), secondary = Color(0xFFA2A6B3),
                accent = Color(0xFF7FA3FF), selected = Color(0x297FA3FF), scrim = Color(0xFF000000), scrimAlpha = 0.34f,
            ),
            panelRadius = 32.dp, fieldRadius = 24.dp, rowRadius = 16.dp, iconRadiusFraction = 0.24f,
            margin = 12.dp, panelPadding = 16.dp, gap = 8.dp,
            fieldSize = 18.sp, titleSize = 16.sp, subtitleSize = 13.sp, labelSize = 12.sp, headerSize = 12.sp,
            titleWeight = FontWeight.Medium, headerTracking = 0.6.sp,
            gridIcon = 56.dp, rowIcon = 40.dp, rowHeight = 56.dp, fieldHeight = 52.dp,
            blurDp = 24.dp,
            enterDurationS = 0.4f, enterRise = 24.dp, enterScaleFrom = 0.96f, enterAlphaFrom = 0.55f,
        )

        /** Ink: fast and graphic. Solid near-black / paper-white, tighter radii, bold type, snappier motion. */
        val INK = Design(
            id = "ink",
            light = Palette(
                panel = Color(0xFFFAFAF7), field = Color(0xFFEDEDE8), text = Color(0xFF0A0A0A), secondary = Color(0xFF55554F),
                accent = Color(0xFF0A0A0A), selected = Color(0xFFE2F86B), scrim = Color(0xFF000000), scrimAlpha = 0.22f,
            ),
            dark = Palette(
                panel = Color(0xFF0B0B0D), field = Color(0xFF1B1B1F), text = Color(0xFFF2F2F2), secondary = Color(0xFF8C8C94),
                accent = Color(0xFFE2F86B), selected = Color(0x33E2F86B), scrim = Color(0xFF000000), scrimAlpha = 0.55f,
            ),
            panelRadius = 20.dp, fieldRadius = 14.dp, rowRadius = 10.dp, iconRadiusFraction = 0.22f,
            margin = 8.dp, panelPadding = 12.dp, gap = 6.dp,
            fieldSize = 19.sp, titleSize = 16.sp, subtitleSize = 12.sp, labelSize = 11.sp, headerSize = 11.sp,
            titleWeight = FontWeight.SemiBold, headerTracking = 1.2.sp,
            gridIcon = 52.dp, rowIcon = 36.dp, rowHeight = 52.dp, fieldHeight = 52.dp,
            blurDp = 0.dp,
            enterDurationS = 0.3f, enterRise = 16.dp, enterScaleFrom = 0.98f, enterAlphaFrom = 0.6f,
        )

        /** Tint: soft and friendly. Solid panel tinted from the wallpaper accent, pill field, airy spacing. */
        fun tint(context: Context): Design {
            val r = context.resources
            fun sys(id: Int) = Color(r.getColor(id, null))
            return Design(
                id = "tint",
                light = Palette(
                    panel = sys(android.R.color.system_accent1_50), field = sys(android.R.color.system_accent1_100),
                    text = sys(android.R.color.system_neutral1_900), secondary = sys(android.R.color.system_neutral2_600),
                    accent = sys(android.R.color.system_accent1_600), selected = sys(android.R.color.system_accent1_200),
                    scrim = sys(android.R.color.system_neutral1_900), scrimAlpha = 0.25f,
                ),
                dark = Palette(
                    panel = sys(android.R.color.system_accent1_900), field = sys(android.R.color.system_accent1_800),
                    text = sys(android.R.color.system_neutral1_50), secondary = sys(android.R.color.system_neutral2_200),
                    accent = sys(android.R.color.system_accent1_200), selected = sys(android.R.color.system_accent1_700),
                    scrim = Color.Black, scrimAlpha = 0.45f,
                ),
                panelRadius = 28.dp, fieldRadius = 100.dp, rowRadius = 20.dp, iconRadiusFraction = 0.5f,
                margin = 16.dp, panelPadding = 20.dp, gap = 12.dp,
                fieldSize = 18.sp, titleSize = 17.sp, subtitleSize = 13.sp, labelSize = 12.sp, headerSize = 13.sp,
                titleWeight = FontWeight.Normal, headerTracking = 0.sp,
                gridIcon = 58.dp, rowIcon = 44.dp, rowHeight = 60.dp, fieldHeight = 56.dp,
                blurDp = 0.dp,
                enterDurationS = 0.5f, enterRise = 32.dp, enterScaleFrom = 0.94f, enterAlphaFrom = 0.5f,
            )
        }

        @Volatile var currentId = "frost"

        fun current(context: Context): Design = when (currentId) {
            "ink" -> INK
            "tint" -> tint(context)
            else -> FROST
        }
    }
}
