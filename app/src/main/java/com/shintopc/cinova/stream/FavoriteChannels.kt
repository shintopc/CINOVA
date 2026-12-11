package com.shintopc.cinova.stream

import android.content.Context
import android.content.SharedPreferences
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

/**
 * Profile-scoped persistence for favourite IPTV / Live TV channel URLs.
 */
object FavoriteChannels {
    private const val PREFS_BASE = "favorite_channels"
    private const val KEY_URLS = "urls"

    private var prefs: SharedPreferences? = null
    private var loadedPrefsName: String? = null
    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        val name = Profiles.prefsName(context, PREFS_BASE)
        if (prefs != null && loadedPrefsName == name) return
        val p = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        prefs = p
        loadedPrefsName = name
        _favorites.value = decode(p.getString(KEY_URLS, null))
    }

    fun isFavorite(url: String): Boolean = url.trim() in _favorites.value

    /** Toggles [url] in favourites and returns true if it is now a favourite. */
    @Synchronized
    fun toggle(context: Context, url: String): Boolean {
        init(context)
        val clean = url.trim()
        if (clean.isEmpty()) return false
        val next = _favorites.value.toMutableSet()
        val added = next.add(clean)
        if (!added) next.remove(clean)
        save(next)
        return added
    }

    @Synchronized
    fun remove(context: Context, url: String) {
        init(context)
        val clean = url.trim()
        if (clean !in _favorites.value) return
        save(_favorites.value - clean)
    }

    private fun save(next: Set<String>) {
        _favorites.value = next
        val arr = JSONArray().apply { next.sorted().forEach { put(it) } }
        prefs?.edit()?.putString(KEY_URLS, arr.toString())?.apply()
    }

    private fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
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

    @androidx.annotation.VisibleForTesting
    internal fun resetForTests() {
        prefs = null
        loadedPrefsName = null
        _favorites.value = emptySet()
    }
}
