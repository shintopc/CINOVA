/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 *
 * Persisted via CINOVA's SafeJsonFile (atomic JSON storage in filesDir).
 */
package com.shintopc.cinova.torrenthub.data

import android.content.Context
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.torrenthub.model.BookmarkedTorrent
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchHistoryEntry
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.model.TorznabConfig
import com.shintopc.cinova.torrenthub.model.ViewedTorrentEntry
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class TorrentHubRepository(context: Context) {
    private val baseDir = File(context.applicationContext.filesDir, "torrent_hub")
    private val bookmarksFile = File(baseDir, "bookmarks.json")
    private val viewedFile = File(baseDir, "viewed.json")
    private val historyFile = File(baseDir, "search_history.json")
    private val torznabFile = File(baseDir, "torznab_configs.json")

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val lock = Any()

    private val _bookmarks = MutableStateFlow(loadList<BookmarkedTorrent>(bookmarksFile))
    val bookmarks: StateFlow<List<BookmarkedTorrent>> = _bookmarks.asStateFlow()

    private val _viewedTorrents = MutableStateFlow(loadList<ViewedTorrentEntry>(viewedFile))
    val viewedTorrents: StateFlow<List<ViewedTorrentEntry>> = _viewedTorrents.asStateFlow()

    private val _searchHistory = MutableStateFlow(loadList<SearchHistoryEntry>(historyFile))
    val searchHistory: StateFlow<List<SearchHistoryEntry>> = _searchHistory.asStateFlow()

    private val _torznabConfigs = MutableStateFlow(loadList<TorznabConfig>(torznabFile))
    val torznabConfigs: StateFlow<List<TorznabConfig>> = _torznabConfigs.asStateFlow()

    fun isBookmarked(item: TorrentItem): Boolean {
        val hash = TorrentUtils.extractInfoHashOrNull(item.availableMagnetOrNull())
        return _bookmarks.value.any {
            it.id == item.id || (hash != null && it.infoHash.equals(hash, ignoreCase = true))
        }
    }

    fun toggleBookmark(item: TorrentItem): Boolean = synchronized(lock) {
        val hash = TorrentUtils.extractInfoHashOrNull(item.availableMagnetOrNull()).orEmpty()
        val existing = _bookmarks.value.firstOrNull {
            it.id == item.id || (hash.isNotBlank() && it.infoHash.equals(hash, ignoreCase = true))
        }
        val updated = if (existing != null) {
            _bookmarks.value.filterNot { it.id == existing.id }
        } else {
            val entry = BookmarkedTorrent(
                id = item.id,
                infoHash = hash,
                name = item.name,
                size = item.size,
                seeders = item.seeders?.toLong(),
                peers = item.peers?.toLong(),
                providerId = item.providerId,
                providerName = item.providerName,
                uploadDateEpochMs = item.uploadDate?.toEpochMilli(),
                category = item.category,
                detailsPageUrl = item.detailsPageUrl,
                magnetUri = (item.magnetUri as? MagnetUriState.Available)?.value,
                fileDownloadLink = item.fileDownloadLink,
            )
            listOf(entry) + _bookmarks.value
        }
        _bookmarks.value = updated
        saveList(bookmarksFile, updated)
        existing == null
    }

    fun removeBookmark(id: String) = synchronized(lock) {
        val updated = _bookmarks.value.filterNot { it.id == id }
        _bookmarks.value = updated
        saveList(bookmarksFile, updated)
    }

    fun clearBookmarks() = synchronized(lock) {
        _bookmarks.value = emptyList()
        saveList(bookmarksFile, emptyList<BookmarkedTorrent>())
    }

    fun exportBookmarksJson(): String = json.encodeToString(_bookmarks.value)

    fun importBookmarksJson(rawJson: String): Int = synchronized(lock) {
        val imported = json.decodeFromString<List<BookmarkedTorrent>>(rawJson)
        val existingIds = _bookmarks.value.map { it.id }.toMutableSet()
        val existingHashes = _bookmarks.value.mapNotNull { it.infoHash.takeIf(String::isNotBlank)?.lowercase() }.toMutableSet()
        val additions = imported.filter { b ->
            val h = b.infoHash.lowercase()
            b.id !in existingIds && (h.isBlank() || h !in existingHashes)
        }
        if (additions.isNotEmpty()) {
            val merged = additions + _bookmarks.value
            _bookmarks.value = merged
            saveList(bookmarksFile, merged)
        }
        additions.size
    }

    fun recordViewed(item: TorrentItem) = synchronized(lock) {
        val hash = TorrentUtils.extractInfoHashOrNull(item.availableMagnetOrNull()).orEmpty()
        val entry = ViewedTorrentEntry(
            id = item.id,
            infoHash = hash,
            name = item.name,
            size = item.size,
            seeders = item.seeders?.toLong(),
            peers = item.peers?.toLong(),
            providerId = item.providerId,
            providerName = item.providerName,
            uploadDateEpochMs = item.uploadDate?.toEpochMilli(),
            category = item.category,
            detailsPageUrl = item.detailsPageUrl,
            magnetUri = (item.magnetUri as? MagnetUriState.Available)?.value,
            fileDownloadLink = item.fileDownloadLink,
            viewedAtEpochMs = System.currentTimeMillis(),
        )
        val filtered = _viewedTorrents.value.filterNot {
            it.id == item.id || (hash.isNotBlank() && it.infoHash.equals(hash, ignoreCase = true))
        }
        val updated = (listOf(entry) + filtered).take(MAX_VIEWED_ITEMS)
        _viewedTorrents.value = updated
        saveList(viewedFile, updated)
    }

    fun clearViewedHistory() = synchronized(lock) {
        _viewedTorrents.value = emptyList()
        saveList(viewedFile, emptyList<ViewedTorrentEntry>())
    }

    fun recordSearchQuery(query: String) {
        synchronized(lock) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) return
            val filtered = _searchHistory.value.filterNot { it.query.equals(trimmed, ignoreCase = true) }
            val updated = (listOf(SearchHistoryEntry(trimmed)) + filtered).take(MAX_HISTORY_ITEMS)
            _searchHistory.value = updated
            saveList(historyFile, updated)
        }
    }

    fun removeSearchQuery(query: String) = synchronized(lock) {
        val updated = _searchHistory.value.filterNot { it.query.equals(query, ignoreCase = true) }
        _searchHistory.value = updated
        saveList(historyFile, updated)
    }

    fun clearSearchHistory() = synchronized(lock) {
        _searchHistory.value = emptyList()
        saveList(historyFile, emptyList<SearchHistoryEntry>())
    }

    fun upsertTorznabConfig(config: TorznabConfig) = synchronized(lock) {
        val updated = _torznabConfigs.value.filterNot { it.id == config.id } + config
        _torznabConfigs.value = updated
        saveList(torznabFile, updated)
    }

    fun deleteTorznabConfig(id: String) = synchronized(lock) {
        val updated = _torznabConfigs.value.filterNot { it.id == id }
        _torznabConfigs.value = updated
        saveList(torznabFile, updated)
    }

    private inline fun <reified T> loadList(file: File): List<T> {
        val res = SafeJsonFile.read(file) { text -> json.decodeFromString<List<T>>(text) }
        return res.value ?: emptyList()
    }

    private inline fun <reified T> saveList(file: File, items: List<T>) {
        runCatching {
            SafeJsonFile.write(file, json.encodeToString(items))
        }
    }

    companion object {
        private const val MAX_VIEWED_ITEMS = 60
        private const val MAX_HISTORY_ITEMS = 40
    }
}
