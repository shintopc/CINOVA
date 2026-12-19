package com.shintopc.cinova.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.components.CinematicHero
import com.shintopc.cinova.desktop.components.ContentCarousel
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassCard
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.desktop.theme.CinovaMotion
import java.time.LocalTime

@Composable
fun DesktopContentHost(
    state: DesktopAppState,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
) {
    val compact = state.uiPrefs.compactDensity
    val animEnabled = state.uiPrefs.animationsEnabled
    val hPad = if (fullscreen) 0.dp else if (compact) 20.dp else 28.dp
    val vPad = if (fullscreen) 0.dp else if (compact) 14.dp else 20.dp

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CinovaColors.Background)
            .padding(horizontal = hPad, vertical = vPad),
    ) {
        if (!fullscreen) {
            DesktopHeader(state)
            Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
        }

        if (!fullscreen) state.selectedItem?.let { item ->
            SelectedItemBanner(
                item = item,
                onOpenPlayer = { state.navigate(DesktopRoute.PLAYER) },
                onClose = { state.selectItem(null) },
            )
            Spacer(Modifier.height(14.dp))
        }

        AnimatedContent(
            targetState = state.currentRoute,
            transitionSpec = {
                if (animEnabled) {
                    fadeIn(tween(CinovaMotion.PageDurationMs, easing = CinovaMotion.StandardEasing)) togetherWith
                        fadeOut(tween(140))
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "routeTransition",
            modifier = Modifier.weight(1f),
        ) { route ->
            when (route) {
                DesktopRoute.HOME -> DesktopHomeScreen(state)
                DesktopRoute.LIVE_TV -> DesktopLiveTvScreen(state)
                DesktopRoute.MOVIES -> DesktopCatalogScreen(
                    title = "Trending Movies",
                    subtitle = "Curated films & 4K releases",
                    items = state.trendingMovies,
                    animationsEnabled = animEnabled,
                    onItemClick = state::selectItem,
                )
                DesktopRoute.SERIES -> DesktopCatalogScreen(
                    title = "Popular Series",
                    subtitle = "Continuing episodes & shows",
                    items = state.popularSeries,
                    animationsEnabled = animEnabled,
                    onItemClick = state::selectItem,
                )
                DesktopRoute.SEARCH -> DesktopSearchScreen(state)
                DesktopRoute.SETTINGS -> DesktopSettingsScreen(state)
                DesktopRoute.PLAYER -> DesktopPlayerScreen(state)
                DesktopRoute.PROFILES -> DesktopProfilesScreen(state)
                DesktopRoute.ADDONS -> DesktopAddonsScreen(state)
                DesktopRoute.SMB -> DesktopSmbScreen(state)
            }
        }
    }
}

@Composable
private fun DesktopHeader(state: DesktopAppState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = state.currentRoute.label,
                style = MaterialTheme.typography.headlineLarge,
                color = CinovaColors.TextPrimary,
            )
            Text(
                text = state.currentRoute.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
            )
        }
        GlassCard(
            onClick = { state.navigate(DesktopRoute.SEARCH) },
            shape = RoundedCornerShape(10.dp),
            accentHighlight = true,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Quick Search",
                    tint = CinovaColors.OrangeSecondary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Search titles… (Ctrl+5)",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun DesktopHomeScreen(state: DesktopAppState) {
    val greeting = remember {
        val hour = LocalTime.now().hour
        when {
            hour < 12 -> "Good Morning, CINOVA"
            hour < 17 -> "Good Afternoon, CINOVA"
            else -> "Good Evening, CINOVA"
        }
    }
    val animEnabled = state.uiPrefs.animationsEnabled
    val spacing = if (state.uiPrefs.compactDensity) 18.dp else 24.dp

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        item("welcome") {
            Column {
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.headlineSmall,
                    color = CinovaColors.TextPrimary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Welcome back to CINOVA",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CinovaColors.TextSecondary,
                )
            }
        }

        item("featured") {
            CinematicHero(
                item = state.featured,
                onWatchNow = { state.navigate(DesktopRoute.PLAYER) },
                onMoreDetails = { state.selectItem(state.featured) },
                animationsEnabled = animEnabled,
            )
        }

        item("quick_launch") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                QuickLaunchCard(
                    title = "Live TV",
                    subtitle = "${state.liveTv.playlists.size} playlist(s)",
                    icon = Icons.Default.LiveTv,
                    onClick = { state.navigate(DesktopRoute.LIVE_TV) },
                    modifier = Modifier.weight(1f),
                )
                QuickLaunchCard(
                    title = "Player",
                    subtitle = "Local & URL",
                    icon = Icons.Default.PlayCircle,
                    onClick = { state.navigate(DesktopRoute.PLAYER) },
                    modifier = Modifier.weight(1f),
                )
                QuickLaunchCard(
                    title = "Addons & Cast",
                    subtitle = "Stremio · DLNA",
                    icon = Icons.Default.Extension,
                    onClick = { state.navigate(DesktopRoute.ADDONS) },
                    modifier = Modifier.weight(1f),
                )
                QuickLaunchCard(
                    title = "SMB Shares",
                    subtitle = "LAN folders",
                    icon = Icons.Default.FolderShared,
                    onClick = { state.navigate(DesktopRoute.SMB) },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item("continue") {
            ContentCarousel(
                title = "Continue Watching",
                subtitle = "Pick up where you left off",
                items = state.continueWatching,
                wideCards = true,
                animationsEnabled = animEnabled,
                onItemClick = state::selectItem,
            )
        }

        item("trending_movies") {
            ContentCarousel(
                title = "Trending Movies",
                subtitle = "Most watched across desktop & mobile",
                items = state.trendingMovies,
                animationsEnabled = animEnabled,
                onItemClick = state::selectItem,
            )
        }

        item("popular_series") {
            ContentCarousel(
                title = "Popular Series",
                subtitle = "New episodes & binge picks",
                items = state.popularSeries,
                animationsEnabled = animEnabled,
                onItemClick = state::selectItem,
            )
        }

        item("bottom_spacer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun QuickLaunchCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier,
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinovaColors.OrangePrimary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = CinovaColors.OrangeSecondary, modifier = Modifier.size(18.dp))
            }
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun DesktopCatalogScreen(
    title: String,
    subtitle: String,
    items: List<DesktopMediaItem>,
    animationsEnabled: Boolean,
    onItemClick: (DesktopMediaItem) -> Unit,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item("header") { SectionHeader(title, subtitle) }
        item("grid") { ResponsiveContentGrid(items = items, onItemClick = onItemClick) }
    }
}

