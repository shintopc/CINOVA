/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.ui.components.SkeletonBlock

/**
 * Standardized loading skeletons for Home UI 2.0, reusing CINOVA's [SkeletonBlock].
 */
@Composable
fun HomeHeroSkeleton(
    spec: HomeLayoutSpec,
    modifier: Modifier = Modifier,
) {
    SkeletonBlock(
        width = null,
        height = spec.heroHeight,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spec.horizontalGutter),
        shape = HomeDesignTokens.HeroShape,
    )
}

@Composable
fun HomeShelfSkeleton(
    spec: HomeLayoutSpec,
    modifier: Modifier = Modifier,
    cardCount: Int = 5,
    horizontalCards: Boolean = false,
) {
    val cardWidth = if (horizontalCards) spec.landscapeCardWidth else spec.posterWidth
    val ratio = if (horizontalCards) HomeDesignTokens.BackdropAspectRatio else HomeDesignTokens.PosterAspectRatio
    val cardHeight = cardWidth / ratio
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = spec.horizontalGutter),
        horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
        userScrollEnabled = false,
    ) {
        items(cardCount) {
            Column(Modifier.width(cardWidth)) {
                SkeletonBlock(
                    width = cardWidth,
                    height = cardHeight,
                    shape = HomeDesignTokens.PosterShape,
                )
                Spacer(Modifier.height(8.dp))
                SkeletonBlock(width = cardWidth * 0.8f, height = 12.dp)
            }
        }
    }
}

@Composable
fun HomeGridRowSkeleton(
    columns: Int,
    spacing: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        repeat(columns) {
            SkeletonBlock(
                width = null,
                height = 156.dp,
                modifier = Modifier
                    .weight(1f)
                    .aspectRatio(HomeDesignTokens.PosterAspectRatio),
                shape = HomeDesignTokens.PosterShape,
            )
        }
    }
}
