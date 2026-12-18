/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.components

import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shintopc.cinova.ui.navigation.BottomNavItem
import com.shintopc.cinova.ui.navigation.NavBarStyle
import com.shintopc.cinova.ui.navigation.NavBarStyleConfig
import com.shintopc.cinova.ui.navigation.NavBarStylePrefs
import com.shintopc.cinova.ui.navigation.bottomNavItems
import com.shintopc.cinova.ui.screens.extras.tourTarget
import com.shintopc.cinova.ui.theme.BrandAmber
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlin.math.roundToInt

// ---- Floating bottom dock metrics -----------------------------------------------------------
val DockHorizontalPadding = 14.dp
val DockBottomPadding = 12.dp
val DockMaxWidth = 480.dp
val DockNavHeight = 68.dp
val DockMiniHeight = 68.dp
val DockGap = 2.dp
val DockPillGap = 10.dp
val DockStandaloneCorner = 24.dp
val DockOuterCorner = 22.dp
val DockJunctionCorner = 6.dp

private val GoldLuminous = Color(0xFFFFE8A3)
private val InactiveSilver = Color(0xFFB8BCC6)

/**
 * CINOVA floating bottom navigation dock.
 *
 * Supports both the classic glass bar (when custom navigation is disabled) and the customizable
 * animated glassmorphism bar (Glass Glow by default) with a GPU-friendly
 * rotating golden edge glow, ripple, icon bounce, and pulse glow.
 */
