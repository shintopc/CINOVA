/*
 * CINOVA TorrentHub — Reusable UI Components (Result Cards, Shimmer, Filter/Sort Bars, Badges).
 */
package com.shintopc.cinova.torrenthub.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SortCriteria
import com.shintopc.cinova.torrenthub.model.SortOptions
import com.shintopc.cinova.torrenthub.model.SortOrder
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.OverlineStyle

@Composable
fun SafeModeBanner(
    safeMode: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMtPalette.current
    val bg = if (safeMode) palette.accent.copy(alpha = 0.14f) else palette.surfaceContainerHigh
    val border = if (safeMode) palette.accent.copy(alpha = 0.45f) else palette.outlineVariant

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = null,
                tint = if (safeMode) palette.accent else palette.textSecondary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (safeMode) "Safe Mode Active" else "Safe Mode Off",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                )
                Text(
                    text = if (safeMode) {
                        "NSFW categories & unverified/unsafe providers are hidden"
                    } else {
                        "All configured providers and categories are visible"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
            Text(
                text = if (safeMode) "ON" else "OFF",
                style = OverlineStyle,
                color = if (safeMode) palette.accent else palette.textSecondary,
            )
        }
    }
}

@Composable
fun CategoryFilterRow(
    categories: List<TorrentCategory>,
    selected: TorrentCategory,
    onSelect: (TorrentCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMtPalette.current
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(categories, key = { it.name }) { cat ->
            val isSelected = cat == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(cat) },
                label = { Text(cat.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = palette.chipSelected,
                    selectedLabelColor = palette.onChipSelected,
                    containerColor = palette.surfaceContainer,
                    labelColor = palette.textSecondary,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = palette.outlineVariant,
                    selectedBorderColor = palette.chipSelected,
                ),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SortAndFilterBar(
    sortOptions: SortOptions,
    onSortChange: (SortCriteria) -> Unit,
    onToggleOrder: () -> Unit,
    providersInResults: List<String>,
    selectedProvider: String?,
    onProviderSelect: (String?) -> Unit,
    hideDead: Boolean,
    onToggleHideDead: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMtPalette.current
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var providerMenuExpanded by remember { mutableStateOf(false) }

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            OutlinedButton(
                onClick = { sortMenuExpanded = true },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                border = BorderStroke(1.dp, palette.outlineVariant),
            ) {
                Text(
                    text = "Sort: ${sortOptions.criteria.label} (${if (sortOptions.order == SortOrder.Descending) "↓" else "↑"})",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary,
                )
            }
            DropdownMenu(
                expanded = sortMenuExpanded,
                onDismissRequest = { sortMenuExpanded = false },
            ) {
                SortCriteria.entries.forEach { criteria ->
                    DropdownMenuItem(
                        text = { Text(criteria.label) },
                        onClick = {
                            onSortChange(criteria)
                            sortMenuExpanded = false
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            if (sortOptions.order == SortOrder.Descending) {
                                "Switch to Ascending"
                            } else {
                                "Switch to Descending"
                            },
                        )
                    },
                    onClick = {
                        onToggleOrder()
                        sortMenuExpanded = false
                    },
                )
            }
        }

        if (providersInResults.size > 1) {
            Box {
                OutlinedButton(
                    onClick = { providerMenuExpanded = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, palette.outlineVariant),
                ) {
                    Text(
                        text = selectedProvider ?: "All providers",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textPrimary,
                    )
                }
                DropdownMenu(
                    expanded = providerMenuExpanded,
                    onDismissRequest = { providerMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("All providers") },
                        onClick = {
                            onProviderSelect(null)
                            providerMenuExpanded = false
                        },
                    )
                    providersInResults.forEach { providerName ->
                        DropdownMenuItem(
                            text = { Text(providerName) },
                            onClick = {
                                onProviderSelect(providerName)
                                providerMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }

        FilterChip(
            selected = hideDead,
            onClick = onToggleHideDead,
            label = { Text("Active only") },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = palette.chipSelected,
                selectedLabelColor = palette.onChipSelected,
                containerColor = palette.surfaceContainer,
                labelColor = palette.textSecondary,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentResultCard(
    item: TorrentItem,
    isBookmarked: Boolean,
    onOpenDetails: () -> Unit,
    onPlayInCinova: () -> Unit,
    onCopyMagnet: () -> Unit,
    onShareMagnet: () -> Unit,
    onOpenSourcePage: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalMtPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) palette.accent else palette.outlineVariant,
        label = "cardFocusBorder",
    )
    val containerColor by animateColorAsState(
        targetValue = if (isFocused) palette.surfaceContainerHigh else palette.surfaceContainer,
        label = "cardFocusBg",
    )

    val canPlay = item.magnetUri is MagnetUriState.Available ||
        (item.magnetUri is MagnetUriState.RequiresFetch && item.magnetUri.url.isNotBlank()) ||
        !item.fileDownloadLink.isNullOrBlank()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onOpenDetails),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onToggleBookmark,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Bookmark",
                        tint = if (isBookmarked) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MetaPill(item.providerName, palette.accent.copy(alpha = 0.16f), palette.accent)
                item.category?.let { MetaPill(it.label, palette.surfaceVariant, palette.textSecondary) }
                item.size?.let { MetaPill(it, palette.surfaceVariant, palette.textPrimary) }
                item.seeders?.let { MetaPill("S: $it", Color(0xFF163822), Color(0xFF69F0AE)) }
                item.peers?.let { MetaPill("P: $it", palette.surfaceVariant, palette.textSecondary) }
                TorrentDateParser.formatDisplay(item.uploadDate)?.let { date ->
                    MetaPill(date, palette.surfaceVariant, palette.textSecondary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (canPlay) {
                    Button(
                        onClick = onPlayInCinova,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Play", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onCopyMagnet, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy Magnet",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onShareMagnet, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share Magnet",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (!item.detailsPageUrl.isNullOrBlank()) {
                    IconButton(onClick = onOpenSourcePage, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInBrowser,
                            contentDescription = "Open Source Page",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = onOpenDetails,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, palette.outlineVariant),
                ) {
                    Text("Details", style = MaterialTheme.typography.labelSmall, color = palette.textPrimary)
                }
            }
        }
    }
}

@Composable
private fun MetaPill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun ShimmerTorrentCardPlaceholder(modifier: Modifier = Modifier) {
    val palette = LocalMtPalette.current
    val transition = rememberInfiniteTransition(label = "torrentShimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "shimmerAlpha",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceContainer,
        border = BorderStroke(1.dp, palette.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .height(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.surfaceVariant.copy(alpha = alpha)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.surfaceVariant.copy(alpha = alpha)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.35f)
                    .height(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.surfaceVariant.copy(alpha = alpha)),
            )
        }
    }
}