@Composable
private fun DesktopSearchScreen(state: DesktopAppState) {
    val q = state.searchQuery.trim()
    val matches = if (q.isEmpty()) {
        state.allItems
    } else {
        state.allItems.filter {
            it.title.contains(q, ignoreCase = true) || it.category.contains(q, ignoreCase = true)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = state::updateSearch,
            placeholder = { Text("Search movies, series, or genres…", color = CinovaColors.TextTertiary) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = CinovaColors.OrangeSecondary) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CinovaColors.OrangePrimary,
                unfocusedBorderColor = CinovaColors.GlassBorder,
                focusedTextColor = CinovaColors.TextPrimary,
                unfocusedTextColor = CinovaColors.TextPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item("results_header") {
                SectionHeader(
                    title = if (q.isEmpty()) "All Sample Titles" else "Results for \"$q\"",
                    subtitle = "${matches.size} items",
                )
            }
            item("results_grid") {
                if (matches.isEmpty()) {
                    GlassPanel(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No matching titles found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = CinovaColors.TextSecondary,
                        )
                    }
                } else {
                    ResponsiveContentGrid(items = matches, onItemClick = state::selectItem)
                }
            }
        }
    }
}

@Composable
private fun SelectedItemBanner(
    item: DesktopMediaItem,
    onOpenPlayer: () -> Unit,
    onClose: () -> Unit,
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        elevated = true,
        borderColor = CinovaColors.OrangePrimary.copy(alpha = 0.5f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Selected: ${item.title} (${item.year})",
                    style = MaterialTheme.typography.titleSmall,
                    color = CinovaColors.TextPrimary,
                )
                Text(
                    text = "${item.category} · ${item.badge} · ★ ${item.rating}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
            GlassButton(onClick = onOpenPlayer, primary = true) {
                Text("Open Player", color = androidx.compose.ui.graphics.Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close preview", tint = CinovaColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = CinovaColors.TextPrimary,
            fontSize = 19.sp,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = CinovaColors.TextSecondary,
        )
    }
}
