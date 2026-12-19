package com.shintopc.cinova.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.components.LoadingShimmer
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.theme.CinovaMotion

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PosterCard(
    item: DesktopMediaItem,
    onClick: () -> Unit,
    wide: Boolean = false,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var hovered by remember { mutableStateOf(false) }
    var imageLoading by remember(item.posterUrl) { mutableStateOf(!item.posterUrl.isNullOrBlank()) }
    var bitmap by remember(item.posterUrl) {
        mutableStateOf<ImageBitmap?>(DesktopNetwork.imageCache.peek(item.posterUrl))
    }

    LaunchedEffect(item.posterUrl) {
        val url = item.posterUrl
        if (url.isNullOrBlank()) {
            imageLoading = false
            return@LaunchedEffect
        }
        if (bitmap == null) {
            imageLoading = true
            bitmap = DesktopNetwork.imageCache.load(url)
            imageLoading = false
        } else {
            imageLoading = false
        }
    }

    val shape = RoundedCornerShape(14.dp)
    val scale by animateFloatAsState(
        targetValue = if (hovered) 1.032f else 1f,
        animationSpec = if (animationsEnabled) {
            tween(CinovaMotion.HoverDurationMs, easing = CinovaMotion.StandardEasing)
        } else {
            snap()
        },
        label = "posterScale",
    )
    val borderColor by animateColorAsState(
        targetValue = if (hovered) CinovaColors.OrangePrimary.copy(alpha = 0.85f) else CinovaColors.GlassBorder,
        animationSpec = if (animationsEnabled) tween(CinovaMotion.HoverDurationMs) else snap(),
        label = "posterBorder",
    )
    val surfaceColor by animateColorAsState(
        targetValue = if (hovered) CinovaColors.GlassSurfaceElevated else CinovaColors.GlassSurface,
        animationSpec = if (animationsEnabled) tween(CinovaMotion.HoverDurationMs) else snap(),
        label = "posterSurface",
    )

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(surfaceColor)
            .border(1.dp, borderColor, shape)
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false }
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide) 16f / 9f else 2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            item.accent.copy(alpha = 0.45f),
                            CinovaColors.SurfaceElevated,
                            Color(0xFF0A0B0E),
                        ),
                    ),
                ),
        ) {
            when {
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                imageLoading -> {
                    LoadingShimmer(modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(10.dp))
                }
                else -> {
                    Text(
                        text = item.title.take(1).uppercase(),
                        color = Color.White.copy(alpha = 0.14f),
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }

            // Bottom readability scrim
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                        ),
                    ),
            )

            // Top-left quality badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = item.badge,
                    color = CinovaColors.OrangeSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Top-right rating badge
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFC94D),
                    modifier = Modifier.size(11.dp),
                )
                Text(
                    text = item.rating,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Smooth hover play overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = hovered,
                enter = if (animationsEnabled) fadeIn(tween(CinovaMotion.HoverDurationMs)) else fadeIn(snap()),
                exit = if (animationsEnabled) fadeOut(tween(120)) else fadeOut(snap()),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.30f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(CinovaColors.OrangePrimary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Preview ${item.title}",
                            tint = Color(0xFF0C0D10),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Continue watching progress bar
            item.progress?.let { p ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.White.copy(alpha = 0.2f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(p.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(CinovaColors.OrangePrimary),
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = CinovaColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${item.category} · ${item.year}",
            style = MaterialTheme.typography.bodySmall,
            color = CinovaColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
