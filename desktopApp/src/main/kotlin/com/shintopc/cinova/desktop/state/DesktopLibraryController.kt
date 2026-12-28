package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import java.io.File

/**
 * Persistent Watchlist and Continue Watching controller backed directly by `:shared-core`'s
 * [OnlineBookmarksStore] (`online_bookmarks.json`) and [OnlineHistoryStore] (`online_history.json`).
 */
@Stable
class DesktopLibraryController(
    private val bookmarksProvider: () -> OnlineBookmarksStore = { DesktopStorage.bookmarks },
    private val historyProvider: () -> OnlineHistoryStore = { DesktopStorage.history },
    private val bookmarksFileProvider: () -> File? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.profiles.file(DesktopStorage.paths, OnlineBookmarksStore.FILE_NAME) else null
    },
    private val historyFileProvider: () -> File? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.profiles.file(DesktopStorage.paths, OnlineHistoryStore.FILE_NAME) else null
    },
    private val throttleMs: Long = 5_000L,
) {
    var watchlist by mutableStateOf<List<OnlineBookmarksStore.Bookmark>>(emptyList())
        private set

    var continueWatching by mutableStateOf<List<OnlineHistoryStore.Entry>>(emptyList())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    @Volatile
    private var lastWriteMs = 0L

    fun refresh() {
        val bFile = bookmarksFileProvider()
        if (bFile != null) {
            val store = bookmarksProvider()
            store.ensureLoaded(bFile)
            watchlist = store.items.value.filter { it.listed }.sortedByDescending { it.addedAt }
        }
        val hFile = historyFileProvider()
        if (hFile != null) {
            val store = historyProvider()
            store.ensureLoaded(hFile)
            continueWatching = store.entries.value.sortedByDescending { it.updatedAt }
        }
    }

    fun apiAndUrlFor(item: DesktopMediaItem): Pair<String, String> {
        val api = when {
            item.id.startsWith("tmdb:") -> "tmdb" // Preserve compatibility with existing legacy bookmarks
            item.ecosystem != null -> item.ecosystem.name.lowercase()
            else -> "cinova"
        }
        val kind = if (item.category.equals("Series", ignoreCase = true) || item.badge.equals("TV", ignoreCase = true)) "tv" else "movie"
        val url = if (item.id.contains(":$kind:") || item.id.startsWith("cinova:")) item.id else "${item.id}:$kind"
        return api to url
    }

    fun isInWatchlist(item: DesktopMediaItem): Boolean {
        val (api, url) = apiAndUrlFor(item)
        return watchlist.any { it.api == api && it.url == url }
    }

    fun toggleWatchlist(item: DesktopMediaItem): Boolean {
        val file = bookmarksFileProvider() ?: run {
            statusMessage = "Storage is not initialized."
            return false
        }
        val (api, url) = apiAndUrlFor(item)
        val store = bookmarksProvider()
        store.ensureLoaded(file)
        val wasSaved = store.isSaved(api, url)
        store.toggle(
            targetFile = file,
            api = api,
            url = url,
            name = item.title,
            posterUrl = item.posterUrl,
            posterHeaders = emptyMap(),
            type = if (item.category.equals("Series", ignoreCase = true)) "TvSeries" else "Movie",
        )
        refresh()
        statusMessage = if (wasSaved) "Removed \"${item.title}\" from Watchlist." else "Added \"${item.title}\" to Watchlist."
        return !wasSaved
    }

    fun removeFromWatchlist(api: String, url: String) {
        val file = bookmarksFileProvider() ?: return
        val store = bookmarksProvider()
        store.ensureLoaded(file)
        if (store.isSaved(api, url)) {
            val existing = store.get(api, url)
            store.toggle(
                targetFile = file,
                api = api,
                url = url,
                name = existing?.name.orEmpty(),
                posterUrl = existing?.posterUrl,
                posterHeaders = existing?.posterHeaders.orEmpty(),
                type = existing?.type,
            )
        }
        refresh()
        statusMessage = "Removed from Watchlist."
    }

    fun filteredWatchlist(filterType: String?): List<OnlineBookmarksStore.Bookmark> = when (filterType) {
        "Movie" -> watchlist.filter { it.type?.contains("Movie", ignoreCase = true) == true }
        "Series" -> watchlist.filter { it.type?.contains("Series", ignoreCase = true) == true || it.type?.contains("Tv", ignoreCase = true) == true }
        else -> watchlist
    }

    fun recordProgress(
        metadata: PlaybackMetadata,
        positionMs: Long,
        durationMs: Long,
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (metadata.isLive || positionMs <= 0L) return
        if (!force && nowMs - lastWriteMs < throttleMs) return
        val file = historyFileProvider() ?: return
        val api = metadata.mediaApi ?: "desktop"
        val url = metadata.mediaId ?: metadata.title
        val playData = metadata.episodeData ?: url
        val store = historyProvider()
        store.ensureLoaded(file)
        store.record(
            targetFile = file,
            api = api,
            url = url,
            name = metadata.title,
            posterUrl = metadata.logoUrl,
            posterHeaders = emptyMap(),
            type = if (metadata.isEpisode) "TvSeries" else metadata.contentType,
            versionName = "",
            playData = playData,
            episodeLabel = metadata.episodeLabel,
            isEpisode = metadata.isEpisode,
            positionMs = positionMs,
            durationMs = durationMs.coerceAtLeast(0L),
            adult = false,
            now = nowMs,
        )
        if (force) store.flush()
        lastWriteMs = nowMs
        refresh()
    }

    fun resumePositionFor(api: String, playData: String): Long {
        val file = historyFileProvider() ?: return 0L
        val store = historyProvider()
        store.ensureLoaded(file)
        val prog = store.progressOf(api, playData) ?: return 0L
        if (prog.finished) return 0L
        return prog.positionMs.coerceAtLeast(0L)
    }

    fun progressFor(api: String, playData: String): OnlineHistoryStore.Progress? {
        val file = historyFileProvider() ?: return null
        val store = historyProvider()
        store.ensureLoaded(file)
        return store.progressOf(api, playData) ?: if (api != "tmdb") store.progressOf("tmdb", playData) else null
    }

    fun historyEntryFor(api: String, url: String): OnlineHistoryStore.Entry? {
        val file = historyFileProvider() ?: return null
        val store = historyProvider()
        store.ensureLoaded(file)
        return store.entry(api, url) ?: if (api != "tmdb") store.entry("tmdb", url) else null
    }

    fun markEpisodeWatched(
        seriesId: String,
        seriesTitle: String,
        posterUrl: String?,
        seasonNumber: Int,
        episodeNumber: Int,
        runtimeMinutes: Int? = null,
        api: String = if (seriesId.startsWith("tmdb:")) "tmdb" else "cinova",
    ) {
        val file = historyFileProvider() ?: return
        val store = historyProvider()
        store.ensureLoaded(file)
        val durationMs = ((runtimeMinutes ?: 45).coerceAtLeast(1)) * 60_000L
        val epData = "$seriesId:s$seasonNumber:e$episodeNumber"
        val epLabel = "S$seasonNumber E$episodeNumber"
        store.record(
            targetFile = file,
            api = api,
            url = seriesId,
            name = seriesTitle,
            posterUrl = posterUrl,
            posterHeaders = emptyMap(),
            type = "TvSeries",
            versionName = "",
            playData = epData,
            episodeLabel = epLabel,
            isEpisode = true,
            positionMs = durationMs,
            durationMs = durationMs,
            adult = false,
        )
        store.flush()
        refresh()
        statusMessage = "Marked $epLabel watched."
    }

    fun markEpisodeUnwatched(
        seriesId: String,
        seasonNumber: Int,
        episodeNumber: Int,
        api: String = if (seriesId.startsWith("tmdb:")) "tmdb" else "cinova",
    ) {
        val file = historyFileProvider() ?: return
        val store = historyProvider()
        store.ensureLoaded(file)
        val epData = "$seriesId:s$seasonNumber:e$episodeNumber"
        val key = store.progressKey(api, epData)
        val legacyKey = store.progressKey("tmdb", epData)
        store.clearWhere(
            targetFile = file,
            removeEntry = { (it.api == api || it.api == "tmdb") && it.episodeData == epData },
            removeProgressKey = { it == key || it == legacyKey },
        )
        store.flush()
        refresh()
        statusMessage = "Marked S$seasonNumber E$episodeNumber unwatched."
    }

    fun removeHistoryEntry(api: String, url: String) {
        val file = historyFileProvider() ?: return
        historyProvider().remove(file, api, url)
        refresh()
        statusMessage = "Removed from Continue Watching."
    }

    fun OnlineBookmarksStore.Bookmark.toDesktopCard(): DesktopMediaItem = DesktopMediaItem(
        id = url,
        title = name,
        category = if (type?.contains("Series", ignoreCase = true) == true || type?.contains("Tv", ignoreCase = true) == true) "Series" else "Movie",
        year = 0,
        rating = "—",
        badge = if (type?.contains("Series", ignoreCase = true) == true) "TV" else "SAVED",
        accent = Color(0xFFFF7A00),
        posterUrl = posterUrl,
    )

    fun OnlineHistoryStore.Entry.toDesktopCard(): DesktopMediaItem {
        val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else null
        return DesktopMediaItem(
            id = url,
            title = name,
            category = episodeLabel ?: (if (type?.contains("Series", ignoreCase = true) == true) "Series" else "Video"),
            year = 0,
            rating = "—",
            badge = episodeLabel ?: "RESUME",
            accent = Color(0xFF2D8CFF),
            progress = fraction,
            posterUrl = posterUrl,
        )
    }
}
