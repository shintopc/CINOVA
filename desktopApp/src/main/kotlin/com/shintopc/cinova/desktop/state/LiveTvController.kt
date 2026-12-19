package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.stream.IPTVChannel
import com.shintopc.cinova.stream.IPTVGroup
import com.shintopc.cinova.stream.IPTVPlaylist
import com.shintopc.cinova.stream.IptvPlaylistStore
import com.shintopc.cinova.stream.LiveChannelFeed
import com.shintopc.cinova.stream.LiveFind
import com.shintopc.cinova.stream.PlaylistLoadResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * State & controller for the Windows Desktop Live TV screen backed by [IptvPlaylistStore].
 * Keeps all network and disk I/O off the Compose UI thread.
 */
@Stable
class LiveTvController(
    private val storeProvider: () -> IptvPlaylistStore?,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isEnabledProvider: () -> Boolean = { true },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    var playlists by mutableStateOf<List<IPTVPlaylist>>(emptyList())
        private set

    var selectedPlaylistId by mutableStateOf<String?>(null)
        private set

    var selectedGroup by mutableStateOf<String?>(null)
        private set

    var selectedLanguage by mutableStateOf<String?>(null)
        private set

    var favouritesOnly by mutableStateOf(false)
        private set

    var searchQuery by mutableStateOf("")
        private set

    var favouriteIds by mutableStateOf<Set<String>>(emptySet())
        private set

    var isLoading by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    var selectedChannel by mutableStateOf<IPTVChannel?>(null)
        private set

    val activePlaylists: List<IPTVPlaylist>
        get() {
            val id = selectedPlaylistId
            return if (id == null) playlists.filter { it.enabled } else playlists.filter { it.id == id }
        }

    private val scopedChannels: List<IPTVChannel>
        get() {
            val seen = HashSet<String>()
            val out = ArrayList<IPTVChannel>()
            for (playlist in activePlaylists) {
                for (ch in playlist.channels) {
                    if (seen.add(ch.streamUrl)) {
                        out += ch
                    }
                }
            }
            return out
        }

    val availableGroups: List<IPTVGroup>
        get() = IPTVPlaylist.buildGroups(scopedChannels)

    val availableLanguages: List<Pair<String, Int>>
        get() {
            val counts = LinkedHashMap<String, Int>()
            val display = LinkedHashMap<String, String>()
            for (ch in scopedChannels) {
                val lang = ch.language?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val key = lang.lowercase()
                display.putIfAbsent(key, lang)
                counts[key] = (counts[key] ?: 0) + 1
            }
            return display.keys
                .sortedByDescending { counts[it] ?: 0 }
                .map { display.getValue(it) to (counts[it] ?: 0) }
        }

    val filteredChannels: List<IPTVChannel>
        get() {
            val q = LiveFind.words(searchQuery)
            val group = selectedGroup
            val lang = selectedLanguage
            val favs = favouriteIds
            return scopedChannels.filter { ch ->
                val matchesFav = !favouritesOnly || ch.id in favs
                val matchesGroup = group == null ||
                    ch.group.equals(group, ignoreCase = true) ||
                    ch.groups.any { it.equals(group, ignoreCase = true) }
                val matchesLang = lang == null || ch.language?.equals(lang, ignoreCase = true) == true
                val matchesQuery = q.isEmpty() || run {
                    val hay = LiveFind.fold("${ch.name} ${ch.group} ${ch.language.orEmpty()} ${ch.country.orEmpty()}")
                    q.all { it in hay }
                }
                matchesFav && matchesGroup && matchesLang && matchesQuery
            }
        }

    fun clearLoaded() {
        playlists = emptyList()
        selectedChannel = null
        statusMessage = null
    }

    suspend fun loadInitial() {
        if (!isEnabledProvider()) {
            clearLoaded()
            errorMessage = "IPTV / Live TV is disabled. Enable it in Settings → Developer Options."
            return
        }
        val store = storeProvider() ?: return
        isLoading = true
        errorMessage = null
        try {
            playlists = store.loadAll()
            favouriteIds = store.getFavouriteChannelIds()
            val savedId = store.getSelectedPlaylistId()
            selectedPlaylistId = savedId?.takeIf { id -> playlists.any { it.id == id } }
        } catch (t: Throwable) {
            errorMessage = t.message ?: "Failed to load saved playlists"
        } finally {
            isLoading = false
        }
    }

    fun launchInitialLoad() {
        scope.launch { loadInitial() }
    }

    suspend fun addRemotePlaylist(url: String, name: String? = null): PlaylistLoadResult? {
        if (!isEnabledProvider()) {
            errorMessage = "IPTV / Live TV is disabled. Enable it in Settings → Developer Options."
            return null
        }
        val store = storeProvider() ?: return null
        isLoading = true
        errorMessage = null
        statusMessage = null
        return try {
            val result = store.addRemotePlaylist(url, name)
            handleLoadResult(store, result, selectNewPlaylist = true)
            result
        } finally {
            isLoading = false
        }
    }

    fun launchAddRemotePlaylist(url: String, name: String? = null, onResult: (PlaylistLoadResult) -> Unit = {}) {
        scope.launch {
            val res = addRemotePlaylist(url, name)
            if (res != null) onResult(res)
        }
    }

    suspend fun addLocalPlaylist(path: String, name: String? = null): PlaylistLoadResult? {
        val store = storeProvider() ?: return null
        isLoading = true
        errorMessage = null
        statusMessage = null
        return try {
            val result = store.addLocalPlaylist(path, name)
            handleLoadResult(store, result, selectNewPlaylist = true)
            result
        } finally {
            isLoading = false
        }
    }

    fun launchAddLocalPlaylist(path: String, name: String? = null, onResult: (PlaylistLoadResult) -> Unit = {}) {
        scope.launch {
            val res = addLocalPlaylist(path, name)
            if (res != null) onResult(res)
        }
    }

    suspend fun refresh() {
        if (!isEnabledProvider()) {
            errorMessage = "IPTV / Live TV is disabled. Enable it in Settings → Developer Options."
            return
        }
        val store = storeProvider() ?: return
        val targets = selectedPlaylistId?.let { listOf(it) } ?: playlists.filter { it.enabled }.map { it.id }
        if (targets.isEmpty()) return
        isLoading = true
        errorMessage = null
        statusMessage = null
        try {
            var refreshedCount = 0
            var firstError: String? = null
            for (id in targets) {
                when (val res = store.refreshPlaylist(id)) {
                    is PlaylistLoadResult.Success -> refreshedCount++
                    is PlaylistLoadResult.Failure -> if (firstError == null) firstError = res.error.message
                }
            }
            playlists = store.getPlaylists()
            if (firstError != null && refreshedCount == 0) {
                errorMessage = firstError
            } else if (firstError != null) {
                statusMessage = "Refreshed $refreshedCount playlist(s); 1 failed: $firstError"
            } else {
                statusMessage = "Refreshed $refreshedCount playlist(s)"
            }
        } finally {
            isLoading = false
        }
    }

    fun launchRefresh() {
        scope.launch { refresh() }
    }

    suspend fun removePlaylist(playlistId: String) {
        val store = storeProvider() ?: return
        isLoading = true
        try {
            store.removePlaylist(playlistId)
            playlists = store.getPlaylists()
            if (selectedPlaylistId == playlistId) {
                selectedPlaylistId = null
                selectedGroup = null
                selectedLanguage = null
            }
            if (selectedChannel != null && scopedChannels.none { it.id == selectedChannel?.id }) {
                selectedChannel = null
            }
        } finally {
            isLoading = false
        }
    }

    fun launchRemovePlaylist(playlistId: String) {
        scope.launch { removePlaylist(playlistId) }
    }

    fun selectPlaylist(playlistId: String?) {
        selectedPlaylistId = playlistId
        selectedGroup = null
        selectedLanguage = null
        storeProvider()?.setSelectedPlaylistId(playlistId)
    }

    fun selectGroup(group: String?) {
        selectedGroup = group
    }

    fun selectLanguage(language: String?) {
        selectedLanguage = language
    }

    fun toggleFavouritesOnly() {
        favouritesOnly = !favouritesOnly
    }

    fun updateSearch(query: String) {
        searchQuery = query
    }

    fun clearFilters() {
        selectedGroup = null
        selectedLanguage = null
        favouritesOnly = false
        searchQuery = ""
    }

    fun toggleFavourite(channel: IPTVChannel) {
        val store = storeProvider() ?: return
        favouriteIds = store.toggleFavourite(channel.id)
    }

    fun selectChannel(channel: IPTVChannel?) {
        selectedChannel = channel
    }

    fun dismissError() {
        errorMessage = null
    }

    fun dismissStatus() {
        statusMessage = null
    }

    private suspend fun handleLoadResult(
        store: IptvPlaylistStore,
        result: PlaylistLoadResult,
        selectNewPlaylist: Boolean,
    ) {
        playlists = store.getPlaylists()
        when (result) {
            is PlaylistLoadResult.Success -> {
                if (selectNewPlaylist) {
                    selectedPlaylistId = result.playlist.id
                    store.setSelectedPlaylistId(result.playlist.id)
                    selectedGroup = null
                    selectedLanguage = null
                }
                statusMessage = if (result.warnings.isNotEmpty()) {
                    "Loaded ${result.playlist.name} (${result.playlist.channelCount} channels). ${result.warnings.joinToString("; ")}"
                } else {
                    "Loaded ${result.playlist.name} (${result.playlist.channelCount} channels)"
                }
            }
            is PlaylistLoadResult.Failure -> {
                errorMessage = result.error.message
            }
        }
    }
}
