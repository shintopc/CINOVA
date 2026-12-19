/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Nuvio-inspired horizontal poster shelf for Malayalam-first Home sections.
 * Supports Mobile touch scrolling, Tablet sizing, and Android TV D-pad focus indicators.
 */
@Composable
fun HomeCatalogShelf(
    items: List<HomeCatalogItem>,
    spec: HomeLayoutSpec,
    onItemClick: (HomeCatalogItem) -> Unit,
    modifier: Modifier = Modifier,
    profile: CarouselProfile = CarouselProfile.STANDARD,
    autoScrollEnabled: Boolean = true,
    onFocusItem: ((HomeCatalogItem) -> Unit)? = null,
    testTag: String = "home_catalog_shelf",
) {
    if (items.isEmpty()) return
    val cardWidth = if (profile == CarouselProfile.COMPACT) spec.posterWidth * 0.88f else spec.posterWidth
    ParallaxCarouselRow(
        items = items,
        keyOf = { it.id },
        profile = profile,
        spec = spec,
        itemWidth = cardWidth,
        autoScrollEnabled = autoScrollEnabled,
        modifier = modifier,
        testTag = testTag,
    ) { item, parallaxPx, _ ->
        HomeCatalogPosterCard(
            item = item,
            spec = spec,
            profile = profile,
            parallaxOffsetPx = parallaxPx,
            onClick = { onItemClick(item) },
            onFocused = { onFocusItem?.invoke(item) },
        )
    }
}

@Composable
private fun HomeCatalogPosterCard(
    item: HomeCatalogItem,
    spec: HomeLayoutSpec,
    profile: CarouselProfile,
    parallaxOffsetPx: Float,
    onClick: () -> Unit,
    onFocused: () -> Unit,
) {
    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    val cfg = remember(profile) { ParallaxCarouselDefaults.configFor(profile) }
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && spec.isTv) HomeDesignTokens.TvFocusScale else HomeDesignTokens.TvRestScale,
        animationSpec = HomeMotion.focusScale(reduced),
        label = "posterFocusScale",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                if (!reduced && spec.isTv) {
                    scaleX = scale
                    scaleY = scale
                }
            }
            .clip(HomeDesignTokens.PosterShape)
            .onFocusChanged {
                val now = it.isFocused
                if (focused != now) {
                    focused = now
                    if (now) onFocused()
                }
            }
            .clickable(
                role = Role.Button,
                onClickLabel = "Open ${item.title}",
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(item.title, item.language.label, item.year, item.rating).joinToString(", ")
            }
            .testTag("home_poster_${item.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(HomeDesignTokens.PosterAspectRatio)
                .clip(HomeDesignTokens.PosterShape)
                .background(p.surfaceContainerHigh)
                .border(
                    width = if (focused && spec.isTv) HomeDesignTokens.TvFocusBorderWidth else 1.dp,
                    color = if (focused && spec.isTv) p.accent else p.outlineVariant.copy(alpha = 0.45f),
                    shape = HomeDesignTokens.PosterShape,
                ),
        ) {
            PosterImage(
                url = item.posterUrl,
                headers = item.headers,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (!reduced && parallaxOffsetPx != 0f) {
                            scaleX = 1.08f
                            scaleY = 1.08f
                            translationX = parallaxOffsetPx
                        }
                    },
            )
            if (cfg.showBottomGradient) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                            ),
                        ),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.language.code.uppercase(),
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.68f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                if (!item.rating.isNullOrBlank()) {
                    Text(
                        text = item.rating,
                        color = Color(0xFFFFD54F),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = p.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = if (profile == CarouselProfile.COMPACT) "" else listOfNotNull(item.year, item.sourceName).joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                color = p.textSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
