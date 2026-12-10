package com.shintopc.cinova.online

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import com.shintopc.cinova.storage.SafeJsonStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Platform-independent bookmarks ("My List" & Favorites) store preserving `online_bookmarks.json`
 * schema, duplicate key handling, and episode-check counters.
 */
class OnlineBookmarksStore(
    private val logger: CoreLogger = NoopCoreLogger,
) {
    enum class Status(val label: String) {
        WATCHING("Watching"),
        PLAN("Watch later"),
        ON_HOLD("On hold"),
        COMPLETED("Completed"),
        DROPPED("Dropped"),
        NONE("No status");

        companion object {
            val picks: List<Status> get() = entries.filter { it != NONE }
        }
    }

    data class Mark(val watchLater: Boolean, val favorite: Boolean, val status: Status)

    enum class Change { ADDED, REMOVED }

    data class Bookmark(
        val api: String,
        val url: String,
        val name: String,
        val posterUrl: String?,
        val posterHeaders: Map<String, String>,
        val type: String?,
        val status: Status,
        val addedAt: Long,
        val episodes: Int = -1,
        val notify: Boolean = true,
        val newEpisodes: Int = 0,
        val favorite: Boolean = false,
    ) {
        val listed: Boolean get() = status != Status.NONE
        val key: String get() = "$api|$url"
    }

    private val jsonStore = SafeJsonStore(logger)
    private val _items = MutableStateFlow<List<Bookmark>>(emptyList())
    val items: StateFlow<List<Bookmark>> = _items.asStateFlow()
    private val _marks = MutableStateFlow<Map<String, Mark>>(emptyMap())
    val marks: StateFlow<Map<String, Mark>> = _marks.asStateFlow()

    @Volatile
    private var loaded = false
    private var file: File? = null

    private fun publish(list: List<Bookmark>) {
        _items.value = list
        _marks.value = list.associate { it.key to Mark(it.status == Status.PLAN, it.favorite, it.status) }
    }

    @Synchronized
    fun ensureLoaded(targetFile: File) {
        if (loaded) return
        loaded = true
        file = targetFile
        val a = jsonStore.read(targetFile) { JSONObject(it).getJSONArray("items") }.value ?: return
        publish((0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::from) }.sortedByDescending { it.addedAt })
    }

    fun get(api: String, url: String): Bookmark? = _items.value.firstOrNull { it.api == api && it.url == url }

    fun isSaved(api: String, url: String): Boolean = get(api, url)?.listed == true

    fun save(
        targetFile: File,
        api: String,
        url: String,
        name: String,
        posterUrl: String?,
        posterHeaders: Map<String, String>,
        type: String?,
        status: Status = Status.PLAN,
        episodes: Int = -1,
        now: Long = System.currentTimeMillis(),
    ) {
        ensureLoaded(targetFile)
        val old = get(api, url)
        val b = Bookmark(
            api = api,
            url = url,
            name = name,
            posterUrl = posterUrl ?: old?.posterUrl,
            posterHeaders = posterHeaders.ifEmpty { old?.posterHeaders.orEmpty() },
            type = type ?: old?.type,
            status = status,
            addedAt = old?.addedAt ?: now,
            episodes = if (episodes >= 0) episodes else old?.episodes ?: -1,
            notify = old?.notify ?: (status != Status.NONE),
            newEpisodes = old?.newEpisodes ?: 0,
            favorite = old?.favorite ?: false,
        )
        update { list -> listOf(b) + list.filterNot { it.key == b.key } }
    }

    fun toggle(
        targetFile: File,
        api: String,
        url: String,
        name: String,
        posterUrl: String?,
        posterHeaders: Map<String, String>,
        type: String?,
        episodes: Int = -1,
    ): Boolean {
        ensureLoaded(targetFile)
        return if (isSaved(api, url)) {
            leaveList(targetFile, api, url)
            false
        } else {
            save(targetFile, api, url, name, posterUrl, posterHeaders, type, Status.PLAN, episodes)
            true
        }
    }

    private fun leaveList(targetFile: File, api: String, url: String) {
        val b = get(api, url) ?: return
        if (b.favorite) setStatus(targetFile, api, url, Status.NONE) else remove(targetFile, api, url)
    }

    fun toggleWatchLater(
        targetFile: File,
        api: String,
        url: String,
        name: String,
        posterUrl: String?,
        posterHeaders: Map<String, String>,
        type: String?,
    ): Change {
        ensureLoaded(targetFile)
        val b = get(api, url)
        return when {
            b == null -> {
                save(targetFile, api, url, name, posterUrl, posterHeaders, type, Status.PLAN)
                Change.ADDED
            }
            b.status == Status.PLAN -> {
                leaveList(targetFile, api, url)
                Change.REMOVED
            }
            else -> {
                setStatus(targetFile, api, url, Status.PLAN)
                Change.ADDED
            }
        }
    }

    fun toggleFavorite(
        targetFile: File,
        api: String,
        url: String,
        name: String,
        posterUrl: String?,
        posterHeaders: Map<String, String>,
        type: String?,
    ): Change {
        ensureLoaded(targetFile)
        val b = get(api, url)
        return when {
            b == null -> {
                save(targetFile, api, url, name, posterUrl, posterHeaders, type, Status.NONE)
                setFavorite(targetFile, api, url, true)
                Change.ADDED
            }
            !b.favorite -> {
                setFavorite(targetFile, api, url, true)
                Change.ADDED
            }
            b.status == Status.NONE -> {
                remove(targetFile, api, url)
                Change.REMOVED
            }
            else -> {
                setFavorite(targetFile, api, url, false)
                Change.REMOVED
            }
        }
    }

    private fun setFavorite(targetFile: File, api: String, url: String, on: Boolean) {
        ensureLoaded(targetFile)
        update { list -> list.map { if (it.api == api && it.url == url) it.copy(favorite = on) else it } }
    }

    fun setStatus(targetFile: File, api: String, url: String, status: Status) {
        ensureLoaded(targetFile)
        update { list -> list.map { if (it.api == api && it.url == url) it.copy(status = status) else it } }
    }

    fun setNotify(targetFile: File, api: String, url: String, notify: Boolean) {
        ensureLoaded(targetFile)
        update { list -> list.map { if (it.api == api && it.url == url) it.copy(notify = notify) else it } }
    }

    fun seen(targetFile: File, api: String, url: String, episodes: Int) {
        ensureLoaded(targetFile)
        val b = get(api, url) ?: return
        val n = maxOf(b.episodes, episodes)
        if (b.episodes == n && b.newEpisodes == 0) return
        update { list -> list.map { if (it.key == b.key) it.copy(episodes = n, newEpisodes = 0) else it } }
    }

    fun checked(targetFile: File, api: String, url: String, episodes: Int): Int {
        ensureLoaded(targetFile)
        val b = get(api, url) ?: return 0
        val added = if (b.episodes >= 0 && episodes > b.episodes) episodes - b.episodes else 0
        if (added == 0 && episodes <= b.episodes) return 0
        update { list ->
            list.map {
                if (it.key == b.key) it.copy(episodes = maxOf(it.episodes, episodes), newEpisodes = it.newEpisodes + added)
                else it
            }
        }
        return added
    }

    fun remove(targetFile: File, api: String, url: String) {
        ensureLoaded(targetFile)
        update { list -> list.filterNot { it.api == api && it.url == url } }
    }

    private fun update(change: (List<Bookmark>) -> List<Bookmark>) {
        synchronized(this) {
            publish(change(_items.value).take(MAX))
            write()
        }
    }

    private fun write() {
        val f = file ?: return
        val o = JSONObject().put("version", 1).put("items", JSONArray().apply { _items.value.forEach { put(json(it)) } })
        runCatching { jsonStore.write(f, o.toString()) }.onFailure { logger.w(TAG, "save failed", it) }
    }

    private fun json(b: Bookmark) = JSONObject()
        .put("api", b.api).put("url", b.url).put("name", b.name).put("poster", b.posterUrl)
        .put("posterHeaders", JSONObject(b.posterHeaders)).put("type", b.type)
        .put("status", if (b.status == Status.NONE) Status.PLAN.name else b.status.name)
        .apply { if (b.status == Status.NONE) put("nostatus", true); if (b.favorite) put("fav", true) }
        .put("at", b.addedAt).put("episodes", b.episodes).put("notify", b.notify).put("new", b.newEpisodes)

    fun from(o: JSONObject): Bookmark? {
        val api = o.optString("api").ifBlank { return null }
        val url = o.optString("url").ifBlank { return null }
        val headers = o.optJSONObject("posterHeaders")?.let { h ->
            h.keys().asSequence().associateWith { h.optString(it) }
        }.orEmpty()
        return Bookmark(
            api = api,
            url = url,
            name = o.optString("name").ifBlank { "Untitled" },
            posterUrl = o.optString("poster").ifBlank { null },
            posterHeaders = headers,
            type = o.optString("type").ifBlank { null },
            status = if (o.optBoolean("nostatus")) Status.NONE
            else runCatching { Status.valueOf(o.optString("status")) }.getOrDefault(Status.PLAN),
            addedAt = o.optLong("at"),
            episodes = o.optInt("episodes", -1),
            notify = o.optBoolean("notify", true),
            newEpisodes = o.optInt("new", 0),
            favorite = o.optBoolean("fav"),
        )
    }

    fun reset() {
        synchronized(this) {
            publish(emptyList())
            loaded = true
            file = null
        }
    }

    fun unloadForTests() {
        synchronized(this) {
            publish(emptyList())
            loaded = false
            file = null
        }
    }

    companion object {
        private const val TAG = "OnlineBookmarksStore"
        const val FILE_NAME = "online_bookmarks.json"
        const val MAX = 1000
    }
}
