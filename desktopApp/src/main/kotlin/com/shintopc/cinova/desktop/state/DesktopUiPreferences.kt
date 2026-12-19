package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.storage.KeyValueStoreProvider

@Stable
class DesktopUiPreferences(
    private val prefsProvider: () -> KeyValueStoreProvider? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.prefs else null
    },
) {
    companion object {
        const val STORE_NAME = "desktop_ui"
        private const val KEY_SIDEBAR_COLLAPSED = "sidebar_collapsed"
        private const val KEY_ANIMATIONS_ENABLED = "animations_enabled"
        private const val KEY_COMPACT_DENSITY = "compact_density"
        private const val KEY_DEFAULT_ROUTE = "default_route"
        private const val KEY_DEFAULT_SPEED = "player_default_speed"
        private const val KEY_DEFAULT_AUDIO_LANG = "player_default_audio_lang"
        private const val KEY_DEFAULT_SUB_LANG = "player_default_sub_lang"
        private const val KEY_SUB_FONT_SIZE = "player_sub_font_size"
        private const val KEY_DEFAULT_ASPECT = "player_default_aspect"
        private const val KEY_AUTOPLAY_NEXT = "player_autoplay_next"
        private const val KEY_SHOW_NEXT_PROMPT = "player_show_next_prompt"
        private const val KEY_MAX_CONCURRENT_DOWNLOADS = "downloads_max_concurrent"
    }

    var sidebarCollapsed by mutableStateOf(false)
        private set

    var animationsEnabled by mutableStateOf(true)
        private set

    var compactDensity by mutableStateOf(false)
        private set

    var defaultRoute by mutableStateOf(DesktopRoute.HOME)
        private set

    var defaultPlaybackSpeed by mutableStateOf(1.0)
        private set

    var defaultAudioLanguage by mutableStateOf("")
        private set

    var defaultSubtitleLanguage by mutableStateOf("")
        private set

    var subtitleFontSize by mutableStateOf(44)
        private set

    var defaultAspectRatio by mutableStateOf("auto")
        private set

    var autoplayNextEpisode by mutableStateOf(false)
        private set

    var showNextEpisodePrompt by mutableStateOf(true)
        private set

    var maxConcurrentDownloads by mutableStateOf(2)
        private set

    fun load() {
        val store = prefsProvider()?.store(STORE_NAME) ?: return
        sidebarCollapsed = store.getString(KEY_SIDEBAR_COLLAPSED)?.toBooleanStrictOrNull() ?: false
        animationsEnabled = store.getString(KEY_ANIMATIONS_ENABLED)?.toBooleanStrictOrNull() ?: true
        compactDensity = store.getString(KEY_COMPACT_DENSITY)?.toBooleanStrictOrNull() ?: false
        val savedRoute = store.getString(KEY_DEFAULT_ROUTE)
        defaultRoute = DesktopRoute.entries.firstOrNull { it.name == savedRoute } ?: DesktopRoute.HOME
        defaultPlaybackSpeed = store.getString(KEY_DEFAULT_SPEED)?.toDoubleOrNull()?.coerceIn(0.5, 2.0) ?: 1.0
        defaultAudioLanguage = store.getString(KEY_DEFAULT_AUDIO_LANG).orEmpty()
        defaultSubtitleLanguage = store.getString(KEY_DEFAULT_SUB_LANG).orEmpty()
        subtitleFontSize = store.getString(KEY_SUB_FONT_SIZE)?.toIntOrNull()?.coerceIn(16, 96) ?: 44
        defaultAspectRatio = store.getString(KEY_DEFAULT_ASPECT).orEmpty().ifBlank { "auto" }
        autoplayNextEpisode = store.getString(KEY_AUTOPLAY_NEXT)?.toBooleanStrictOrNull() ?: false
        showNextEpisodePrompt = store.getString(KEY_SHOW_NEXT_PROMPT)?.toBooleanStrictOrNull() ?: true
        maxConcurrentDownloads = store.getString(KEY_MAX_CONCURRENT_DOWNLOADS)?.toIntOrNull()?.coerceIn(1, 4) ?: 2
    }

    fun toggleSidebar() = updateSidebarCollapsed(!sidebarCollapsed)

    fun updateSidebarCollapsed(collapsed: Boolean) {
        sidebarCollapsed = collapsed
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_SIDEBAR_COLLAPSED, collapsed.toString())
    }

    fun updateAnimationsEnabled(enabled: Boolean) {
        animationsEnabled = enabled
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_ANIMATIONS_ENABLED, enabled.toString())
    }

    fun updateCompactDensity(compact: Boolean) {
        compactDensity = compact
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_COMPACT_DENSITY, compact.toString())
    }

    fun updateDefaultRoute(route: DesktopRoute) {
        defaultRoute = route
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_ROUTE, route.name)
    }

    fun updateDefaultPlaybackSpeed(speed: Double) {
        val clamped = speed.coerceIn(0.5, 2.0)
        defaultPlaybackSpeed = clamped
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_SPEED, clamped.toString())
    }

    fun updateDefaultAudioLanguage(lang: String) {
        defaultAudioLanguage = lang.trim()
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_AUDIO_LANG, defaultAudioLanguage)
    }

    fun updateDefaultSubtitleLanguage(lang: String) {
        defaultSubtitleLanguage = lang.trim()
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_SUB_LANG, defaultSubtitleLanguage)
    }

    fun updateSubtitleFontSize(size: Int) {
        val clamped = size.coerceIn(16, 96)
        subtitleFontSize = clamped
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_SUB_FONT_SIZE, clamped.toString())
    }

    fun updateDefaultAspectRatio(ratio: String) {
        defaultAspectRatio = ratio.ifBlank { "auto" }
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_ASPECT, defaultAspectRatio)
    }

    fun updateAutoplayNextEpisode(enabled: Boolean) {
        autoplayNextEpisode = enabled
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_AUTOPLAY_NEXT, enabled.toString())
    }

    fun updateShowNextEpisodePrompt(enabled: Boolean) {
        showNextEpisodePrompt = enabled
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_SHOW_NEXT_PROMPT, enabled.toString())
    }

    fun updateMaxConcurrentDownloads(value: Int) {
        val clamped = value.coerceIn(1, 4)
        maxConcurrentDownloads = clamped
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_MAX_CONCURRENT_DOWNLOADS, clamped.toString())
    }
}
