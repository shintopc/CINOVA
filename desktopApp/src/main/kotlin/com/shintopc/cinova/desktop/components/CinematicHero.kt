package com.shintopc.cinova.desktop.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.theme.CinovaMotion

@Composable
fun CinematicHero(
    item: DesktopMediaItem,
    onWatchNow: () -> Unit,
    onMoreDetails: () -> Unit,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var visible by remember(item.id) { mutableStateOf(!animationsEnabled) }
    var backdrop by remember(item.posterUrl) {
        mutableStateOf<ImageBitmap?>(DesktopNetwork.imageCache.peek(item.posterUrl))
    }

    LaunchedEffect(item.id) { visible = true }
    LaunchedEffect(item.posterUrl) {
        if (backdrop == null && !item.posterUrl.isNullOrBlank()) {
            backdrop = DesktopNetwork.imageCache.load(item.posterUrl)
        }
    }

    val shape = RoundedCornerShape(20.dp)
    AnimatedVisibility(
        visible = visible,
        enter = if (animationsEnabled) fadeIn(tween(CinovaMotion.HeroDurationMs, easing = CinovaMotion.StandardEasing)) else fadeIn(snap()),
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(258.dp)
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            CinovaColors.SurfaceElevated,
                            item.accent.copy(alpha = 0.24f),
                            CinovaColors.Surface,
                        ),
                    ),
                )
                .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.42f), shape)
                .clickable(onClick = onMoreDetails),
        ) {
            backdrop?.let { img ->
                Image(
                    bitmap = img,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Cinematic horizontal & vertical gradient scrims
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                CinovaColors.Background.copy(alpha = 0.94f),
                                CinovaColors.Background.copy(alpha = 0.72f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(90.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, CinovaColors.Background.copy(alpha = 0.85f)),
                        ),
                    ),
            )

            // Translucent glass information panel
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 28.dp, vertical = 22.dp)
                    .fillMaxWidth(0.70f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HeroBadge(text = "FEATURED", accent = true)
                    HeroBadge(text = item.badge)
                    HeroBadge(text = item.year.toString())
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Default.Star, null, tint = Color(0xFFFFC94D), modifier = Modifier.size(12.dp))
                        Text(item.rating, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = CinovaColors.TextPrimary,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = item.category,
                    style = MaterialTheme.typography.labelMedium,
                    color = CinovaColors.OrangeSecondary,
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    text = item.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CinovaColors.TextSecondary,
                    maxLines = 2,
                )

                Spacer(Modifier.height(18.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        onClick = onWatchNow,
                        primary = true,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF0C0D10),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Watch Now", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                    }
                    GlassButton(
                        onClick = onMoreDetails,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = CinovaColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("More Details", color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBadge(text: String, accent: Boolean = false) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (accent) CinovaColors.OrangePrimary.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.55f))
            .border(
                1.dp,
                if (accent) CinovaColors.OrangePrimary.copy(alpha = 0.65f) else CinovaColors.GlassBorder,
                RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = if (accent) CinovaColors.OrangeSecondary else CinovaColors.TextPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
        )
    }
}
