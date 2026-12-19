package com.shintopc.cinova.desktop.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CinovaColors {
    val Background = Color(0xFF0C0D10)
    val Surface = Color(0xFF13151B)
    val SurfaceElevated = Color(0xFF1A1D25)
    val SurfaceHover = Color(0xFF222631)
    val Border = Color(0xFF262A35)
    val OrangePrimary = Color(0xFFFF7A00)
    val OrangeSecondary = Color(0xFFFF9100)
    val TextPrimary = Color(0xFFF3F4F8)
    val TextSecondary = Color(0xFFA7ACB9)
    val TextTertiary = Color(0xFF6E7484)

    // Lightweight translucent glass tokens (no expensive real-time blur required)
    val GlassSurface = Color(0xCC13151B)
    val GlassSurfaceElevated = Color(0xD91A1D25)
    val GlassBorder = Color(0xFF2E3342)
    val GlassHighlight = Color(0x14FFFFFF)
    val OrangeGlow = Color(0x28FF7A00)
}

object CinovaMotion {
    const val HoverDurationMs = 150
    const val NavDurationMs = 220
    const val PageDurationMs = 240
    const val DialogDurationMs = 200
    const val HeroDurationMs = 320
    val StandardEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
}

val CinovaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(18.dp),
)

private val CinovaDarkScheme = darkColorScheme(
    primary = CinovaColors.OrangePrimary,
    onPrimary = Color(0xFF100A04),
    secondary = CinovaColors.OrangeSecondary,
    onSecondary = Color(0xFF100A04),
    background = CinovaColors.Background,
    onBackground = CinovaColors.TextPrimary,
    surface = CinovaColors.Surface,
    onSurface = CinovaColors.TextPrimary,
    surfaceVariant = CinovaColors.SurfaceElevated,
    onSurfaceVariant = CinovaColors.TextSecondary,
    outline = CinovaColors.Border,
)

private val CinovaTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
    ),
)

@Composable
fun CinovaDesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CinovaDarkScheme,
        typography = CinovaTypography,
        shapes = CinovaShapes,
        content = content,
    )
}
