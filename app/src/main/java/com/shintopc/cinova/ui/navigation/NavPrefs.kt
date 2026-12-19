/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.navigation

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings → Navigation bar: which tabs the bottom bar shows.
 *
 * Four tabs by default (Home, Music, Videos, Library). Music, Videos and Library can be hidden
 * (they stay one tap away on Home), and up to three shortcuts can be added (any feature: Yumix,
 * YouTube, YouTube Music, Mix, Manga, Live TV, Websites, Downloads, My List, History, Extensions,
 * Market, Sources, Source health, Search, Equalizer, Watch together, Inbox, Settings…), so the
 * bar (icon plus short label, NAV-BAR-2) holds 3 to 7 items. Home is
 * always first and can't be removed: it is where everything else is reachable from.
 */
object NavPrefs {
    const val MIN_ITEMS = 3
    const val MAX_ITEMS = 7
    const val MAX_SHORTCUTS = 3
    const val SHORTCUT_PREFIX = "shortcut:"

    /** A shortcut the user can pin to the bar; tapping it opens that page. */
    enum class Shortcut(val id: String, val label: String, val detail: String, val item: BottomNavItem, val newer: Boolean = false) {
        LIVE("live", "Live TV", "Channels and your playlists", nav("live", "Live", Icons.Filled.LiveTv, Icons.Outlined.LiveTv)),
        DOWNLOADS("downloads", "Downloads", "Everything saved for offline", nav("downloads", "Saved", Icons.Filled.Download, Icons.Outlined.Download)),
        EXTENSIONS("extensions", "Extensions", "Install and manage extensions", nav("extensions", "Exts", Icons.Filled.Extension, Icons.Outlined.Extension)),
        SOURCES("sources", "Sources", "Repositories, health and sites", nav("sources", "Sources", Icons.Filled.Hub, Icons.Outlined.Hub)),
        SEARCH("search", "Search", "Search every extension at once", nav("search", "Search", Icons.Filled.Search, Icons.Outlined.Search)),
        WEBSITES("websites", "Websites", "Play videos from sites you saved", nav("websites", "Sites", Icons.Filled.Language, Icons.Outlined.Language)),
        YUMIX("yumix", "Cinova", "Anime, movies and shows from your extensions", nav("yumix", "Cinova", com.shintopc.cinova.ui.components.YumixLogo.Filled, com.shintopc.cinova.ui.components.YumixLogo.Icon)),
        MY_LIST("mylist", "My List", "Titles you saved in Yumix", nav("mylist", "My List", Icons.Filled.Bookmarks, Icons.Outlined.Bookmarks)),
        HISTORY("history", "History", "Continue what you were watching", nav("history", "History", Icons.Filled.History, Icons.Outlined.History)),
        MARKET("market", "Extension market", "Find and install new extensions", nav("market", "Market", Icons.Filled.Storefront, Icons.Outlined.Storefront)),
        HEALTH("health", "Source health", "Which sources work right now", nav("health", "Health", Icons.Filled.MonitorHeart, Icons.Outlined.MonitorHeart)),
        WATCH_TOGETHER("watch_together", "Watch together", "Watch in sync with friends", nav("watch_together", "Together", Icons.Filled.Groups, Icons.Outlined.Groups)),
        SETTINGS("settings", "Settings", "Every option in one place", nav("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)),
        TORRENT_HUB("torrent_hub", "Torrent Hub", "Search and stream torrents", nav("torrent_hub", "Torrents", Icons.Filled.Hub, Icons.Outlined.Hub)),
        // OL-10 (owner): the newer pages can be pinned too (shown only with NAV_MORE_DESTINATIONS).
        PROFILES("profiles", "Profiles", "Who's watching, PIN, 18+ per person", nav("profiles", "Profiles", Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle), newer = true),
        STATS("stats", "Your statistics", "Streaks, totals and the activity map", nav("stats", "Stats", Icons.Filled.Insights, Icons.Outlined.Insights), newer = true),
        UPCOMING("upcoming", "Airing soon", "New episodes of what you follow", nav("upcoming", "Airing", Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth), newer = true),
        TRACKING("tracking", "Tracking", "AniList and MyAnimeList sync", nav("tracking", "Tracking", Icons.Filled.TrackChanges, Icons.Outlined.TrackChanges), newer = true),
        ;
        companion object {
            fun of(id: String?): Shortcut? = entries.firstOrNull { it.id == id }
            /** OL-10: what Settings -> Navigation bar offers (the newer ones only with their flags on). */
            fun offered(): List<Shortcut> = entries.filter { s ->
                !s.newer || (com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.NAV_MORE_DESTINATIONS) &&
                    (s != STATS || com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.PROFILE_STATS)))
            }
        }
    }

