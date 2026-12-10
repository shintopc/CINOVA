package com.shintopc.cinova.data

import com.shintopc.cinova.storage.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Platform-independent play-count store preserving PlayCounts' exact JSON schema and ranking rules.
 */
class PlayCountsStore(
    private val maxEntries: Int = MAX,
) {
    enum class Kind { DEVICE, ONLINE, YOUTUBE }

    data class Entry(
        val kind: Kind,
        val id: String,
        val title: String,
        val subtitle: String,
        val thumbnail: String?,
        val headers: Map<String, String> = emptyMap(),
        val count: Int,
        val lastAt: Long,
        val api: String? = null,
        val url: String? = null,
        val adult: Boolean? = null,
    ) {
        val key: String get() = "${kind.name}:$id"
    }

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()
    @Volatile
    private var loaded = false

    fun ensureLoaded(store: KeyValueStore) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            val raw = store.getString(KEY) ?: return
            _entries.value = runCatching { parse(JSONArray(raw)) }.getOrDefault(emptyList())
        }
    }

    fun record(
        store: KeyValueStore,
        kind: Kind,
        id: String,
        title: String,
        subtitle: String,
        thumbnail: String?,
        headers: Map<String, String> = emptyMap(),
        api: String? = null,
        url: String? = null,
        now: Long = System.currentTimeMillis(),
        adult: Boolean? = null,
    ) {
        if (id.isBlank()) return
        ensureLoaded(store)
        synchronized(this) {
            val list = _entries.value
            val old = list.firstOrNull { it.kind == kind && it.id == id }
            val next = Entry(
                kind = kind,
                id = id,
                title = title,
                subtitle = subtitle,
                thumbnail = thumbnail,
                headers = headers,
                count = (old?.count ?: 0) + 1,
                lastAt = now,
                api = api ?: old?.api,
                url = url ?: old?.url,
                adult = adult ?: old?.adult,
            )
            _entries.value = rank(listOf(next) + list.filterNot { it.kind == kind && it.id == id }).take(maxEntries)
            save(store)
        }
    }

    fun learnAdult(store: KeyValueStore, resolve: (Entry) -> Boolean?) {
        ensureLoaded(store)
        synchronized(this) {
            var changed = false
            val next = _entries.value.map { e ->
                if (e.kind != Kind.ONLINE || e.adult != null) e
                else resolve(e)?.let { a -> changed = true; e.copy(adult = a) } ?: e
            }
            if (changed) {
                _entries.value = next
                save(store)
            }
        }
    }

    fun remove(store: KeyValueStore, kind: Kind, id: String) {
        ensureLoaded(store)
        synchronized(this) {
            val next = _entries.value.filterNot { it.kind == kind && it.id == id }
            if (next.size != _entries.value.size) {
                _entries.value = next
                save(store)
            }
        }
    }

    fun clear(store: KeyValueStore) {
        synchronized(this) {
            loaded = true
            _entries.value = emptyList()
            save(store)
        }
    }

    fun resetForReload() {
        synchronized(this) {
            loaded = false
            _entries.value = emptyList()
        }
    }

    fun rank(list: List<Entry>): List<Entry> =
        list.sortedWith(compareByDescending<Entry> { it.count }.thenByDescending { it.lastAt })

    private fun save(store: KeyValueStore) {
        store.putString(KEY, toJsonArray(_entries.value).toString())
    }

    fun toJsonArray(list: List<Entry>): JSONArray = JSONArray().apply {
        list.forEach { e ->
            put(JSONObject().apply {
                put("k", e.kind.name)
                put("id", e.id)
                put("t", e.title)
                put("s", e.subtitle)
                e.thumbnail?.let { put("th", it) }
                if (e.headers.isNotEmpty()) put("h", JSONObject(e.headers))
                put("c", e.count)
                put("at", e.lastAt)
                e.api?.let { put("api", it) }
                e.url?.let { put("url", it) }
                e.adult?.let { put("ad", it) }
            })
        }
    }

    fun parse(a: JSONArray): List<Entry> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        val kind = runCatching { Kind.valueOf(o.optString("k")) }.getOrNull() ?: return@mapNotNull null
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val headers = o.optJSONObject("h")?.let { h ->
            buildMap { h.keys().forEach { k -> put(k, h.optString(k)) } }
        }.orEmpty()
        Entry(
            kind = kind,
            id = id,
            title = o.optString("t"),
            subtitle = o.optString("s"),
            thumbnail = o.optString("th").ifBlank { null },
            headers = headers,
            count = o.optInt("c", 1),
            lastAt = o.optLong("at"),
            api = o.optString("api").ifBlank { null },
            url = o.optString("url").ifBlank { null },
            adult = if (o.has("ad")) o.optBoolean("ad") else null,
        )
    }

    companion object {
        const val PREFS = "play_counts"
        const val KEY = "entries"
        const val MAX = 200
    }
}
