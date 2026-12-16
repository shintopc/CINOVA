/*
 * CINOVA TorrentHub — Standalone Hub Screen (Home, Search, Browse, Saved, Providers).
 * Supports Mobile, Tablet, and Android TV (D-pad focusGroup & remote navigation).
 */
package com.shintopc.cinova.torrenthub.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.PageTitleStyle
import com.shintopc.cinova.ui.theme.SectionTitleStyle
import com.shintopc.cinova.ui.theme.pageBackground

object TorrentHubSearchPending {
    @Volatile var query: String? = null
    fun take(): String? = query?.takeIf { it.isNotBlank() }.also { query = null }
}

@Composable
fun TorrentHubScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TorrentHubViewModel = viewModel(),
) {
    val context = LocalContext.current
    val palette = LocalMtPalette.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val safeMode by viewModel.safeMode.collectAsStateWithLifecycle()
    val saveSearchHistory by viewModel.saveSearchHistory.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val viewedHistory by viewModel.viewedHistory.collectAsStateWithLifecycle()
    val searchHistory by viewModel.searchHistory.collectAsStateWithLifecycle()
    val torznabConfigs by viewModel.torznabConfigs.collectAsStateWithLifecycle()
    val visibleCategories by viewModel.visibleCategories.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        TorrentHubSearchPending.take()?.let { pendingQuery ->
            viewModel.startSearch(pendingQuery)
        }
    }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    BackHandler {
        when {
            state.selectedTorrent != null -> viewModel.closeDetails()
            state.activeTab != TorrentHubTab.Home -> viewModel.selectTab(TorrentHubTab.Home)
            else -> onBack()
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .pageBackground(),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val selectedTorrent = state.selectedTorrent
            if (selectedTorrent != null) {
                TorrentDetailsOverlay(
                    item = selectedTorrent,
                    detailsState = state.detailsState,
                    isLoading = state.isDetailsLoading,
                    isBookmarked = viewModel.isBookmarked(selectedTorrent),
                    onBack = viewModel::closeDetails,
                    onPlay = { viewModel.playInCinova(context, selectedTorrent) },
                    onPlayMagnet = { magnet -> viewModel.playMagnetDirect(context, selectedTorrent.name, magnet) },
                    onCopyMagnet = { viewModel.copyMagnet(context, selectedTorrent) },
                    onShareMagnet = { viewModel.shareMagnet(context, selectedTorrent) },
                    onOpenExternal = { viewModel.openExternalMagnet(context, selectedTorrent) },
                    onOpenSourcePage = { viewModel.openSourcePage(context, selectedTorrent.detailsPageUrl) },
                    onToggleBookmark = { viewModel.toggleBookmark(selectedTorrent) },
                )
            } else {
                TorrentHubHeader(
                    activeTab = state.activeTab,
                    safeMode = safeMode,
                    onBack = onBack,
                    onSelectTab = viewModel::selectTab,
                )

                when (state.activeTab) {
                    TorrentHubTab.Home -> TorrentHubHomePane(
                        state = state,
                        safeMode = safeMode,
                        visibleCategories = visibleCategories,
                        bookmarks = bookmarks.map { it.toTorrentItem() }.filter { !safeMode || !it.isNSFW },
                        viewed = viewedHistory.map { it.toTorrentItem() }.filter { !safeMode || !it.isNSFW },
                        searchHistory = searchHistory.map { it.query },
                        onQueryChange = viewModel::updateQuery,
                        onSearch = { viewModel.startSearch() },
                        onSelectHistory = { q -> viewModel.startSearch(q) },
                        onRemoveHistory = viewModel::removeSearchQuery,
                        onSelectCategory = { cat ->
                            viewModel.selectCategory(cat)
                            viewModel.selectTab(TorrentHubTab.Browse)
                        },
                        onOpenBrowse = { viewModel.selectTab(TorrentHubTab.Browse) },
                        onOpenBookmarks = { viewModel.selectTab(TorrentHubTab.Bookmarks) },
                        onOpenProviders = { viewModel.selectTab(TorrentHubTab.Providers) },
                        onOpenDetails = viewModel::openDetails,
                        onPlay = { item -> viewModel.playInCinova(context, item) },
                        onCopyMagnet = { item -> viewModel.copyMagnet(context, item) },
                        onShareMagnet = { item -> viewModel.shareMagnet(context, item) },
                        onOpenSourcePage = { url -> viewModel.openSourcePage(context, url) },
                        onToggleBookmark = viewModel::toggleBookmark,
                        isBookmarked = viewModel::isBookmarked,
                    )

                    TorrentHubTab.Search -> TorrentHubSearchPane(
                        state = state,
                        safeMode = safeMode,
                        visibleCategories = visibleCategories,
                        onQueryChange = viewModel::updateQuery,
                        onSearch = { viewModel.startSearch() },
                        onCancelSearch = viewModel::cancelSearch,
                        onSelectCategory = viewModel::selectCategory,
                        onSortChange = viewModel::updateSort,
                        onToggleSortOrder = viewModel::toggleSortOrder,
                        onProviderFilter = viewModel::setProviderFilter,
                        onToggleHideDead = viewModel::toggleHideDeadTorrents,
                        onOpenDetails = viewModel::openDetails,
                        onPlay = { item -> viewModel.playInCinova(context, item) },
                        onCopyMagnet = { item -> viewModel.copyMagnet(context, item) },
                        onShareMagnet = { item -> viewModel.shareMagnet(context, item) },
                        onOpenSourcePage = { url -> viewModel.openSourcePage(context, url) },
                        onToggleBookmark = viewModel::toggleBookmark,
                        isBookmarked = viewModel::isBookmarked,
                    )

                    TorrentHubTab.Browse -> TorrentHubBrowsePane(
                        state = state,
                        safeMode = safeMode,
                        visibleCategories = visibleCategories,
                        onBrowseModeChange = viewModel::loadBrowse,
                        onSelectCategory = viewModel::selectCategory,
                        onSortChange = viewModel::updateSort,
                        onToggleSortOrder = viewModel::toggleSortOrder,
                        onProviderFilter = viewModel::setProviderFilter,
                        onToggleHideDead = viewModel::toggleHideDeadTorrents,
                        onOpenDetails = viewModel::openDetails,
                        onPlay = { item -> viewModel.playInCinova(context, item) },
                        onCopyMagnet = { item -> viewModel.copyMagnet(context, item) },
                        onShareMagnet = { item -> viewModel.shareMagnet(context, item) },
                        onOpenSourcePage = { url -> viewModel.openSourcePage(context, url) },
                        onToggleBookmark = viewModel::toggleBookmark,
                        isBookmarked = viewModel::isBookmarked,
                    )

                    TorrentHubTab.Bookmarks -> BookmarksAndHistoryPane(
                        bookmarks = bookmarks,
                        viewedHistory = viewedHistory,
                        safeMode = safeMode,
                        onOpenDetails = viewModel::openDetails,
                        onPlay = { item -> viewModel.playInCinova(context, item) },
                        onCopyMagnet = { item -> viewModel.copyMagnet(context, item) },
                        onShareMagnet = { item -> viewModel.shareMagnet(context, item) },
                        onOpenSourcePage = { url -> viewModel.openSourcePage(context, url) },
                        onToggleBookmark = viewModel::toggleBookmark,
                        onClearViewedHistory = viewModel::clearViewedHistory,
                        onExportBookmarks = { viewModel.exportBookmarksToClipboard(context) },
                        onImportBookmarks = viewModel::importBookmarksFromJson,
                    )

                    TorrentHubTab.Providers -> ProviderSettingsPane(
                        providers = providers,
                        torznabConfigs = torznabConfigs,
                        safeMode = safeMode,
                        saveSearchHistory = saveSearchHistory,
                        isCheckingAvailability = state.isCheckingAvailability,
                        onToggleSafeMode = viewModel::setSafeMode,
                        onToggleSaveHistory = viewModel::setSaveSearchHistory,
                        onToggleProvider = viewModel::setProviderEnabled,
                        onEnableAllProviders = viewModel::enableAllProviders,
                        onDisableAllProviders = viewModel::disableAllProviders,
                        onCheckAvailability = viewModel::checkProvidersAvailability,
                        onSaveTorznab = viewModel::saveTorznabConfig,
                        onDeleteTorznab = viewModel::deleteTorznabConfig,
                    )
                }
            }
        }
    }
}

