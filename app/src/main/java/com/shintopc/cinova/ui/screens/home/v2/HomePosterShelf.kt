/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.ui.feed.FeedSlot
import com.shintopc.cinova.ui.screens.online.PosterCard

/**
 * Reusable horizontal poster shelf for Home UI 2.0 (New Arrivals, Extension shelves,
 * Online Home shelves) with stable keys and adaptive card sizing from [HomeLayoutSpec].
 */
@Composable
fun HomePosterShelf(
    items: List<OnlineItem>,
    spec: HomeLayoutSpec,
    slotKey: String,
    onItemClick: (OnlineItem) -> Unit,
    modifier: Modifier = Modifier,
    horizontal: Boolean = false,
    showSource: Boolean = true,
    keyPrefix: String = "",
    contentPadding: PaddingValues = PaddingValues(0.dp),
    testTag: String = "home_poster_shelf",
) {
    if (items.isEmpty()) return
    val cardWidth = if (horizontal) spec.landscapeCardWidth else spec.posterWidth
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
    ) {
        items(
            items = items,
            key = { item -> if (keyPrefix.isEmpty()) item.key else "${keyPrefix}_${item.key}" },
        ) { item ->
            FeedSlot(slotKey) {
                PosterCard(
                    item = item,
                    onClick = { onItemClick(item) },
                    width = cardWidth,
                    horizontal = horizontal,
                    showSource = showSource,
                )
            }
        }
    }
}
