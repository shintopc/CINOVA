/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.Yume

/**
 * Unified Home UI 2.0 design tokens built directly on top of CINOVA's [Yume] tokens and
 * [LocalMtPalette] so light, dark, AMOLED, time-of-day, and Material You themes stay consistent.
 */
@Immutable
object HomeDesignTokens {
    // ---- Aspect Ratios ----------------------------------------------------------------------
    const val PosterAspectRatio = 2f / 3f
    const val BackdropAspectRatio = 16f / 9f
    const val ContinueAspectRatio = 16f / 9f
    const val SquareAspectRatio = 1f

    // ---- Shapes (aligned with Yume) ---------------------------------------------------------
    val HeroShape: RoundedCornerShape = Yume.shapeLg
    val CardShape: RoundedCornerShape = Yume.shapeMd
    val PosterShape: RoundedCornerShape = RoundedCornerShape(14.dp)
    val TileShape: RoundedCornerShape = RoundedCornerShape(20.dp)
    val PillShape: RoundedCornerShape = RoundedCornerShape(50)

    // ---- TV Focus Indicators ----------------------------------------------------------------
    val TvFocusBorderWidth = 2.5.dp
    const val TvFocusScale = 1.05f
    const val TvRestScale = 1f

    // ---- Scrims -----------------------------------------------------------------------------
    fun heroHorizontalScrim(baseColor: Color): Brush = Brush.horizontalGradient(
        0.0f to baseColor.copy(alpha = 0.94f),
        0.48f to baseColor.copy(alpha = 0.74f),
        1.0f to baseColor.copy(alpha = 0.18f),
    )

    fun heroVerticalScrim(baseColor: Color): Brush = Brush.verticalGradient(
        0.0f to baseColor.copy(alpha = 0.12f),
        0.55f to baseColor.copy(alpha = 0.45f),
        1.0f to baseColor.copy(alpha = 0.94f),
    )

    @Composable
    fun rememberHeroAccentGlow(): Brush {
        val p = LocalMtPalette.current
        return remember(p.accent) {
            Brush.verticalGradient(
                0.55f to Color.Transparent,
                1.0f to p.accent.copy(alpha = 0.24f),
            )
        }
    }
}
