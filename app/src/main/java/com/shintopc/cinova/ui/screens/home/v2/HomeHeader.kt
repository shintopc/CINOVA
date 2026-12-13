/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.R
import com.shintopc.cinova.ui.components.greetingForNow
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.components.rememberIsStarted
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Compact CINOVA Home UI 2.0 header with branding, search access, profile access,
 * and quick Home customization trigger.
 */
@Composable
fun HomeHeader(
    onOpenSearch: () -> Unit,
    onOpenProfiles: () -> Unit,
    modifier: Modifier = Modifier,
    profileName: String? = null,
    showSearch: Boolean = true,
    showProfile: Boolean = true,
) {
    val p = LocalMtPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
            .testTag("home_v2_header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_app_logo),
                contentDescription = "CINOVA",
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "CINOVA",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp,
                color = p.textPrimary,
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showSearch) {
                HeaderIconPill(
                    onClick = onOpenSearch,
                    contentDescription = "Search",
                    testTag = "home_v2_search",
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = p.textPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (showProfile) {
                Row(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(HomeDesignTokens.PillShape)
                        .background(p.surfaceContainerHigh)
                        .border(1.dp, p.outlineVariant, HomeDesignTokens.PillShape)
                        .clickable(role = Role.Button, onClickLabel = "Profiles", onClick = onOpenProfiles)
                        .padding(horizontal = 10.dp)
                        .testTag("home_v2_profile"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = "Profile",
                        tint = p.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    if (!profileName.isNullOrBlank()) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = profileName,
                            color = p.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderIconPill(
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit,
) {
    val p = LocalMtPalette.current
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(p.surfaceContainerHigh)
            .border(1.dp, p.outlineVariant, CircleShape)
            .testTag(testTag),
    ) {
        content()
    }
}

/**
 * Compact overlay header integrated at the top of the cinematic Hero.
 * Keeps CINOVA branding, greeting, Search, Profile, and Settings compact and readable over artwork.
 */
@Composable
fun HeroOverlayHeader(
    onOpenSearch: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") profileName: String? = null,
    greeting: String = greetingForNow(),
) {
    val p = LocalMtPalette.current
    val topScrim = androidx.compose.runtime.remember {
        Brush.verticalGradient(
            0.0f to Color.Black.copy(alpha = 0.78f),
            0.65f to Color.Black.copy(alpha = 0.36f),
            1.0f to Color.Transparent,
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(topScrim)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("hero_overlay_header"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_app_logo),
                contentDescription = "CINOVA",
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Spacer(Modifier.width(9.dp))
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "CINOVA",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.6.sp,
                        maxLines = 1,
                    )
                    Text(
                        text = "·",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 11.sp,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Developed by ",
                            color = Color(0xFFFF9E40),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        GoldenDustShintoText(text = "SHINTO PC")
                    }
                }
                Text(
                    text = greeting,
                    color = Color.White.copy(alpha = 0.88f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OverlayIconButton(
                onClick = onOpenSearch,
                contentDescription = "Search",
                testTag = "topbar_search_action",
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }

            OverlayIconButton(
                onClick = onOpenSettings,
                contentDescription = "Open Settings",
                testTag = "topbar_settings_action",
            ) {
                Icon(Icons.Outlined.Settings, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }

            OverlayIconButton(
                onClick = onOpenProfiles,
                contentDescription = "Profile",
                testTag = "topbar_profile_action",
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = null,
                    tint = p.accentBright,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun GoldenDustShintoText(
    text: String,
    modifier: Modifier = Modifier,
) {
    val reduced = reducedMotion()
    val started = rememberIsStarted()
    val phaseState: State<Float> = if (reduced || !started) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    } else {
        val transition = rememberInfiniteTransition(label = "shinto_golden_dust")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10_500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "shinto_dust_phase",
        )
    }

    val letterIndices = remember(text) {
        var idx = 0
        text.map { ch -> if (ch == ' ') -1 else idx++ }
    }
    val activeCount = remember(letterIndices) {
        letterIndices.count { it >= 0 }.coerceAtLeast(1)
    }
    val particleColors = remember {
        listOf(
            Color(0xFFFFE082),
            Color(0xFFFFD54F),
            Color(0xFFFFC857),
            Color(0xFFFFB74D),
        )
    }
    val goldColor = Color(0xFFFFC857)

    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = text }
            .padding(bottom = 2.dp)
            .drawBehind {
                val y = size.height - 0.5.dp.toPx()
                drawLine(
                    color = goldColor.copy(alpha = 0.88f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.1.dp.toPx(),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        text.forEachIndexed { pos, ch ->
            if (ch == ' ') {
                Spacer(Modifier.width(3.dp))
                return@forEachIndexed
            }
            val letterOrder = letterIndices[pos]
            val windowWidth = 0.24f
            val waveStart = 0.06f
            val waveSpan = 0.82f - windowWidth
            val letterStart = if (activeCount <= 1) {
                waveStart
            } else {
                waveStart + letterOrder * (waveSpan / (activeCount - 1))
            }

            Box(
                modifier = Modifier
                    .drawWithContent {
                        drawContent()
                        val phase = phaseState.value
                        val localT = ((phase - letterStart) / windowWidth).coerceIn(0f, 1f)
                        if (localT > 0f && localT < 1f) {
                            val outward = sin(PI * localT).toFloat()
                            val shimmer = outward.coerceIn(0f, 1f)
                            val cx = size.width * 0.5f
                            val cy = size.height * 0.5f
                            for (i in 0 until 5) {
                                val seed = (letterOrder * 31 + i * 17)
                                val angleRad = ((seed * 137.5f) % 360f) * (PI.toFloat() / 180f)
                                val maxDist = (3.0f + (seed % 5) * 1.15f).dp.toPx()
                                val radius = (0.65f + (i % 3) * 0.22f).dp.toPx()
                                val dx = cos(angleRad) * maxDist * outward
                                val dy = sin(angleRad) * maxDist * outward - (1.4.dp.toPx() * outward)
                                drawCircle(
                                    color = particleColors[(letterOrder + i) % particleColors.size]
                                        .copy(alpha = 0.78f * shimmer),
                                    radius = radius * (0.6f + 0.4f * shimmer),
                                    center = Offset(cx + dx, cy + dy),
                                )
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = ch.toString(),
                    color = goldColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clearAndSetSemantics { }
                        .graphicsLayer {
                            val phase = phaseState.value
                            val localT = ((phase - letterStart) / windowWidth).coerceIn(0f, 1f)
                            val dissolve = if (localT > 0f && localT < 1f) {
                                0.5f * (1f - cos(2f * PI.toFloat() * localT))
                            } else {
                                0f
                            }
                            alpha = 1f - 0.88f * dissolve
                            val s = 1f - 0.14f * dissolve
                            scaleX = s
                            scaleY = s
                            translationY = -1.6.dp.toPx() * dissolve
                        },
                )
            }
        }
    }
}

@Composable
private fun OverlayIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    testTag: String,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.44f))
            .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
    ) {
        content()
    }
}
