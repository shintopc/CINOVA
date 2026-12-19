package com.shintopc.cinova.desktop.ui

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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.player.MpvConfiguration
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.desktop.storage.WindowsAppPaths
import com.shintopc.cinova.desktop.theme.CinovaColors
import java.io.File

@Composable
fun DesktopContentHost(
    state: DesktopAppState,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CinovaColors.Background)
            .padding(horizontal = if (fullscreen) 0.dp else 28.dp, vertical = if (fullscreen) 0.dp else 22.dp),
    ) {
        if (!fullscreen) {
            DesktopHeader(state)
            Spacer(Modifier.height(18.dp))
        }

        if (!fullscreen) state.selectedItem?.let { item ->
            SelectedItemBanner(item = item, onClose = { state.selectItem(null) })
            Spacer(Modifier.height(16.dp))
        }

        when (state.currentRoute) {
            DesktopRoute.HOME -> DesktopHomeScreen(state)
            DesktopRoute.LIVE_TV -> DesktopLiveTvScreen(state)
            DesktopRoute.MOVIES -> DesktopCatalogScreen(
                title = "Trending Movies",
                subtitle = "Curated sample films for desktop layout verification",
                items = state.trendingMovies,
                onItemClick = state::selectItem,
            )
            DesktopRoute.SERIES -> DesktopCatalogScreen(
                title = "Popular Series",
                subtitle = "Continuing episodes & shows",
                items = state.popularSeries,
                onItemClick = state::selectItem,
            )
            DesktopRoute.SEARCH -> DesktopSearchScreen(state)
            DesktopRoute.SETTINGS -> DesktopSettingsScreen()
            DesktopRoute.PLAYER -> DesktopPlayerScreen(state)
            DesktopRoute.PROFILES -> DesktopProfilesScreen(state)
            DesktopRoute.ADDONS -> DesktopAddonsScreen(state)
            DesktopRoute.SMB -> DesktopSmbScreen(state)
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
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(CinovaColors.SurfaceElevated)
                .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                .clickable { state.navigate(DesktopRoute.SEARCH) }
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item("welcome") {
            Column {
                Text(
                    text = "Welcome back to CINOVA",
                    style = MaterialTheme.typography.headlineSmall,
                    color = CinovaColors.TextPrimary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Native Windows 11 x64 Compose Desktop UI — Stage 2 foundation",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CinovaColors.TextSecondary,
                )
            }
        }

        item("featured") {
            FeaturedHeroCard(
                item = state.featured,
                onClick = { state.selectItem(state.featured) },
            )
        }

        item("continue") {
            SectionHeader("Continue Watching", "Pick up where you left off")
            Spacer(Modifier.height(12.dp))
            ResponsiveContentGrid(
                items = state.continueWatching,
                wideCards = true,
                onItemClick = state::selectItem,
            )
        }

        item("trending_movies") {
            SectionHeader("Trending Movies", "Most watched across desktop & mobile")
            Spacer(Modifier.height(12.dp))
            ResponsiveContentGrid(
                items = state.trendingMovies,
                onItemClick = state::selectItem,
            )
        }

        item("popular_series") {
            SectionHeader("Popular Series", "New episodes & binge picks")
            Spacer(Modifier.height(12.dp))
            ResponsiveContentGrid(
                items = state.popularSeries,
                onItemClick = state::selectItem,
            )
        }

        item("bottom_spacer") {
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun FeaturedHeroCard(
    item: DesktopMediaItem,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        CinovaColors.SurfaceElevated,
                        item.accent.copy(alpha = 0.22f),
                        CinovaColors.Surface,
                    ),
                ),
            )
            .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.4f), shape)
            .clickable(onClick = onClick)
            .padding(24.dp),
    ) {
        Column(Modifier.fillMaxWidth(0.72f)) {
            Text(
                text = "FEATURED · ${item.badge} · ★ ${item.rating}",
                style = MaterialTheme.typography.labelMedium,
                color = CinovaColors.OrangeSecondary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineLarge,
                color = CinovaColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodyMedium,
                color = CinovaColors.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Preview Details", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DesktopCatalogScreen(
    title: String,
    subtitle: String,
    items: List<DesktopMediaItem>,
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
                unfocusedBorderColor = CinovaColors.Border,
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
                    Text(
                        text = "No matching sample titles.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = CinovaColors.TextSecondary,
                    )
                } else {
                    ResponsiveContentGrid(items = matches, onItemClick = state::selectItem)
                }
            }
        }
    }
}

@Composable
private fun DesktopSettingsScreen() {
    val mpvConfig = MpvConfiguration()
    val resolvedPaths = runCatching { DesktopStorage.paths }.getOrElse { WindowsAppPaths.resolve() }
    val mpvPath = mpvConfig.libraryPath?.takeIf { it.isNotBlank() }
        ?: File(resolvedPaths.dataDir, "native/win-x64/libmpv-2.dll").absolutePath
    val mpvFound = File(mpvPath).isFile

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("theme") {
            SettingsInfoCard("Theme", "CINOVA Dark Charcoal (#0C0D10) & Orange (#FF7A00)")
        }
        item("window") {
            SettingsInfoCard("Minimum Window Size", "1100 × 700 (Resizable · F / Esc for Fullscreen)")
        }
        item("storage") {
            SettingsInfoCard(
                "Data & Cache Storage",
                "Data: ${resolvedPaths.dataDir.absolutePath}\nCache: ${resolvedPaths.cacheDir.absolutePath}",
            )
        }
        item("player") {
            SettingsInfoCard(
                "Embedded Player (libmpv)",
                "Status: ${if (mpvFound) "DLL found" else "DLL not found (configure -Dmpv.library.path or MPV_LIBRARY_PATH)"}\n" +
                    "Path: $mpvPath\n" +
                    "Video: ${mpvConfig.vo} (${mpvConfig.hwdec}) · Audio: ${mpvConfig.ao}",
            )
        }
        item("shortcuts") {
            SettingsInfoCard(
                "Keyboard Shortcuts",
                "Ctrl+1..0 switch tabs · Space play/pause · F fullscreen · M mute · Left/Right seek · Up/Down volume · Esc exit fullscreen/preview",
            )
        }
    }
}

@Composable
private fun SettingsInfoCard(title: String, detail: String) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinovaColors.Surface)
            .border(1.dp, CinovaColors.Border, shape)
            .padding(16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
    }
}

@Composable
private fun SelectedItemBanner(
    item: DesktopMediaItem,
    onClose: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CinovaColors.SurfaceElevated)
            .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.5f), shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "Selected: ${item.title} (${item.year})",
                style = MaterialTheme.typography.titleSmall,
                color = CinovaColors.TextPrimary,
            )
            Text(
                text = "${item.category} · ${item.badge} · Playback engine arrives in Stage 4 (libmpv).",
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
            )
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "Close preview", tint = CinovaColors.TextSecondary)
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
