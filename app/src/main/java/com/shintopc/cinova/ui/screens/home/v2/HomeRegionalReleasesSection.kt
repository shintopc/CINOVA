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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.shintopc.cinova.ui.screens.online.OnlineSearchPending
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Combined Malayalam & Tamil New Releases shelf for Home UI 2.0.
 * Displays `All / Malayalam / Tamil` filter chips and a horizontal poster shelf
 * merging installed-extension items (direct open) with keyless discovery items (opens Search).
 */
@Composable
fun HomeRegionalReleasesSection(
    items: List<RegionalReleaseItem>,
    selectedLang: RegionalLang,
    onSelectLang: (RegionalLang) -> Unit,
    loading: Boolean,
    spec: HomeLayoutSpec,
    onOpenOnlineTitle: (OnlineItem) -> Unit,
    onOpenSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalMtPalette.current
    Column(modifier = modifier.fillMaxWidth().testTag("home_regional_releases")) {
        HomeSectionHeader(
            kana = "新作",
            overline = "Malayalam · Tamil",
            title = "New releases",
            actionLabel = "Search",
            onAction = onOpenSearch,
            topSpacing = 12.dp,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
                .focusGroup()
                .testTag("home_regional_chips"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RegionalLang.entries.forEach { lang ->
                val selected = lang == selectedLang
                Box(
                    modifier = Modifier
                        .clip(HomeDesignTokens.PillShape)
                        .background(if (selected) p.accent else p.surfaceContainerHigh)
                        .border(
                            width = 1.dp,
                            color = if (selected) p.accent else p.outlineVariant,
                            shape = HomeDesignTokens.PillShape,
                        )
                        .clickable(role = Role.Tab, onClick = { onSelectLang(lang) })
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("home_regional_chip_${lang.shortCode.lowercase()}"),
                ) {
                    Text(
                        text = lang.label,
                        color = if (selected) p.onAccent else p.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }

        when {
            loading && items.isEmpty() -> HomeShelfSkeleton(spec = spec, cardCount = 4)
            items.isEmpty() -> Text(
                text = "No ${selectedLang.label.lowercase()} releases found yet. Tap Search to find titles.",
                style = MaterialTheme.typography.bodySmall,
                color = p.textTertiary,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            else -> LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (spec.isTv) Modifier.focusGroup() else Modifier)
                    .testTag("home_regional_list"),
                contentPadding = PaddingValues(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
            ) {
                items(
                    items = items,
                    key = { it.id },
                ) { release ->
                    RegionalReleaseCard(
                        item = release,
                        spec = spec,
                        onClick = {
                            if (release.onlineItem != null) {
                                onOpenOnlineTitle(release.onlineItem)
                            } else {
                                OnlineSearchPending.query = release.title
                                onOpenSearch()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RegionalReleaseCard(
    item: RegionalReleaseItem,
    spec: HomeLayoutSpec,
    onClick: () -> Unit,
) {
    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (spec.isTv && focused && !reduced) HomeDesignTokens.TvFocusScale else HomeDesignTokens.TvRestScale,
        animationSpec = HomeMotion.focusScale(reduced),
        label = "regionalScale",
    )
    val shape = HomeDesignTokens.PosterShape
    val borderColor = if (spec.isTv && focused) p.accentBright else p.textPrimary.copy(alpha = 0.08f)
    val borderWidth = if (spec.isTv && focused) HomeDesignTokens.TvFocusBorderWidth else 1.dp

    Column(
        modifier = Modifier
            .width(spec.posterWidth)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { if (focused != it.isFocused) focused = it.isFocused }
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onClick)
            .testTag("home_regional_card_${item.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(HomeDesignTokens.PosterAspectRatio)
                .clip(shape)
                .background(p.surfaceContainerHigh)
                .border(borderWidth, borderColor, shape),
        ) {
            PosterImage(item.posterUrl, item.headers, Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = item.language.shortCode,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            color = p.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = item.subtitle ?: if (item.onlineItem != null) "Extension" else "Tap to search",
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