@Composable
private fun TorrentHubHeader(
    activeTab: TorrentHubTab,
    safeMode: Boolean,
    onBack: () -> Unit,
    onSelectTab: (TorrentHubTab) -> Unit,
) {
    val palette = LocalMtPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.textPrimary,
                )
            }
            Text(
                text = "Torrent Hub",
                style = PageTitleStyle,
                color = palette.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (safeMode) palette.accent.copy(alpha = 0.16f) else palette.surfaceContainerHigh,
                border = BorderStroke(1.dp, if (safeMode) palette.accent.copy(alpha = 0.5f) else palette.outlineVariant),
                modifier = Modifier.clickable { onSelectTab(TorrentHubTab.Providers) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = if (safeMode) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (safeMode) "Safe" else "All",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                    )
                }
            }
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .focusGroup(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(TorrentHubTab.entries) { tab ->
                val selected = tab == activeTab
                FilterChip(
                    selected = selected,
                    onClick = { onSelectTab(tab) },
                    label = { Text(tab.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.chipSelected,
                        selectedLabelColor = palette.onChipSelected,
                        containerColor = palette.surfaceContainer,
                        labelColor = palette.textSecondary,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TorrentHubHomePane(
    state: TorrentHubUiState,
    safeMode: Boolean,
    visibleCategories: List<TorrentCategory>,
    bookmarks: List<TorrentItem>,
    viewed: List<TorrentItem>,
    searchHistory: List<String>,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelectHistory: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onSelectCategory: (TorrentCategory) -> Unit,
    onOpenBrowse: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenDetails: (TorrentItem) -> Unit,
    onPlay: (TorrentItem) -> Unit,
    onCopyMagnet: (TorrentItem) -> Unit,
    onShareMagnet: (TorrentItem) -> Unit,
    onOpenSourcePage: (String?) -> Unit,
    onToggleBookmark: (TorrentItem) -> Unit,
    isBookmarked: (TorrentItem) -> Boolean,
) {
    val palette = LocalMtPalette.current
    val browsePreview = remember(state.browseResults, safeMode) {
        state.filteredAndSortedBrowseResults(safeMode).take(6)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text("Search torrents across enabled providers...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onSearch,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) {
                    Text("Search")
                }
                OutlinedButton(onClick = onOpenProviders) {
                    Text("Providers & Safe Mode")
                }
            }
        }

        if (searchHistory.isNotEmpty()) {
            item {
                Text("Recent Searches", style = SectionTitleStyle, color = palette.textPrimary)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    searchHistory.take(10).forEach { q ->
                        AssistChip(
                            onClick = { onSelectHistory(q) },
                            label = { Text(q) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Remove",
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onRemoveHistory(q) },
                                )
                            },
                        )
                    }
                }
            }
        }

        item {
            Text("Categories", style = SectionTitleStyle, color = palette.textPrimary)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                visibleCategories.filter { it != TorrentCategory.All }.forEach { cat ->
                    AssistChip(
                        onClick = { onSelectCategory(cat) },
                        label = { Text(cat.label) },
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Latest & Top", style = SectionTitleStyle, color = palette.textPrimary)
                TextButton(onClick = onOpenBrowse) { Text("See all") }
            }
        }

        if (state.isBrowsingLoading && browsePreview.isEmpty()) {
            items(3) { ShimmerTorrentCardPlaceholder() }
        } else if (browsePreview.isEmpty()) {
            item {
                Text(
                    text = "No results yet. Check your enabled providers or try a search.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        } else {
            items(browsePreview, key = { "home_${it.id}" }) { item ->
                TorrentResultCard(
                    item = item,
                    isBookmarked = isBookmarked(item),
                    onOpenDetails = { onOpenDetails(item) },
                    onPlayInCinova = { onPlay(item) },
                    onCopyMagnet = { onCopyMagnet(item) },
                    onShareMagnet = { onShareMagnet(item) },
                    onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                    onToggleBookmark = { onToggleBookmark(item) },
                )
            }
        }

        if (bookmarks.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Bookmarks", style = SectionTitleStyle, color = palette.textPrimary)
                    TextButton(onClick = onOpenBookmarks) { Text("Manage") }
                }
            }
            items(bookmarks.take(3), key = { "home_bm_${it.id}" }) { item ->
                TorrentResultCard(
                    item = item,
                    isBookmarked = true,
                    onOpenDetails = { onOpenDetails(item) },
                    onPlayInCinova = { onPlay(item) },
                    onCopyMagnet = { onCopyMagnet(item) },
                    onShareMagnet = { onShareMagnet(item) },
                    onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                    onToggleBookmark = { onToggleBookmark(item) },
                )
            }
        }

        if (viewed.isNotEmpty()) {
            item {
                Text("Recently Viewed", style = SectionTitleStyle, color = palette.textPrimary)
            }
            items(viewed.take(3), key = { "home_vw_${it.id}" }) { item ->
                TorrentResultCard(
                    item = item,
                    isBookmarked = isBookmarked(item),
                    onOpenDetails = { onOpenDetails(item) },
                    onPlayInCinova = { onPlay(item) },
                    onCopyMagnet = { onCopyMagnet(item) },
                    onShareMagnet = { onShareMagnet(item) },
                    onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                    onToggleBookmark = { onToggleBookmark(item) },
                )
            }
        }
    }
}

@Composable
private fun TorrentHubSearchPane(
    state: TorrentHubUiState,
    safeMode: Boolean,
    visibleCategories: List<TorrentCategory>,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onCancelSearch: () -> Unit,
    onSelectCategory: (TorrentCategory) -> Unit,
    onSortChange: (com.shintopc.cinova.torrenthub.model.SortCriteria) -> Unit,
    onToggleSortOrder: () -> Unit,
    onProviderFilter: (String?) -> Unit,
    onToggleHideDead: () -> Unit,
    onOpenDetails: (TorrentItem) -> Unit,
    onPlay: (TorrentItem) -> Unit,
    onCopyMagnet: (TorrentItem) -> Unit,
    onShareMagnet: (TorrentItem) -> Unit,
    onOpenSourcePage: (String?) -> Unit,
    onToggleBookmark: (TorrentItem) -> Unit,
    isBookmarked: (TorrentItem) -> Boolean,
) {
    val palette = LocalMtPalette.current
    val results = remember(
        state.rawSearchResults,
        state.selectedCategory,
        state.sortOptions,
        state.filterProviderName,
        state.hideDeadTorrents,
        safeMode,
    ) {
        state.filteredAndSortedSearchResults(safeMode)
    }
    val providerNames = remember(state.rawSearchResults) {
        state.rawSearchResults.map { it.providerName }.distinct().sorted()
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = { Text("Search torrents...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            if (state.isSearching) {
                OutlinedButton(onClick = onCancelSearch) { Text("Cancel") }
            } else {
                Button(
                    onClick = onSearch,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) { Text("Go") }
            }
        }

        if (state.isSearching) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = palette.accent,
            )
        }

        CategoryFilterRow(
            categories = visibleCategories,
            selected = state.selectedCategory,
            onSelect = onSelectCategory,
        )

        SortAndFilterBar(
            sortOptions = state.sortOptions,
            onSortChange = onSortChange,
            onToggleOrder = onToggleSortOrder,
            providersInResults = providerNames,
            selectedProvider = state.filterProviderName,
            onProviderSelect = onProviderFilter,
            hideDead = state.hideDeadTorrents,
            onToggleHideDead = onToggleHideDead,
        )

        if (state.totalProviders > 0) {
            var showErrorsDialog by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Providers: ${state.completedProviders}/${state.totalProviders} · Results: ${results.size}" +
                        if (state.duplicatesRemoved > 0) " (${state.duplicatesRemoved} dups hidden)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (state.searchErrors.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFFFF8A80).copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.45f)),
                        modifier = Modifier.clickable { showErrorsDialog = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = Color(0xFFFF8A80),
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "${state.searchErrors.size} failed",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFF8A80),
                            )
                        }
                    }
                }
            }

            if (showErrorsDialog && state.searchErrors.isNotEmpty()) {
                AlertDialog(
                    onDismissRequest = { showErrorsDialog = false },
                    title = { Text("Provider Errors (${state.searchErrors.size})") },
                    text = {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(state.searchErrors) { err ->
                                Column {
                                    Text(
                                        text = err.providerName,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary,
                                    )
                                    Text(
                                        text = err.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFFFF8A80),
                                    )
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showErrorsDialog = false }) { Text("Close") }
                    },
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.isSearching && results.isEmpty()) {
                items(4) { ShimmerTorrentCardPlaceholder() }
            } else if (!state.isSearching && results.isEmpty()) {
                item {
                    Text(
                        text = if (state.query.isBlank()) {
                            "Enter a search query to search enabled providers."
                        } else {
                            "No matching torrents found."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                    )
                }
            } else {
                items(results, key = { it.id }) { item ->
                    TorrentResultCard(
                        item = item,
                        isBookmarked = isBookmarked(item),
                        onOpenDetails = { onOpenDetails(item) },
                        onPlayInCinova = { onPlay(item) },
                        onCopyMagnet = { onCopyMagnet(item) },
                        onShareMagnet = { onShareMagnet(item) },
                        onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                        onToggleBookmark = { onToggleBookmark(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TorrentHubBrowsePane(
    state: TorrentHubUiState,
    safeMode: Boolean,
    visibleCategories: List<TorrentCategory>,
    onBrowseModeChange: (BrowseMode) -> Unit,
    onSelectCategory: (TorrentCategory) -> Unit,
    onSortChange: (com.shintopc.cinova.torrenthub.model.SortCriteria) -> Unit,
    onToggleSortOrder: () -> Unit,
    onProviderFilter: (String?) -> Unit,
    onToggleHideDead: () -> Unit,
    onOpenDetails: (TorrentItem) -> Unit,
    onPlay: (TorrentItem) -> Unit,
    onCopyMagnet: (TorrentItem) -> Unit,
    onShareMagnet: (TorrentItem) -> Unit,
    onOpenSourcePage: (String?) -> Unit,
    onToggleBookmark: (TorrentItem) -> Unit,
    isBookmarked: (TorrentItem) -> Boolean,
) {
    val palette = LocalMtPalette.current
    val results = remember(
        state.browseResults,
        state.selectedCategory,
        state.sortOptions,
        state.filterProviderName,
        state.hideDeadTorrents,
        safeMode,
    ) {
        state.filteredAndSortedBrowseResults(safeMode)
    }
    val providerNames = remember(state.browseResults) {
        state.browseResults.map { it.providerName }.distinct().sorted()
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BrowseMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.browseMode == mode,
                    onClick = { onBrowseModeChange(mode) },
                    label = { Text(mode.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = palette.chipSelected,
                        selectedLabelColor = palette.onChipSelected,
                        containerColor = palette.surfaceContainer,
                        labelColor = palette.textSecondary,
                    ),
                )
            }
        }

        CategoryFilterRow(
            categories = visibleCategories,
            selected = state.selectedCategory,
            onSelect = onSelectCategory,
        )

        SortAndFilterBar(
            sortOptions = state.sortOptions,
            onSortChange = onSortChange,
            onToggleOrder = onToggleSortOrder,
            providersInResults = providerNames,
            selectedProvider = state.filterProviderName,
            onProviderSelect = onProviderFilter,
            hideDead = state.hideDeadTorrents,
            onToggleHideDead = onToggleHideDead,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.isBrowsingLoading && results.isEmpty()) {
                items(4) { ShimmerTorrentCardPlaceholder() }
            } else if (results.isEmpty()) {
                item {
                    Text(
                        text = "No browse results available for the selected category.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                    )
                }
            } else {
                items(results, key = { "br_${it.id}" }) { item ->
                    TorrentResultCard(
                        item = item,
                        isBookmarked = isBookmarked(item),
                        onOpenDetails = { onOpenDetails(item) },
                        onPlayInCinova = { onPlay(item) },
                        onCopyMagnet = { onCopyMagnet(item) },
                        onShareMagnet = { onShareMagnet(item) },
                        onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                        onToggleBookmark = { onToggleBookmark(item) },
                    )
                }
            }
        }
    }
}