@Composable
fun MTBottomBar(
    currentRoute: String,
    onNavigateToRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
    joinedWithMiniPlayer: Boolean = false,
    items: List<BottomNavItem> = bottomNavItems,
    styleConfig: NavBarStyleConfig? = null,
    isPreview: Boolean = false,
) {
    val context = LocalContext.current
    remember(context) { NavBarStylePrefs.init(context); 0 }
    val persistedConfig by NavBarStylePrefs.config.collectAsState()
    val cfg = styleConfig ?: persistedConfig

    if (!cfg.customEnabled) {
        ClassicMTBottomBar(
            currentRoute = currentRoute,
            onNavigateToRoute = onNavigateToRoute,
            modifier = modifier,
            joinedWithMiniPlayer = joinedWithMiniPlayer,
            items = items,
            isPreview = isPreview,
        )
        return
    }

    val reduced = reducedMotion()
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val animateLoop = isResumed && !reduced
    val infinite = rememberInfiniteTransition(label = "navBarLoop")
    val borderAngle by if (animateLoop && cfg.rotatingEdgeGlow) {
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = cfg.animationSpeed.rotationDurationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "goldBorderAngle",
        )
    } else {
        remember { mutableStateOf(45f) }
    }

    val pulseAlpha by if (animateLoop && cfg.activePulseGlow) {
        infinite.animateFloat(
            initialValue = 0.62f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "activeGlowPulse",
        )
    } else {
        remember { mutableStateOf(0.85f) }
    }

    val cornerDp = cfg.cornerRadiusDp.dp
    val shape = if (joinedWithMiniPlayer) {
        RoundedCornerShape(
            topStart = DockJunctionCorner,
            topEnd = DockJunctionCorner,
            bottomStart = DockOuterCorner,
            bottomEnd = DockOuterCorner,
        )
    } else {
        RoundedCornerShape(cornerDp)
    }

    val glassBase = Color(0xFF0E0E13).copy(alpha = cfg.bgTransparency)
    val innerSheen = remember {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = 0.16f),
            0.38f to Color.White.copy(alpha = 0.04f),
            1.0f to Color.Transparent,
        )
    }
    val blurEffect = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RenderEffect.createBlurEffect(26f, 26f, Shader.TileMode.CLAMP).asComposeRenderEffect()
        } else null
    }

    val accentPrimary = cfg.accentColor.primary
    val accentSecondary = cfg.accentColor.secondary
    val accentLuminous = lerp(accentPrimary, Color.White, 0.28f)
    val glowFactor = (cfg.glowStrength * cfg.glowIntensity.multiplier).coerceIn(0.15f, 1.5f)
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { (if (joinedWithMiniPlayer) DockOuterCorner else cornerDp).toPx() }

    val shaderMatrix = remember { Matrix() }
    val selectedIndex = items.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val animatedSlideIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "slidingPillIndex",
    )

    var rippleTabIndex by remember { mutableIntStateOf(-1) }
    val rippleProgress = remember { Animatable(0f) }
    var rippleTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(rippleTrigger) {
        if (rippleTrigger > 0 && cfg.clickRipple && !reduced) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
        }
    }

    val outerModifier = if (isPreview) {
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp)
    } else {
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = DockHorizontalPadding, end = DockHorizontalPadding, bottom = DockBottomPadding)
            .testTag("mt_bottom_navigation_bar")
    }

    Box(modifier = outerModifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(DockNavHeight),
        ) {
            // Glass surface + rotating golden perimeter border (drawBehind avoids recomposition)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .shadow(
                        elevation = if (joinedWithMiniPlayer) 8.dp else 20.dp,
                        shape = shape,
                        ambientColor = Color.Black.copy(alpha = 0.65f),
                        spotColor = BrandGold.copy(alpha = 0.18f * glowFactor),
                    )
                    .drawBehind {
                        val cr = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                        if (cfg.rotatingEdgeGlow) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val outlineBoost = if (cfg.style == NavBarStyle.OUTLINE_GLOW) 1.3f else 1.0f
                            val accentEdge = if (cfg.style == NavBarStyle.OUTLINE_GLOW) Color(0xFFE040FB) else BrandAmber
                            val sweep = SweepGradient(
                                cx,
                                cy,
                                intArrayOf(
                                    BrandGold.copy(alpha = 0.18f * glowFactor).toArgb(),
                                    accentEdge.copy(alpha = 0.45f * glowFactor).toArgb(),
                                    GoldLuminous.copy(alpha = (0.98f * glowFactor * outlineBoost).coerceAtMost(1f)).toArgb(),
                                    BrandGold.copy(alpha = 0.58f * glowFactor).toArgb(),
                                    BrandGold.copy(alpha = 0.18f * glowFactor).toArgb(),
                                ),
                                floatArrayOf(0f, 0.16f, 0.25f, 0.34f, 1f),
                            )
                            shaderMatrix.reset()
                            shaderMatrix.setRotate(borderAngle, cx, cy)
                            sweep.setLocalMatrix(shaderMatrix)
                            val brush = ShaderBrush(sweep)

                            // Soft golden bloom
                            drawRoundRect(
                                brush = brush,
                                cornerRadius = cr,
                                style = Stroke(width = (3.8f * outlineBoost).dp.toPx()),
                                alpha = (0.28f * glowFactor).coerceAtMost(0.55f),
                            )
                            // Crisp golden edge highlight
                            drawRoundRect(
                                brush = brush,
                                cornerRadius = cr,
                                style = Stroke(width = (1.35f * outlineBoost).dp.toPx()),
                            )
                        } else {
                            val staticAlpha = if (cfg.style == NavBarStyle.OUTLINE_GLOW) 0.72f else 0.36f
                            drawRoundRect(
                                color = BrandGold.copy(alpha = (staticAlpha * glowFactor).coerceAtMost(0.95f)),
                                cornerRadius = cr,
                                style = Stroke(width = 1.25.dp.toPx()),
                            )
                        }
                    }
                    .clip(shape),
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .then(if (blurEffect != null) Modifier.graphicsLayer { renderEffect = blurEffect } else Modifier)
                        .background(glassBase, shape)
                        .background(innerSheen, shape),
                )
            }

            // Sliding pill layer for Option B (Animated Pill)
            if (cfg.style == NavBarStyle.ANIMATED_PILL && items.isNotEmpty()) {
                BoxWithConstraints(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                ) {
                    val slotWidth = maxWidth / items.size
                    val slotWidthPx = with(density) { slotWidth.toPx() }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset((animatedSlideIndex * slotWidthPx).roundToInt(), 0) }
                            .size(width = slotWidth, height = maxHeight)
                            .padding(horizontal = 4.dp)
                            .drawBehind {
                                // Bottom luminous flare matching Option B reference
                                val barY = size.height - 1.5.dp.toPx()
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            accentPrimary.copy(alpha = 0.85f * pulseAlpha),
                                            accentLuminous.copy(alpha = 0.95f * pulseAlpha),
                                            accentPrimary.copy(alpha = 0.85f * pulseAlpha),
                                            Color.Transparent,
                                        ),
                                    ),
                                    start = Offset(4.dp.toPx(), barY),
                                    end = Offset(size.width - 4.dp.toPx(), barY),
                                    strokeWidth = 2.5.dp.toPx(),
                                )
                            }
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color(0xFF1A1417).copy(alpha = 0.72f),
                                    0.55f to accentSecondary.copy(alpha = 0.24f),
                                    1.0f to accentPrimary.copy(alpha = 0.52f),
                                ),
                            )
                            .border(
                                1.dp,
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.24f), accentPrimary.copy(alpha = 0.45f)),
                                ),
                                RoundedCornerShape(18.dp),
                            ),
                    )
                }
            }

            // Navigation items row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    val isSelected = currentRoute == item.route
                    val tabSource = remember { MutableInteractionSource() }
                    val tabFocused by tabSource.collectIsFocusedAsState()

                    val activeProgress by animateFloatAsState(
                        targetValue = if (isSelected) 1f else 0f,
                        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.78f, stiffness = 460f),
                        label = "tabActiveProgress",
                    )

                    val bounceScale = remember { Animatable(1f) }
                    LaunchedEffect(isSelected) {
                        if (isSelected && cfg.iconBounce && !reduced) {
                            bounceScale.snapTo(1f)
                            bounceScale.animateTo(1.18f, tween(130, easing = FastOutSlowInEasing))
                            bounceScale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 440f))
                        } else if (!isSelected) {
                            bounceScale.snapTo(1f)
                        }
                    }

                    val iconTint by animateColorAsState(
                        targetValue = if (isSelected) accentLuminous else InactiveSilver,
                        animationSpec = tween(if (reduced) 0 else 180),
                        label = "navIconTint",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) accentLuminous else InactiveSilver,
                        animationSpec = tween(if (reduced) 0 else 180),
                        label = "navLabelColor",
                    )

                    val itemShape = RoundedCornerShape(18.dp)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(vertical = 5.dp, horizontal = 3.dp)
                            .drawBehind {
                                // Expanding circular click ripple wave
                                if (cfg.clickRipple && rippleTabIndex == index && rippleProgress.value in 0.01f..0.99f) {
                                    val p = rippleProgress.value
                                    drawCircle(
                                        color = accentPrimary.copy(alpha = (1f - p) * 0.35f),
                                        radius = (size.maxDimension * 0.72f) * p,
                                        center = Offset(size.width / 2f, size.height / 2f),
                                    )
                                }
                                // Active outer glow pulse + signature luminous bottom light flare
                                if (isSelected && activeProgress > 0.02f) {
                                    val glowAlpha = 0.30f * activeProgress * pulseAlpha * glowFactor
                                    if (cfg.style == NavBarStyle.OUTLINE_GLOW || cfg.style == NavBarStyle.GLASS_GLOW) {
                                        drawRoundRect(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    accentPrimary.copy(alpha = glowAlpha.coerceAtMost(0.55f)),
                                                    Color.Transparent,
                                                ),
                                                center = Offset(size.width / 2f, size.height * 0.72f),
                                                radius = size.maxDimension * 0.85f,
                                            ),
                                            topLeft = Offset(-6.dp.toPx(), -2.dp.toPx()),
                                            size = Size(size.width + 12.dp.toPx(), size.height + 10.dp.toPx()),
                                            cornerRadius = CornerRadius(22.dp.toPx(), 22.dp.toPx()),
                                        )
                                    }
                                    if (cfg.style == NavBarStyle.GLASS_GLOW) {
                                        val flareY = size.height - 1.5.dp.toPx()
                                        drawLine(
                                            brush = Brush.horizontalGradient(
                                                listOf(
                                                    Color.Transparent,
                                                    accentPrimary.copy(alpha = 0.90f * activeProgress * pulseAlpha),
                                                    Color.White.copy(alpha = 0.85f * activeProgress * pulseAlpha),
                                                    accentPrimary.copy(alpha = 0.90f * activeProgress * pulseAlpha),
                                                    Color.Transparent,
                                                ),
                                            ),
                                            start = Offset(2.dp.toPx(), flareY),
                                            end = Offset(size.width - 2.dp.toPx(), flareY),
                                            strokeWidth = 2.0f.dp.toPx(),
                                        )
                                    }
                                }
                            }
                            .then(
                                if (isSelected && cfg.style == NavBarStyle.OUTLINE_GLOW) {
                                    Modifier
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color(0xFF1D1310).copy(alpha = 0.72f * activeProgress),
                                                    accentSecondary.copy(alpha = 0.28f * activeProgress),
                                                ),
                                            ),
                                            itemShape,
                                        )
                                        .border(
                                            width = 1.5.dp,
                                            brush = Brush.verticalGradient(
                                                listOf(
                                                    BrandGold.copy(alpha = 0.90f * pulseAlpha),
                                                    accentPrimary.copy(alpha = 0.95f * pulseAlpha),
                                                ),
                                            ),
                                            shape = itemShape,
                                        )
                                } else if (isSelected && cfg.style == NavBarStyle.GLASS_GLOW) {
                                    Modifier
                                        .background(
                                            Brush.verticalGradient(
                                                0.0f to Color(0xFF1A1416).copy(alpha = 0.65f * activeProgress),
                                                0.65f to accentSecondary.copy(alpha = 0.22f * activeProgress),
                                                1.0f to accentPrimary.copy(alpha = 0.42f * activeProgress),
                                            ),
                                            itemShape,
                                        )
                                        .border(1.dp, accentPrimary.copy(alpha = 0.38f * activeProgress), itemShape)
                                } else {
                                    Modifier
                                },
                            )
                            .clip(itemShape)
                            .clickable(
                                interactionSource = tabSource,
                                indication = if (cfg.clickRipple) androidx.compose.material3.ripple(bounded = true, color = accentPrimary) else null,
                                role = Role.Tab,
                                onClickLabel = item.label,
                            ) {
                                rippleTabIndex = index
                                rippleTrigger++
                                if (isPreview || !isSelected) onNavigateToRoute(item.route)
                            }
                            .then(if (tabFocused) Modifier.border(2.dp, BrandGold, itemShape) else Modifier)
                            .semantics { selected = isSelected; contentDescription = item.label }
                            .testTag(if (isPreview) "preview_${item.testTag}" else item.testTag)
                            .let { if (isPreview) it else it.tourTarget(item.testTag) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer {
                                        scaleX = bounceScale.value
                                        scaleY = bounceScale.value
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Crossfade(
                                    targetState = isSelected,
                                    animationSpec = tween(if (reduced) 0 else 160),
                                    label = "navGlyph",
                                ) { sel ->
                                    Icon(
                                        imageVector = if (sel) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier
                                            .size(23.dp)
                                            .testTag(if (sel) "nav_icon_filled" else "nav_icon_outline"),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.label,
                                color = labelColor,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = if (items.size >= 6) 10.sp else 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .testTag("nav_label_${item.testTag}")
                                    .clearAndSetSemantics { },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Original classic CINOVA bottom navigation bar, used when "Enable Custom Navigation" is OFF.
 */
@Composable
private fun ClassicMTBottomBar(
    currentRoute: String,
    onNavigateToRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
    joinedWithMiniPlayer: Boolean = false,
    items: List<BottomNavItem> = bottomNavItems,
    isPreview: Boolean = false,
) {
    val palette = LocalMtPalette.current
    val reduced = reducedMotion()
    val amoled = palette.isDark && palette.background == Color.Black
    val glassBase = when {
        amoled -> Color(0xFF101015).copy(alpha = 0.56f)
        palette.isDark -> Color(0xFF181820).copy(alpha = 0.54f)
        else -> palette.surface.copy(alpha = 0.68f)
    }
    val inactive = if (palette.isDark) Color.White.copy(alpha = 0.68f) else palette.textSecondary
    val borderBrush = remember(palette.isDark) {
        Brush.verticalGradient(
            0.0f to if (palette.isDark) Color.White.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.14f),
            1.0f to if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
        )
    }
    val innerHighlight = remember(palette.isDark) {
        Brush.verticalGradient(
            0.0f to Color.White.copy(alpha = if (palette.isDark) 0.24f else 0.55f),
            0.35f to Color.White.copy(alpha = if (palette.isDark) 0.06f else 0.14f),
            1.0f to Color.Transparent,
        )
    }
    val shape = if (joinedWithMiniPlayer) {
        RoundedCornerShape(topStart = DockJunctionCorner, topEnd = DockJunctionCorner, bottomStart = DockOuterCorner, bottomEnd = DockOuterCorner)
    } else RoundedCornerShape(30.dp)
    val activeTint = if (palette.isDark) Color(0xFFFF3B47) else Color(0xFFE50914)
    val pillColor = activeTint.copy(alpha = if (palette.isDark) 0.20f else 0.14f)
    val blurEffect = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            RenderEffect.createBlurEffect(24f, 24f, Shader.TileMode.CLAMP).asComposeRenderEffect()
        } else null
    }
    val outerMod = if (isPreview) {
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp)
    } else {
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = DockHorizontalPadding, end = DockHorizontalPadding, bottom = DockBottomPadding)
            .testTag("mt_bottom_navigation_bar")
    }
    Box(modifier = outerMod) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(DockNavHeight)
                .shadow(if (joinedWithMiniPlayer) 6.dp else 18.dp, shape, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.65f))
                .clip(shape)
                .border(1.dp, borderBrush, shape),
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(if (blurEffect != null) Modifier.graphicsLayer { renderEffect = blurEffect } else Modifier)
                    .background(glassBase, shape)
                    .background(innerHighlight, shape),
            )
            Row(
                modifier = Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEach { item ->
                    val isSelected = currentRoute == item.route
                    val tint by animateColorAsState(if (isSelected) activeTint else inactive, label = "navTint")
                    val pill by animateFloatAsState(
                        if (isSelected) 1f else 0f,
                        if (reduced) snap() else spring(dampingRatio = 0.85f, stiffness = 520f),
                        label = "navPill",
                    )
                    val tabSource = remember { MutableInteractionSource() }
                    val tabFocused by tabSource.collectIsFocusedAsState()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = tabSource,
                                indication = androidx.compose.material3.ripple(bounded = true, color = activeTint),
                                role = Role.Tab,
                                onClickLabel = item.label,
                            ) { if (isPreview || !isSelected) onNavigateToRoute(item.route) }
                            .padding(vertical = 6.dp)
                            .then(if (tabFocused) Modifier.border(2.dp, activeTint, RoundedCornerShape(16.dp)) else Modifier)
                            .semantics { selected = isSelected; contentDescription = item.label }
                            .testTag(if (isPreview) "preview_${item.testTag}" else item.testTag)
                            .let { if (isPreview) it else it.tourTarget(item.testTag) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(Modifier.padding(horizontal = 3.dp).widthIn(max = 56.dp).fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.matchParentSize()
                                    .graphicsLayer { alpha = pill; scaleX = 0.6f + 0.4f * pill; scaleY = 0.85f + 0.15f * pill }
                                    .clip(CircleShape)
                                    .background(pillColor)
                                    .testTag(if (isSelected) "nav_active_pill" else "nav_pill_off"),
                            )
                            Crossfade(isSelected, animationSpec = tween(if (reduced) 0 else 160), label = "navGlyph") { sel ->
                                Icon(
                                    imageVector = if (sel) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(24.dp).testTag(if (sel) "nav_icon_filled" else "nav_icon_outline"),
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            item.label,
                            color = tint,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp).testTag("nav_label_${item.testTag}").clearAndSetSemantics { },
                        )
                    }
                }
            }
        }
    }
}