    data class Config(
        /** Routes of the main tabs that are shown, in bar order (Home always first). */
        val tabs: List<String> = DEFAULT_TABS,
        val shortcuts: List<Shortcut> = DEFAULT_SHORTCUTS,
    ) {
        val size get() = tabs.size + shortcuts.size
    }

    private val KNOWN_TABS = bottomNavItems.map { it.route }
    private val DEFAULT_TABS = listOf(Screen.Home.route, Screen.Videos.route)
    private val DEFAULT_SHORTCUTS = listOf(Shortcut.LIVE, Shortcut.TORRENT_HUB)
    private const val PREFS = "yu_nav"
    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config.asStateFlow()
    @Volatile private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val tabs = if (p.contains("tabs")) p.getString("tabs", null)?.split(',')?.filter { it.isNotBlank() }.orEmpty() else DEFAULT_TABS
        val shortcuts = if (p.contains("shortcuts")) p.getString("shortcuts", null)?.split(',')?.mapNotNull { Shortcut.of(it) }.orEmpty() else DEFAULT_SHORTCUTS
        _config.value = sanitize(Config(tabs = tabs, shortcuts = shortcuts))
        loaded = true
    }

    /** Keeps Home first, only known tabs in their usual order, at most three shortcuts, 3–7 items. */
    internal fun sanitize(c: Config): Config {
        val known = KNOWN_TABS
        val tabs = (listOf(Screen.Home.route) + c.tabs.filter { it in known && it != Screen.Home.route }).distinct()
            .sortedBy { known.indexOf(it) }
        val shortcuts = c.shortcuts.distinct().take(MAX_SHORTCUTS).take((MAX_ITEMS - tabs.size).coerceAtLeast(0))
        if (tabs.size + shortcuts.size < MIN_ITEMS) {
            // Too few: bring hidden tabs back in their usual order until the bar has three.
            val back = known.filter { it !in tabs }.take(MIN_ITEMS - tabs.size - shortcuts.size)
            return Config((tabs + back).sortedBy { known.indexOf(it) }, shortcuts)
        }
        return Config(tabs, shortcuts)
    }

    fun setTab(context: Context, route: String, shown: Boolean): Boolean {
        val c = _config.value
        val next = if (shown) c.copy(tabs = c.tabs + route) else c.copy(tabs = c.tabs - route)
        return commit(context, next)
    }

    fun setShortcut(context: Context, shortcut: Shortcut, shown: Boolean): Boolean {
        val c = _config.value
        val next = if (shown) c.copy(shortcuts = c.shortcuts + shortcut) else c.copy(shortcuts = c.shortcuts - shortcut)
        return commit(context, next)
    }

    fun reset(context: Context) { commit(context, Config()) }

    /** False when the change would break the 3–6 rule (the caller explains why). */
    private fun commit(context: Context, next: Config): Boolean {
        if (next.size !in MIN_ITEMS..MAX_ITEMS || next.shortcuts.size > MAX_SHORTCUTS) return false
        val clean = sanitize(next)
        _config.value = clean
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("tabs", clean.tabs.joinToString(","))
            .putString("shortcuts", clean.shortcuts.joinToString(",") { it.id })
            .apply()
        return true
    }

    /** The main tabs to show (pager pages), in order. */
    fun tabItems(c: Config): List<BottomNavItem> = bottomNavItems.filter { it.route in c.tabs }

    /** Everything on the bar: main tabs, then pinned shortcuts. */
    fun barItems(c: Config): List<BottomNavItem> = tabItems(c) + c.shortcuts.map { it.item }

    private fun nav(id: String, label: String, sel: androidx.compose.ui.graphics.vector.ImageVector, unsel: androidx.compose.ui.graphics.vector.ImageVector) =
        BottomNavItem(SHORTCUT_PREFIX + id, label, sel, unsel, "nav_shortcut_$id")
}
