/*
 * CINOVA TorrentHub — Standalone ViewModel & State Management.
 */
package com.shintopc.cinova.torrenthub.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shintopc.cinova.stream.IncomingMedia
import com.shintopc.cinova.stream.StreamRequest
import com.shintopc.cinova.torrenthub.domain.TorrentHubModule
import com.shintopc.cinova.torrenthub.model.GetTorrentDetailsResponse
import com.shintopc.cinova.torrenthub.model.SearchHistoryEntry
import com.shintopc.cinova.torrenthub.model.SearchProviderError
import com.shintopc.cinova.torrenthub.model.SearchProviderInfo
import com.shintopc.cinova.torrenthub.model.SortCriteria
import com.shintopc.cinova.torrenthub.model.SortOptions
import com.shintopc.cinova.torrenthub.model.SortOrder
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.model.TorznabConfig
import com.shintopc.cinova.torrenthub.util.createSortComparator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class TorrentHubTab(val label: String) {
    Home("Home"),
    Search("Search"),
    Browse("Browse"),
    Bookmarks("Saved"),
    Providers("Providers"),
}

enum class BrowseMode(val label: String) {
    Latest("Latest"),
    Top("Top"),
}

data class TorrentHubUiState(
    val activeTab: TorrentHubTab = TorrentHubTab.Home,
    val query: String = "",
    val selectedCategory: TorrentCategory = TorrentCategory.All,
    val sortOptions: SortOptions = SortOptions(),
    val filterProviderName: String? = null,
    val hideDeadTorrents: Boolean = false,
    val isSearching: Boolean = false,
    val rawSearchResults: List<TorrentItem> = emptyList(),
    val searchErrors: List<SearchProviderError> = emptyList(),
    val completedProviders: Int = 0,
    val totalProviders: Int = 0,
    val duplicatesRemoved: Int = 0,
    val browseMode: BrowseMode = BrowseMode.Latest,
    val isBrowsingLoading: Boolean = false,
    val browseResults: List<TorrentItem> = emptyList(),
    val selectedTorrent: TorrentItem? = null,
    val detailsState: GetTorrentDetailsResponse? = null,
    val isDetailsLoading: Boolean = false,
    val isCheckingAvailability: Boolean = false,
    val statusMessage: String? = null,
) {
    fun filteredAndSortedSearchResults(safeMode: Boolean): List<TorrentItem> =
        applyFiltersAndSort(rawSearchResults, safeMode)

    fun filteredAndSortedBrowseResults(safeMode: Boolean): List<TorrentItem> =
        applyFiltersAndSort(browseResults, safeMode)

    private fun applyFiltersAndSort(items: List<TorrentItem>, safeMode: Boolean): List<TorrentItem> {
        return items
            .asSequence()
            .filter { !safeMode || !it.isNSFW }
            .filter { filterProviderName == null || it.providerName == filterProviderName }
            .filter { selectedCategory == TorrentCategory.All || it.category == null || it.category == selectedCategory }
            .filter { !hideDeadTorrents || !it.isDead }
            .sortedWith(createSortComparator(sortOptions.criteria, sortOptions.order))
            .toList()
    }
}

class TorrentHubViewModel(application: Application) : AndroidViewModel(application) {
    init {
        TorrentHubModule.ensureInitialized(application)
    }

    private val settings = TorrentHubModule.settings
    private val repository = TorrentHubModule.repository
    private val registry = TorrentHubModule.registry
    private val searchManager = TorrentHubModule.searchManager

    private val _uiState = MutableStateFlow(
        TorrentHubUiState(sortOptions = settings.defaultSort.value),
    )
    val uiState: StateFlow<TorrentHubUiState> = _uiState.asStateFlow()

    val safeMode: StateFlow<Boolean> = settings.safeMode
    val saveSearchHistory: StateFlow<Boolean> = settings.saveSearchHistory
    val maxResults: StateFlow<Int> = settings.maxResults

    val providers: StateFlow<List<SearchProviderInfo>> = registry.observeProviderInfos()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookmarks = repository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val viewedHistory = repository.viewedTorrents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchHistory: StateFlow<List<SearchHistoryEntry>> = repository.searchHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val torznabConfigs: StateFlow<List<TorznabConfig>> = repository.torznabConfigs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val visibleCategories: StateFlow<List<TorrentCategory>> = combine(safeMode) { (safe) ->
        TorrentCategory.visibleCategories(safe)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TorrentCategory.visibleCategories(true))

    private var searchJob: Job? = null
    private var browseJob: Job? = null

    init {
        loadBrowse(BrowseMode.Latest)
    }

    fun selectTab(tab: TorrentHubTab) {
        _uiState.update { it.copy(activeTab = tab, selectedTorrent = null) }
    }

    fun updateQuery(query: String) {
        _uiState.update { it.copy(query = query) }
    }

