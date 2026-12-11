/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Focus-aware TV poster shelf used inside [HomeScreen] when `LocalTvMode.current == true`.
 * Reports focused items upward so [TvCinematicHero] updates asynchronously without blocking
 * D-pad movement, and renders a high-visibility focus border + subtle scale transition.
 */
@Composable
fun TvPosterShelf(
    items: List<OnlineItem>,
    spec: HomeLayoutSpec,
    onFocusItem: (HomeHeroItem) -> Unit,
    onItemClick: (OnlineItem) -> Unit,
    modifier: Modifier = Modifier,
    keyPrefix: String = "",
    testTag: String = "tv_poster_shelf",
) {
    if (items.isEmpty()) return
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .focusGroup()
            .testTag(testTag),
        contentPadding = PaddingValues(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
    ) {
        items(
            items = items,
            key = { item -> if (keyPrefix.isEmpty()) item.key else "${keyPrefix}_${item.key}" },
        ) { item ->
            TvFocusablePosterCard(
                item = item,
                spec = spec,
                onFocused = {
                    onFocusItem(
                        HomeHeroItem(
                            id = item.key,
                            title = item.name,
                            badge = item.type ?: "Featured",
                            subtitle = item.api,
                            posterUrl = item.posterUrl,
                            headers = item.posterHeaders,
                            rating = item.score?.takeIf { it > 0 }?.let { "★ %.1f".format(java.util.Locale.US, it) },
                            sourceName = item.api,
                            onlineItem = item,
                        ),
                    )
                },
                onClick = { onItemClick(item) },
            )
        }
    }
}

@Composable
private fun TvFocusablePosterCard(
    item: OnlineItem,
    spec: HomeLayoutSpec,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && !reduced) HomeDesignTokens.TvFocusScale else HomeDesignTokens.TvRestScale,
        animationSpec = HomeMotion.focusScale(reduced),
        label = "tvCardScale",
    )
    val shape = HomeDesignTokens.PosterShape
    val borderColor = if (focused) p.accentBright else p.textPrimary.copy(alpha = 0.08f)
    val borderWidth = if (focused) HomeDesignTokens.TvFocusBorderWidth else 1.dp

    Column(
        modifier = Modifier
            .width(spec.posterWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { state ->
                if (focused != state.isFocused) {
                    focused = state.isFocused
                    if (state.isFocused) onFocused()
                }
            }
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "Open ${item.name}", onClick = onClick)
            .testTag("tv_poster_${item.key}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(HomeDesignTokens.PosterAspectRatio)
                .clip(shape)
                .background(p.surfaceContainerHigh)
                .border(borderWidth, borderColor, shape),
        ) {
            PosterImage(item.posterUrl, item.posterHeaders, Modifier.fillMaxSize())
            if (focused) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                            ),
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = item.api,
                        color = p.accentBright,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.name,
            style = MaterialTheme.typography.titleSmall,
            color = if (focused) p.textPrimary else p.textSecondary,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
