package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.storage.KeyValueStoreProvider

data class ShortcutBinding(
    val id: String,
    val label: String,
    val category: String,
    val defaultKey: String,
)

@Stable
class DesktopShortcutsController(
    private val prefsProvider: () -> KeyValueStoreProvider? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.prefs else null
    },
) {
    companion object {
        const val STORE_NAME = "desktop_shortcuts"
        private const val KEY_PREFIX = "binding_"

        val DEFAULTS = listOf(
            ShortcutBinding("nav_home", "Home", "Navigation", "Ctrl+1"),
            ShortcutBinding("nav_live_tv", "Live TV", "Navigation", "Ctrl+2"),
            ShortcutBinding("nav_movies", "Movies", "Navigation", "Ctrl+3"),
            ShortcutBinding("nav_series", "Series", "Navigation", "Ctrl+4"),
            ShortcutBinding("nav_search", "Search", "Navigation", "Ctrl+5"),
            ShortcutBinding("nav_settings", "Settings", "Navigation", "Ctrl+6"),
            ShortcutBinding("nav_player", "Player", "Navigation", "Ctrl+7"),
            ShortcutBinding("nav_profiles", "Profiles", "Navigation", "Ctrl+8"),
            ShortcutBinding("nav_addons", "Addons & Cast", "Navigation", "Ctrl+9"),
            ShortcutBinding("nav_servers", "Home Servers", "Navigation", "Ctrl+0"),
            ShortcutBinding("nav_torrents", "Torrents", "Navigation", "Ctrl+T"),
            ShortcutBinding("nav_watchlist", "Watchlist", "Navigation", "Ctrl+W"),
            ShortcutBinding("nav_downloads", "Downloads", "Navigation", "Ctrl+D"),
            ShortcutBinding("play_pause", "Play / Pause", "Playback", "Space"),
            ShortcutBinding("fullscreen", "Fullscreen", "Playback", "F"),
            ShortcutBinding("mute", "Mute / Unmute", "Playback", "M"),
            ShortcutBinding("toggle_subs", "Toggle Subtitles", "Playback", "S"),
            ShortcutBinding("cycle_audio", "Cycle Audio Track", "Playback", "A"),
            ShortcutBinding("sub_delay_back", "Subtitle Delay −250ms", "Playback", "J"),
            ShortcutBinding("sub_delay_fwd", "Subtitle Delay +250ms", "Playback", "K"),
            ShortcutBinding("speed_down", "Playback Speed −0.25x", "Playback", "["),
            ShortcutBinding("speed_up", "Playback Speed +0.25x", "Playback", "]"),
            ShortcutBinding("speed_reset", "Reset Playback Speed", "Playback", "0"),
        )
    }

    private val bindings = mutableStateMapOf<String, String>()

    init {
        DEFAULTS.forEach { bindings[it.id] = it.defaultKey }
    }

    fun load() {
        val store = prefsProvider()?.store(STORE_NAME) ?: return
        DEFAULTS.forEach { b ->
            val saved = store.getString("$KEY_PREFIX${b.id}")?.trim()
            bindings[b.id] = if (!saved.isNullOrEmpty()) saved else b.defaultKey
        }
    }

    fun keyFor(id: String): String = bindings[id] ?: DEFAULTS.firstOrNull { it.id == id }?.defaultKey.orEmpty()

    /** Assigns a custom shortcut; returns an error message if it conflicts with another action. */
    fun reassign(id: String, newKey: String): String? {
        val clean = newKey.trim()
        if (clean.isEmpty()) return "Shortcut cannot be empty."
        val conflict = DEFAULTS.firstOrNull { it.id != id && keyFor(it.id).equals(clean, ignoreCase = true) }
        if (conflict != null) {
            return "\"$clean\" is already assigned to ${conflict.label}."
        }
        bindings[id] = clean
        prefsProvider()?.store(STORE_NAME)?.putString("$KEY_PREFIX$id", clean)
        return null
    }

    fun restoreDefaults() {
        val store = prefsProvider()?.store(STORE_NAME)
        DEFAULTS.forEach { b ->
            bindings[b.id] = b.defaultKey
            store?.remove("$KEY_PREFIX${b.id}")
        }
    }
}
