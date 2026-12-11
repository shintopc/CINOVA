/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.components.Hanko
import com.shintopc.cinova.ui.components.KanjiMark
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlinx.coroutines.delay

/**
 * Hikari-inspired focus-driven cinematic hero panel for Android TV.
 *
 * Debounces rapid D-pad focus changes ([HomeMotion.TvHeroDebounceMs]) and retains
 * the previously displayed artwork/metadata until the newly focused item settles,
 * preventing flicker or bursty image requests during fast remote navigation.
 */
@Composable
fun TvCinematicHero(
    focusedItem: HomeHeroItem?,
    spec: HomeLayoutSpec,
    onPlay: (HomeHeroItem) -> Unit,
    onDetails: (HomeHeroItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    var settledItem by remember { mutableStateOf(focusedItem) }

    LaunchedEffect(focusedItem?.id) {
        if (focusedItem == null) return@LaunchedEffect
        if (settledItem == null) {
            settledItem = focusedItem
            return@LaunchedEffect
        }
        delay(HomeMotion.TvHeroDebounceMs)
        settledItem = focusedItem
    }

    val item = settledItem ?: return
    val shape = HomeDesignTokens.HeroShape
    val horizontalScrim = remember { HomeDesignTokens.heroHorizontalScrim(Color.Black) }
    val verticalScrim = remember { HomeDesignTokens.heroVerticalScrim(Color.Black) }
    val accentGlow = HomeDesignTokens.rememberHeroAccentGlow()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(spec.heroHeight)
            .clip(shape)
            .background(Color.Black)
            .border(1.dp, p.textPrimary.copy(alpha = 0.10f), shape)
            .testTag("tv_cinematic_hero"),
    ) {
        Crossfade(
            targetState = item,
            animationSpec = HomeMotion.heroCrossfade(reduced),
            label = "tvHeroArtwork",
        ) { current ->
            Box(Modifier.fillMaxSize()) {
                PosterImage(
                    url = current.backdropUrl ?: current.posterUrl,
                    headers = current.headers,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(horizontalScrim))
                Box(Modifier.fillMaxSize().background(verticalScrim))
                Box(Modifier.fillMaxSize().background(accentGlow))
            }
        }

        KanjiMark(
            text = if (item.isFresh) "新" else "映",
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 20.dp, top = 12.dp),
            size = 92.sp,
            color = Color.White,
            alpha = 0.06f,
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = spec.heroMaxTextWidth),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = item.badge.uppercase(),
                        color = if (item.isFresh) p.accentBright else Color.White.copy(alpha = 0.80f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                        maxLines = 1,
                    )
                    if (!item.rating.isNullOrBlank()) {
                        Text(
                            text = item.rating,
                            color = Color(0xFFFFD54F),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    if (!item.sourceName.isNullOrBlank()) {
                        Text(
                            text = item.sourceName,
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaText = listOfNotNull(item.subtitle, item.metaLine).joinToString(" · ")
                if (metaText.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = metaText,
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!item.description.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.description,
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { onPlay(item) },
                        shape = HomeDesignTokens.PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black,
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                        modifier = Modifier.height(42.dp).testTag("tv_hero_play"),
                    ) {
                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.primaryCtaLabel,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        )
                    }

                    OutlinedButton(
                        onClick = { onDetails(item) },
                        shape = HomeDesignTokens.PillShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.42f)),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                        modifier = Modifier.height(42.dp).testTag("tv_hero_details"),
                    ) {
                        Icon(Icons.Outlined.Info, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.secondaryCtaLabel,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                        )
                    }
                }
            }

            if (item.posterUrl != null) {
                Spacer(Modifier.width(24.dp))
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.90f)
                        .aspectRatio(HomeDesignTokens.PosterAspectRatio)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(14.dp)),
                ) {
                    PosterImage(item.posterUrl, item.headers, Modifier.fillMaxSize())
                    if (item.isFresh) {
                        Hanko(modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                    }
                }
            }
        }
    }
}