    fun selectCategory(category: TorrentCategory) {
        if (safeMode.value && category.isNSFW) return
        _uiState.update { it.copy(selectedCategory = category) }
        if (_uiState.value.activeTab == TorrentHubTab.Browse) {
            loadBrowse(_uiState.value.browseMode)
        }
    }

    fun updateSort(criteria: SortCriteria, order: SortOrder = _uiState.value.sortOptions.order) {
        val opts = SortOptions(criteria, order)
        _uiState.update { it.copy(sortOptions = opts) }
    }

    fun toggleSortOrder() {
        val current = _uiState.value.sortOptions
        val next = if (current.order == SortOrder.Descending) SortOrder.Ascending else SortOrder.Descending
        _uiState.update { it.copy(sortOptions = current.copy(order = next)) }
    }

    fun setProviderFilter(providerName: String?) {
        _uiState.update { it.copy(filterProviderName = providerName) }
    }

    fun toggleHideDeadTorrents() {
        _uiState.update { it.copy(hideDeadTorrents = !it.hideDeadTorrents) }
    }

    fun startSearch(overrideQuery: String? = null) {
        val q = (overrideQuery ?: _uiState.value.query).trim()
        if (q.isBlank()) {
            showMessage("Enter a search query first")
            return
        }
        if (settings.saveSearchHistory.value) {
            repository.recordSearchQuery(q)
        }

        searchJob?.cancel()
        _uiState.update {
            it.copy(
                activeTab = TorrentHubTab.Search,
                query = q,
                isSearching = true,
                rawSearchResults = emptyList(),
                searchErrors = emptyList(),
                completedProviders = 0,
                totalProviders = 0,
                duplicatesRemoved = 0,
                filterProviderName = null,
            )
        }

        val cat = _uiState.value.selectedCategory
        searchJob = viewModelScope.launch {
            try {
                searchManager.searchTorrents(q, cat).collect { results ->
                    _uiState.update {
                        it.copy(
                            rawSearchResults = results.torrents,
                            searchErrors = results.errors,
                            completedProviders = results.completedProviders,
                            totalProviders = results.totalProviders,
                            duplicatesRemoved = results.duplicatesRemoved,
                        )
                    }
                }
            } finally {
                _uiState.update { it.copy(isSearching = false) }
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        _uiState.update { it.copy(isSearching = false) }
    }

    fun loadBrowse(mode: BrowseMode) {
        browseJob?.cancel()
        _uiState.update {
            it.copy(
                browseMode = mode,
                isBrowsingLoading = true,
                browseResults = emptyList(),
            )
        }
        val cat = _uiState.value.selectedCategory
        browseJob = viewModelScope.launch {
            try {
                val flow = if (mode == BrowseMode.Latest) {
                    searchManager.getLatestTorrents(cat)
                } else {
                    searchManager.getTopTorrents(cat)
                }
                flow.collect { items ->
                    _uiState.update { it.copy(browseResults = items) }
                }
            } finally {
                _uiState.update { it.copy(isBrowsingLoading = false) }
            }
        }
    }

    fun openDetails(item: TorrentItem) {
        repository.recordViewed(item)
        _uiState.update {
            it.copy(
                selectedTorrent = item,
                detailsState = null,
                isDetailsLoading = true,
            )
        }
        viewModelScope.launch {
            val response = searchManager.getTorrentDetails(
                detailsPageUrl = item.detailsPageUrl.orEmpty(),
                providerName = item.providerName,
            )
            _uiState.update {
                it.copy(
                    detailsState = response,
                    isDetailsLoading = false,
                )
            }
        }
    }

    fun closeDetails() {
        _uiState.update { it.copy(selectedTorrent = null, detailsState = null, isDetailsLoading = false) }
    }

    fun toggleBookmark(item: TorrentItem) {
        val added = repository.toggleBookmark(item)
        showMessage(if (added) "Bookmarked" else "Removed from bookmarks")
    }

    fun isBookmarked(item: TorrentItem): Boolean = repository.isBookmarked(item)

    fun removeBookmark(id: String) = repository.removeBookmark(id)

    fun clearViewedHistory() {
        repository.clearViewedHistory()
        showMessage("Viewed history cleared")
    }

    fun removeSearchQuery(query: String) = repository.removeSearchQuery(query)

    fun clearSearchHistory() {
        repository.clearSearchHistory()
        showMessage("Search history cleared")
    }

    fun exportBookmarksToClipboard(context: Context) {
        val json = repository.exportBookmarksJson()
        copyToClipboard(context, "CINOVA TorrentHub Bookmarks", json)
        showMessage("Bookmarks JSON copied to clipboard")
    }

    fun importBookmarksFromJson(rawJson: String) {
        runCatching {
            val count = repository.importBookmarksJson(rawJson)
            showMessage("Imported $count bookmark(s)")
        }.onFailure {
            showMessage("Invalid bookmarks JSON")
        }
    }

    fun setSafeMode(enabled: Boolean) {
        settings.setSafeMode(enabled)
        if (enabled && _uiState.value.selectedCategory.isNSFW) {
            _uiState.update { it.copy(selectedCategory = TorrentCategory.All) }
        }
        showMessage(if (enabled) "Safe Mode enabled" else "Safe Mode disabled")
    }

    fun setSaveSearchHistory(enabled: Boolean) = settings.setSaveSearchHistory(enabled)
    fun setMaxResults(limit: Int) = settings.setMaxResults(limit)
    fun setProviderEnabled(id: String, enabled: Boolean) = settings.setProviderEnabled(id, enabled)

    fun enableAllProviders() {
        val safe = safeMode.value
        val allowedIds = registry.getAllProviders()
            .filter { !safe || it.safety == com.shintopc.cinova.torrenthub.model.SearchProviderSafety.Safe }
            .map { it.id }
            .toSet()
        settings.setProvidersEnabled(allowedIds)
        showMessage(
            if (safe) {
                "Enabled all ${allowedIds.size} Safe Mode providers"
            } else {
                "Enabled all ${allowedIds.size} providers"
            },
        )
    }

    fun disableAllProviders() {
        settings.setProvidersEnabled(emptySet())
        showMessage("All providers disabled")
    }

    fun saveTorznabConfig(name: String, url: String, apiKey: String, existingId: String? = null) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        val trimmedKey = apiKey.trim()
        if (trimmedName.isBlank() || trimmedUrl.isBlank() || trimmedKey.isBlank()) {
            showMessage("Name, URL, and API key are required")
            return
        }
        val id = existingId ?: "torznab_${UUID.randomUUID().toString().take(8)}"
        repository.upsertTorznabConfig(
            TorznabConfig(
                id = id,
                name = trimmedName,
                url = trimmedUrl,
                apiKey = trimmedKey,
            ),
        )
        settings.setProviderEnabled(id, true)
        showMessage("Torznab provider saved")
    }

    fun deleteTorznabConfig(id: String) {
        settings.setProviderEnabled(id, false)
        repository.deleteTorznabConfig(id)
        showMessage("Torznab provider removed")
    }

    fun checkProvidersAvailability() {
        if (_uiState.value.isCheckingAvailability) return
        _uiState.update { it.copy(isCheckingAvailability = true) }
        viewModelScope.launch {
            try {
                registry.checkAvailability()
                showMessage("Provider availability updated")
            } finally {
                _uiState.update { it.copy(isCheckingAvailability = false) }
            }
        }
    }

    fun playInCinova(context: Context, item: TorrentItem) {
        repository.recordViewed(item)
        viewModelScope.launch {
            val result = searchManager.resolveMagnetUri(item)
            result.onSuccess { link ->
                IncomingMedia.open(
                    context = context,
                    request = StreamRequest(
                        url = link,
                        headers = emptyMap(),
                        title = item.name,
                    ),
                )
            }.onFailure { err ->
                showMessage(err.message ?: "Unable to play this torrent source")
            }
        }
    }

    fun playMagnetDirect(context: Context, title: String, magnetUri: String) {
        if (magnetUri.isBlank()) {
            showMessage("No magnet link available")
            return
        }
        IncomingMedia.open(
            context = context,
            request = StreamRequest(
                url = magnetUri,
                headers = emptyMap(),
                title = title,
            ),
        )
    }

    fun copyMagnet(context: Context, item: TorrentItem) {
        viewModelScope.launch {
            searchManager.resolveMagnetUri(item)
                .onSuccess { magnet ->
                    copyToClipboard(context, item.name, magnet)
                    showMessage("Magnet link copied")
                }
                .onFailure {
                    showMessage(it.message ?: "Magnet link unavailable")
                }
        }
    }

    fun shareMagnet(context: Context, item: TorrentItem) {
        viewModelScope.launch {
            searchManager.resolveMagnetUri(item)
                .onSuccess { magnet ->
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, item.name)
                        putExtra(Intent.EXTRA_TEXT, magnet)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Magnet"))
                }
                .onFailure {
                    showMessage(it.message ?: "Magnet link unavailable")
                }
        }
    }

    fun openExternalMagnet(context: Context, item: TorrentItem) {
        viewModelScope.launch {
            searchManager.resolveMagnetUri(item)
                .onSuccess { magnet ->
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(magnet))
                        context.startActivity(intent)
                    }.onFailure {
                        showMessage("No compatible external torrent client found")
                    }
                }
                .onFailure {
                    showMessage(it.message ?: "Magnet link unavailable")
                }
        }
    }

    fun openSourcePage(context: Context, url: String?) {
        if (url.isNullOrBlank()) {
            showMessage("Source page URL unavailable")
            return
        }
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            showMessage("Unable to open source page")
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    private fun showMessage(msg: String) {
        _uiState.update { it.copy(statusMessage = msg) }
    }

    private fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
