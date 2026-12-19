package com.shintopc.cinova.desktop.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.theme.CinovaMotion

/**
 * Translucent glassmorphic panel designed for smooth Windows desktop rendering without expensive
 * real-time blur passes.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    borderColor: Color = CinovaColors.GlassBorder,
    elevated: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val bgTop = if (elevated) CinovaColors.GlassSurfaceElevated else CinovaColors.GlassSurface
    val bgBottom = if (elevated) CinovaColors.Surface.copy(alpha = 0.92f) else CinovaColors.Background.copy(alpha = 0.88f)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
            .border(1.dp, borderColor, shape)
            .padding(contentPadding),
        content = content,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    accentHighlight: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val border by animateColorAsState(
        targetValue = when {
            hovered && accentHighlight -> CinovaColors.OrangePrimary.copy(alpha = 0.75f)
            hovered -> CinovaColors.OrangePrimary.copy(alpha = 0.45f)
            accentHighlight -> CinovaColors.OrangePrimary.copy(alpha = 0.35f)
            else -> CinovaColors.GlassBorder
        },
        animationSpec = tween(CinovaMotion.HoverDurationMs, easing = CinovaMotion.StandardEasing),
        label = "glassCardBorder",
    )
    val bg by animateColorAsState(
        targetValue = if (hovered) CinovaColors.SurfaceHover.copy(alpha = 0.92f) else CinovaColors.GlassSurface,
        animationSpec = tween(CinovaMotion.HoverDurationMs, easing = CinovaMotion.StandardEasing),
        label = "glassCardBg",
    )

    val clickableModifier = if (onClick != null) {
        Modifier
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .then(clickableModifier)
            .padding(contentPadding),
        content = content,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(10.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit,
) {
    var hovered by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = when {
            !enabled -> CinovaColors.SurfaceElevated.copy(alpha = 0.5f)
            primary && hovered -> CinovaColors.OrangeSecondary
            primary -> CinovaColors.OrangePrimary
            hovered -> CinovaColors.SurfaceHover
            else -> CinovaColors.GlassSurfaceElevated
        },
        animationSpec = tween(CinovaMotion.HoverDurationMs),
        label = "glassButtonBg",
    )
    val border by animateColorAsState(
        targetValue = when {
            !enabled -> CinovaColors.Border
            primary -> Color.Transparent
            hovered -> CinovaColors.OrangePrimary.copy(alpha = 0.55f)
            else -> CinovaColors.GlassBorder
        },
        animationSpec = tween(CinovaMotion.HoverDurationMs),
        label = "glassButtonBorder",
    )

    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
fun GlassToolbar(
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 10.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CinovaColors.GlassSurface)
            .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun LoadingShimmer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = 0f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerTranslate",
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            CinovaColors.SurfaceElevated,
            CinovaColors.SurfaceHover,
            CinovaColors.SurfaceElevated,
        ),
        start = Offset(translate - 300f, 0f),
        end = Offset(translate, 240f),
    )
    Box(modifier = modifier.clip(shape).background(brush))
}
