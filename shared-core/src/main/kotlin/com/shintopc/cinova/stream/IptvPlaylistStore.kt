package com.shintopc.cinova.stream

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import com.shintopc.cinova.storage.SafeJsonStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Persistent IPTV playlist and user-preference store backed by [AppPaths],
 * [SafeJsonStore], and [KeyValueStore].
 *
 * Remote channel caches (`iptv_cache/<id>.json`) are stored separately from
 * user favourites and settings (`KeyValueStore` [PREFS_NAME]), so refreshing
 * a playlist never overwrites user favourites or filter preferences.
 */
class IptvPlaylistStore(
    private val paths: AppPaths,
    prefsProvider: KeyValueStoreProvider,
    private val loader: IptvPlaylistLoader,
    private val logger: CoreLogger = NoopCoreLogger,
) {
    private val jsonStore = SafeJsonStore(logger)
    private val prefs: KeyValueStore = prefsProvider.store(PREFS_NAME)
    private val mutex = Mutex()

    private val indexFile: File get() = paths.dataFile(INDEX_FILE)
    private fun cacheFile(playlistId: String): File {
        val safeId = playlistId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return paths.dataFile("$CACHE_DIR/$safeId.json")
    }

    private var cachedPlaylists: List<IPTVPlaylist> = emptyList()
    private var loadedFromDisk = false

    suspend fun loadAll(): List<IPTVPlaylist> = mutex.withLock {
        withContext(Dispatchers.IO) {
            loadFromDiskLocked()
            cachedPlaylists
        }
    }

    suspend fun getPlaylists(): List<IPTVPlaylist> = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!loadedFromDisk) loadFromDiskLocked()
            cachedPlaylists
        }
    }

    suspend fun addRemotePlaylist(
        url: String,
        name: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): PlaylistLoadResult {
        val id = UUID.randomUUID().toString()
        val result = loader.load(PlaylistSource.RemoteUrl(url.trim(), headers), id, name?.trim()?.ifBlank { null })
        if (result is PlaylistLoadResult.Success) {
            savePlaylist(result.playlist)
        }
        return result
    }

    suspend fun addLocalPlaylist(
        path: String,
        name: String? = null,
    ): PlaylistLoadResult {
        val id = UUID.randomUUID().toString()
        val result = loader.load(PlaylistSource.LocalFile(path.trim()), id, name?.trim()?.ifBlank { null })
        if (result is PlaylistLoadResult.Success) {
            savePlaylist(result.playlist)
        }
        return result
    }

    suspend fun savePlaylist(playlist: IPTVPlaylist) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!loadedFromDisk) loadFromDiskLocked()
            val dedupedChannels = deduplicateChannels(playlist.channels)
            val normalized = playlist.copy(
                channels = dedupedChannels,
                groups = IPTVPlaylist.buildGroups(dedupedChannels),
            )
            val updated = cachedPlaylists.filterNot { it.id == normalized.id } + normalized
            persistPlaylistChannels(normalized.id, normalized.channels)
            persistIndex(updated)
            cachedPlaylists = updated
        }
    }

    suspend fun refreshPlaylist(playlistId: String): PlaylistLoadResult {
        val existing = mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!loadedFromDisk) loadFromDiskLocked()
                cachedPlaylists.firstOrNull { it.id == playlistId }
            }
        } ?: return PlaylistLoadResult.Failure(
            PlaylistLoadError.InvalidFile(playlistId, "Playlist not found: $playlistId"),
        )

        val result = loader.load(existing.source, existing.id, existing.name)
        mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!loadedFromDisk) loadFromDiskLocked()
                val current = cachedPlaylists.firstOrNull { it.id == playlistId } ?: return@withContext
                when (result) {
                    is PlaylistLoadResult.Success -> {
                        val merged = result.playlist.copy(
                            name = current.name.ifBlank { result.playlist.name },
                            enabled = current.enabled,
                            autoUpdate = current.autoUpdate,
                            lastError = null,
                        )
                        persistPlaylistChannels(merged.id, merged.channels)
                        val updatedList = cachedPlaylists.map { if (it.id == playlistId) merged else it }
                        persistIndex(updatedList)
                        cachedPlaylists = updatedList
                    }

                    is PlaylistLoadResult.Failure -> {
                        // Preserve last successful channels and lastUpdatedMillis.
                        val withError = current.copy(lastError = result.error.message)
                        val updatedList = cachedPlaylists.map { if (it.id == playlistId) withError else it }
                        persistIndex(updatedList)
                        cachedPlaylists = updatedList
                    }
                }
            }
        }
        return result
    }

    suspend fun removePlaylist(playlistId: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!loadedFromDisk) loadFromDiskLocked()
            val existed = cachedPlaylists.any { it.id == playlistId }
            if (!existed) return@withContext false
            val updated = cachedPlaylists.filterNot { it.id == playlistId }
            persistIndex(updated)
            runCatching { cacheFile(playlistId).delete() }
            cachedPlaylists = updated
            if (getSelectedPlaylistId() == playlistId) {
                setSelectedPlaylistId(null)
            }
            true
        }
    }

    suspend fun renamePlaylist(playlistId: String, newName: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@withContext false
            if (!loadedFromDisk) loadFromDiskLocked()
            var changed = false
            val updated = cachedPlaylists.map {
                if (it.id == playlistId) {
                    changed = true
                    it.copy(name = trimmed)
                } else {
                    it
                }
            }
            if (changed) {
                persistIndex(updated)
                cachedPlaylists = updated
            }
            changed
        }
    }

    suspend fun setPlaylistEnabled(playlistId: String, enabled: Boolean): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!loadedFromDisk) loadFromDiskLocked()
            var changed = false
            val updated = cachedPlaylists.map {
                if (it.id == playlistId) {
                    changed = true
                    it.copy(enabled = enabled)
                } else {
                    it
                }
            }
            if (changed) {
                persistIndex(updated)
                cachedPlaylists = updated
            }
            changed
        }
    }

    fun getFavouriteChannelIds(): Set<String> {
        val raw = prefs.getString(KEY_FAVOURITES) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet(arr.length()) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }.getOrDefault(emptySet())
    }

    fun toggleFavourite(channelId: String): Set<String> {
        val current = getFavouriteChannelIds().toMutableSet()
        if (!current.add(channelId)) {
            current.remove(channelId)
        }
        val arr = JSONArray().apply { current.sorted().forEach { put(it) } }
        prefs.putString(KEY_FAVOURITES, arr.toString())
        return current
    }

    fun getSelectedPlaylistId(): String? = prefs.getString(KEY_SELECTED_PLAYLIST)?.ifBlank { null }

    fun setSelectedPlaylistId(playlistId: String?) {
        if (playlistId.isNullOrBlank()) {
            prefs.remove(KEY_SELECTED_PLAYLIST)
        } else {
            prefs.putString(KEY_SELECTED_PLAYLIST, playlistId)
        }
    }

    private fun loadFromDiskLocked() {
        val root = jsonStore.read(indexFile) { JSONObject(it) }.value
        val arr = root?.optJSONArray("playlists")
        if (arr == null) {
            cachedPlaylists = emptyList()
            loadedFromDisk = true
            return
        }
        val list = ArrayList<IPTVPlaylist>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val playlist = decodePlaylistMeta(obj) ?: continue
            val channels = loadPlaylistChannels(playlist.id)
            list += playlist.copy(
                channels = channels,
                groups = IPTVPlaylist.buildGroups(channels),
            )
        }
        cachedPlaylists = list
        loadedFromDisk = true
    }

    private fun persistIndex(playlists: List<IPTVPlaylist>) {
        val arr = JSONArray()
        for (p in playlists) {
            arr.put(encodePlaylistMeta(p))
        }
        val root = JSONObject().apply {
            put("version", 1)
            put("playlists", arr)
        }
        jsonStore.write(indexFile, root.toString())
    }

    private fun loadPlaylistChannels(playlistId: String): List<IPTVChannel> {
        val root = jsonStore.read(cacheFile(playlistId)) { JSONObject(it) }.value ?: return emptyList()
        val arr = root.optJSONArray("channels") ?: return emptyList()
        val raw = ArrayList<IPTVChannel>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            decodeChannel(obj)?.let { raw += it }
        }
        return deduplicateChannels(raw)
    }

    private fun persistPlaylistChannels(playlistId: String, channels: List<IPTVChannel>) {
        val arr = JSONArray()
        for (ch in channels) {
            arr.put(encodeChannel(ch))
        }
        val root = JSONObject().apply {
            put("version", 1)
            put("channels", arr)
        }
        jsonStore.write(cacheFile(playlistId), root.toString())
    }

    private fun deduplicateChannels(channels: List<IPTVChannel>): List<IPTVChannel> {
        if (channels.size <= 1) return channels
        val seen = HashSet<String>(channels.size)
        val out = ArrayList<IPTVChannel>(channels.size)
        for (ch in channels) {
            if (ch.streamUrl.isNotBlank() && seen.add(ch.streamUrl)) {
                out += ch
            }
        }
        return out
    }

    private fun encodePlaylistMeta(p: IPTVPlaylist): JSONObject = JSONObject().apply {
        put("id", p.id)
        put("name", p.name)
        when (val src = p.source) {
            is PlaylistSource.RemoteUrl -> {
                put("sourceType", "remote")
                put("sourceLocation", src.url)
                if (src.headers.isNotEmpty()) put("sourceHeaders", JSONObject(src.headers as Map<*, *>))
            }
            is PlaylistSource.LocalFile -> {
                put("sourceType", "local")
                put("sourceLocation", src.path)
            }
        }
        p.epgUrl?.let { put("epgUrl", it) }
        put("lastUpdatedMillis", p.lastUpdatedMillis)
        p.lastError?.let { put("lastError", it) }
        put("enabled", p.enabled)
        put("autoUpdate", p.autoUpdate)
        put("channelCount", p.channelCount)
    }

    private fun decodePlaylistMeta(o: JSONObject): IPTVPlaylist? {
        val id = o.optString("id").ifBlank { return null }
        val name = o.optString("name").ifBlank { "Playlist" }
        val sourceType = o.optString("sourceType")
        val location = o.optString("sourceLocation").ifBlank { return null }
        val source: PlaylistSource = when (sourceType) {
            "local" -> PlaylistSource.LocalFile(location)
            else -> {
                val headersObj = o.optJSONObject("sourceHeaders")
                val headers = if (headersObj != null) {
                    headersObj.keys().asSequence().associateWith { headersObj.optString(it) }
                } else {
                    emptyMap()
                }
                PlaylistSource.RemoteUrl(location, headers)
            }
        }
        return IPTVPlaylist(
            id = id,
            name = name,
            source = source,
            epgUrl = o.optString("epgUrl").ifBlank { null },
            lastUpdatedMillis = o.optLong("lastUpdatedMillis", 0L),
            lastError = o.optString("lastError").ifBlank { null },
            enabled = o.optBoolean("enabled", true),
            autoUpdate = o.optBoolean("autoUpdate", true),
        )
    }

    private fun encodeChannel(ch: IPTVChannel): JSONObject = JSONObject().apply {
        put("id", ch.id)
        put("name", ch.name)
        put("streamUrl", ch.streamUrl)
        ch.logoUrl?.let { put("logoUrl", it) }
        put("group", ch.group)
        if (ch.groups.size > 1) put("groups", JSONArray(ch.groups))
        ch.country?.let { put("country", it) }
        ch.language?.let { put("language", it) }
        ch.tvgId?.let { put("tvgId", it) }
        ch.tvgName?.let { put("tvgName", it) }
        ch.userAgent?.let { put("userAgent", it) }
        if (ch.headers.isNotEmpty()) put("headers", JSONObject(ch.headers as Map<*, *>))
        if (ch.format != StreamFormat.AUTO) put("format", ch.format.name)
        if (ch.drmScheme != DrmScheme.NONE) put("drmScheme", ch.drmScheme.name)
        ch.drmLicenseUrl?.let { put("drmLicenseUrl", it) }
        ch.clearKeys?.let { put("clearKeys", it) }
    }

    private fun decodeChannel(o: JSONObject): IPTVChannel? {
        val streamUrl = o.optString("streamUrl").ifBlank { return null }
        val tvgId = o.optString("tvgId").ifBlank { null }
        val id = o.optString("id").ifBlank { IPTVChannel.stableId(streamUrl, tvgId) }
        val group = o.optString("group").ifBlank { LiveChannelFeed.OTHER }
        val groupsArr = o.optJSONArray("groups")
        val groups = if (groupsArr != null && groupsArr.length() > 0) {
            (0 until groupsArr.length()).mapNotNull { groupsArr.optString(it).ifBlank { null } }.ifEmpty { listOf(group) }
        } else {
            listOf(group)
        }
        val headersObj = o.optJSONObject("headers")
        val headers = if (headersObj != null) {
            headersObj.keys().asSequence().associateWith { headersObj.optString(it) }
        } else {
            emptyMap()
        }
        return IPTVChannel(
            id = id,
            name = o.optString("name").ifBlank { guessTitle(streamUrl) },
            streamUrl = streamUrl,
            logoUrl = o.optString("logoUrl").ifBlank { null },
            group = group,
            groups = groups,
            country = o.optString("country").ifBlank { null },
            language = o.optString("language").ifBlank { null },
            tvgId = tvgId,
            tvgName = o.optString("tvgName").ifBlank { null },
            userAgent = o.optString("userAgent").ifBlank { null },
            headers = headers,
            format = runCatching { StreamFormat.valueOf(o.optString("format", "AUTO")) }.getOrDefault(StreamFormat.AUTO),
            drmScheme = runCatching { DrmScheme.valueOf(o.optString("drmScheme", "NONE")) }.getOrDefault(DrmScheme.NONE),
            drmLicenseUrl = o.optString("drmLicenseUrl").ifBlank { null },
            clearKeys = o.optString("clearKeys").ifBlank { null },
        )
    }

    companion object {
        const val PREFS_NAME = "iptv_user_prefs"
        const val INDEX_FILE = "iptv_playlists.json"
        const val CACHE_DIR = "iptv_cache"
        private const val KEY_FAVOURITES = "favourite_channel_ids"
        private const val KEY_SELECTED_PLAYLIST = "selected_playlist_id"
    }
}
