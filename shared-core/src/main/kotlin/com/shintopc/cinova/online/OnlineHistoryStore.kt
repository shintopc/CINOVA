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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Platform-independent watch-history and resume-position store preserving `online_history.json`
 * schema, host-free matching, and debounced background writes.
 */
class OnlineHistoryStore(
    private val logger: CoreLogger = NoopCoreLogger,
) {
    data class Entry(
        val api: String,
        val url: String,
        val name: String,
        val posterUrl: String?,
        val posterHeaders: Map<String, String>,
        val type: String?,
        val version: String,
        val episodeData: String?,
        val episodeLabel: String?,
        val positionMs: Long,
        val durationMs: Long,
        val updatedAt: Long,
        val adult: Boolean = false,
    ) {
        val key: String get() = "$api|$url"
        val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }

    data class Progress(val positionMs: Long, val durationMs: Long, val at: Long) {
        val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        val finished: Boolean get() = durationMs > 0 && positionMs >= durationMs * DONE_FRACTION
    }

    private val jsonStore = SafeJsonStore(logger)
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    private val progress = LinkedHashMap<String, Progress>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    @Volatile
    private var loaded = false
    private var file: File? = null
    private var looseIndex: HashMap<String, Progress>? = null

    private val pending = AtomicReference<Pair<List<Entry>, Map<String, Progress>>?>(null)
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "cinova-history").apply { isDaemon = true } }

    fun progressKey(api: String, data: String) = "$api|$data"

    @Synchronized
    fun ensureLoaded(targetFile: File) {
        if (loaded) return
        loaded = true
        file = targetFile
        val o = jsonStore.read(targetFile) { JSONObject(it) }.value ?: return
        val list = o.optJSONArray("titles")?.let { a ->
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::entryFrom) }
        }.orEmpty()
        _entries.value = list.sortedByDescending { it.updatedAt }
        o.optJSONObject("progress")?.let { p ->
            p.keys().forEach { k ->
                p.optJSONArray(k)?.let { v ->
                    progress[k] = Progress(v.optLong(0), v.optLong(1), v.optLong(2))
                }
            }
            looseIndex = null
        }
        _version.value++
    }

    fun progressOf(api: String, data: String): Progress? = synchronized(this) {
        progress[progressKey(api, data)] ?: run {
            val loose = hostFree(data)
            if (loose == data && !data.contains('/')) null
            else hostIndex()[progressKey(api, loose)]
                ?: if (loose == data && !loose.startsWith("/")) hostIndex()[progressKey(api, "/$loose")] else null
        }
    }

    private fun hostIndex(): HashMap<String, Progress> = looseIndex ?: HashMap<String, Progress>(progress.size * 2).also { m ->
        for ((k, p) in progress) {
            val lk = hostFree(k)
            val old = m[lk]
            if (old == null || p.at >= old.at) m[lk] = p
        }
        looseIndex = m
    }

    fun entry(api: String, url: String): Entry? = _entries.value.let { list ->
        list.firstOrNull { it.api == api && it.url == url }
            ?: hostFree(url).takeIf { it != url || url.contains('/') }?.let { loose ->
                list.firstOrNull {
                    it.api == api && hostFree(it.url).let { h -> h == loose || (loose == url && h == "/$loose") }
                }
            }
    }

    fun hostFree(s: String): String {
        if (!s.contains("://") && !s.contains(":\\/\\/")) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val skip = when {
                s.startsWith("https://", i, ignoreCase = true) -> 8
                s.startsWith("http://", i, ignoreCase = true) -> 7
                s.startsWith("https:\\/\\/", i, ignoreCase = true) -> 10
                s.startsWith("http:\\/\\/", i, ignoreCase = true) -> 9
                else -> 0
            }
            if (skip == 0) {
                sb.append(s[i])
                i++
                continue
            }
            var j = i + skip
            while (j < s.length && s[j] !in HOST_END) j++
            i = j
        }
        return sb.toString()
    }

    fun record(
        targetFile: File,
        api: String,
        url: String,
        name: String,
        posterUrl: String?,
        posterHeaders: Map<String, String>,
        type: String?,
        versionName: String,
        playData: String,
        episodeLabel: String?,
        isEpisode: Boolean,
        positionMs: Long,
        durationMs: Long,
        adult: Boolean,
        now: Long = System.currentTimeMillis(),
    ): Entry? {
        ensureLoaded(targetFile)
        if (positionMs <= 0L) return null
        synchronized(this) {
            progress.remove(progressKey(api, playData))
            progress[progressKey(api, playData)] = Progress(positionMs, durationMs, now)
            while (progress.size > MAX_PROGRESS) progress.remove(progress.keys.first())
            looseIndex = null
        }
        val finishedMovie = !isEpisode && durationMs > 0 && positionMs >= durationMs * DONE_FRACTION
        val entry = Entry(
            api = api,
            url = url,
            name = name,
            posterUrl = posterUrl,
            posterHeaders = posterHeaders,
            type = type,
            version = versionName,
            episodeData = if (isEpisode) playData else null,
            episodeLabel = episodeLabel,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = now,
            adult = adult,
        )
        _entries.value = (if (finishedMovie) emptyList() else listOf(entry)) +
            _entries.value.filterNot { it.key == entry.key }.take(MAX_TITLES - 1)
        _version.value++
        save()
        return entry
    }

    fun remove(targetFile: File, api: String, url: String) {
        ensureLoaded(targetFile)
        _entries.value = _entries.value.filterNot { it.api == api && it.url == url }
        save()
    }

    fun clearWhere(
        targetFile: File,
        removeEntry: (Entry) -> Boolean,
        removeProgressKey: (String) -> Boolean,
    ) {
        ensureLoaded(targetFile)
        val gone = _entries.value.filter(removeEntry)
        if (gone.isEmpty()) return
        _entries.value = _entries.value.filterNot(removeEntry)
        synchronized(this) {
            progress.keys.removeAll(removeProgressKey)
            looseIndex = null
        }
        _version.value++
        save()
    }

    fun clear(targetFile: File) {
        ensureLoaded(targetFile)
        _entries.value = emptyList()
        synchronized(this) {
            progress.clear()
            looseIndex = null
        }
        _version.value++
        save()
    }

    private fun save() {
        val f = file ?: return
        val snap = _entries.value to synchronized(this) { LinkedHashMap(progress) }
        if (pending.getAndSet(snap) != null) return
        writer.execute { pending.getAndSet(null)?.let { write(f, it.first, it.second) } }
    }

    fun flush() {
        runCatching { writer.submit {}.get(5, TimeUnit.SECONDS) }
    }

    private fun write(f: File, entries: List<Entry>, marks: Map<String, Progress>) {
        val o = JSONObject()
            .put("version", 1)
            .put("titles", JSONArray().apply { entries.forEach { put(entryJson(it)) } })
            .put("progress", JSONObject().apply {
                marks.forEach { (k, p) -> put(k, JSONArray().put(p.positionMs).put(p.durationMs).put(p.at)) }
            })
        runCatching { jsonStore.write(f, o.toString()) }.onFailure { logger.w(TAG, "save failed", it) }
    }

    private fun entryJson(e: Entry) = JSONObject()
        .put("api", e.api).put("url", e.url).put("name", e.name).put("poster", e.posterUrl)
        .put("posterHeaders", JSONObject(e.posterHeaders)).put("type", e.type).put("version", e.version)
        .put("episodeData", e.episodeData).put("episodeLabel", e.episodeLabel)
        .put("position", e.positionMs).put("duration", e.durationMs).put("at", e.updatedAt).put("adult", e.adult)

    private fun entryFrom(o: JSONObject): Entry? {
        val api = o.optString("api").ifBlank { return null }
        val url = o.optString("url").ifBlank { return null }
        val headers = o.optJSONObject("posterHeaders")?.let { h ->
            h.keys().asSequence().associateWith { h.optString(it) }
        }.orEmpty()
        return Entry(
            api = api,
            url = url,
            name = o.optString("name").ifBlank { "Untitled" },
            posterUrl = o.optString("poster").ifBlank { null },
            posterHeaders = headers,
            type = o.optString("type").ifBlank { null },
            version = o.optString("version"),
            episodeData = o.optString("episodeData").ifBlank { null },
            episodeLabel = o.optString("episodeLabel").ifBlank { null },
            positionMs = o.optLong("position"),
            durationMs = o.optLong("duration"),
            updatedAt = o.optLong("at"),
            adult = o.optBoolean("adult", false),
        )
    }

    fun resetForTests() {
        flush()
        loaded = false
        file = null
        _entries.value = emptyList()
        synchronized(this) {
            progress.clear()
            looseIndex = null
        }
    }

    @Synchronized
    fun unloadForTests() {
        _entries.value = emptyList()
        progress.clear()
        looseIndex = null
        loaded = false
        file = null
    }

    companion object {
        private const val TAG = "OnlineHistoryStore"
        const val FILE_NAME = "online_history.json"
        const val MAX_TITLES = 120
        const val MAX_PROGRESS = 3000
        const val DONE_FRACTION = 0.92
        private const val HOST_END = "/\\\"'?# ,}]"
    }
}
