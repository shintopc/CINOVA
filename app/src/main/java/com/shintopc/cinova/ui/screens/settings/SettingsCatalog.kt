/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

// Precompiled once (never during composition, scrolling or per call): see docs/STABILITY-R15.md.
private val RX_SETTINGSCATALOG_1 = Regex("\\s+")

/**
 * The shape of Settings: a short home page of groups, each holding a few categories. A category
 * either opens its own page inside Settings ([route] == null) or jumps to an existing screen
 * ([route] is the key handled by `onOpenPage`). Plain data so ordering and search are unit-tested.
 */
object SettingsCatalog {

    /**
     * FINAL-47 (owner, 2026-11-20): one subject per group and per page. Profiles on Profiles,
     * download things on Downloads, video and music apart. Before, Profiles and Private downloads
     * were inside Privacy, video quality was inside "Audio quality & sound", subtitles and 18+
     * shared "Online videos", lyrics sat in Tracking and torrent streaming in Network.
     */
    enum class Group(val label: String) {
        YOU("You"),
        VIDEO("Video"),
        DOWNLOADS("Downloads & library"),
        SOURCES("Sources & accounts"),
        SYSTEM("System"),
        ABOUT("Help & about"),
    }

    enum class Category(
        val group: Group,
        val title: String,
        val summary: String,
        /** Extra words people search for that aren't in the title or summary. */
        val keywords: List<String>,
        /** Key for an existing screen (see SettingsScreen's onOpenPage); null = page inside Settings. */
        val route: String? = null,
        /**
         * R17 (G9 S23): the names of the switches and actions on the page, so typing a setting's
         * own name finds its page. Before, 42 of 51 setting names found nothing (every word had to
         * be in the title, summary or keywords). `SettingsSearchCoverageTest` fails when a switch
         * is added without its name here.
         */
        val settings: List<String> = emptyList(),
    ) {
        PROFILES(Group.YOU, "Profiles", "",
            listOf("profile", "who's watching", "kids", "family", "child", "pin", "user", "switch", "people", "adult", "nsfw", "18"),
            settings = listOf("Add profile", "Show 18+ content", "Keep 18+ activity private")),
        STATS(Group.YOU, "Your statistics", "",
            listOf("stats", "streak", "activity", "totals", "milestones", "insights", "wrapped"), route = "stats"),
        APPEARANCE(Group.YOU, "Look & feel", "",
            listOf("theme", "dark", "light", "amoled", "colour", "color", "accent", "ambient", "appearance"),
            settings = listOf("Pure black (AMOLED)", "Ambient colour from artwork", "Backdrop", "Your photo", "Intensity")),
        NAVIGATION(Group.YOU, "Navigation bar", "",
            listOf("bottom bar", "tabs", "taskbar", "nav", "shortcut", "menu", "dock"),
            settings = listOf("Reset to default")),

        PLAYER(Group.VIDEO, "Video player", "",
            listOf("video", "pip", "floating", "minimize", "background", "volume", "boost", "louder", "stats for nerds", "controls", "buttons", "customize"),
            settings = listOf("Background play", "Picture-in-picture", "Volume boost up to 200 %", "Back button while a video plays", "Player info overlay",
                "Player controls", "Buttons on the bar", "Previous and next video", "Rewind and forward 10 s", "Fullscreen button")),
        VIDEO_QUALITY(Group.VIDEO, "Video quality & playback", "",
            listOf("video", "resolution", "1080p", "720p", "dub", "sub", "renderer", "external player", "vlc", "mx player", "upscale", "torrent", "magnet", "denoise", "de-blur", "sharpen"),
            settings = listOf("Default quality", "Default audio", "Default speed", "Resume playback", "Video decoder", "Video renderer", "Anime4K enhancement", "Anime4K preset",
                "Default player", "Torrent streaming", "TorrServer")),
        SUBTITLES(Group.VIDEO, "Subtitles & intros", "",
            listOf("cc", "captions", "subs", "opensubtitles", "subdl", "subsource", "language", "aniskip", "introdb", "intro", "outro", "opening", "ending"),
            settings = listOf("Captions on by default", "Subtitle style", "Subtitle search language", "Skip intro & outro", "Skip automatically")),

        DOWNLOADS(Group.DOWNLOADS, "Downloads", "",
            listOf("offline", "storage", "quality", "delete", "save", "1dm", "adm", "download manager", "external", "private", "vault", "hidden downloads"),
            settings = listOf("Ask before each download", "Permanent by default", "Save YouTube and link downloads to phone", "Show tips on the Downloads page",
                "Hide the Private entry")),

        ADD_SOURCE(Group.SOURCES, "Add Source", "",
            listOf("add source", "directory", "discover", "cloudstream", "stremio", "skystream", "vega", "nuvio", "aniyomi", "mihon", "mangayomi", "repository"), route = "add_source"),
        MY_SOURCES(Group.SOURCES, "My Sources", "",
            listOf("my sources", "manage", "sync", "update", "repositories", "addons", "remove", "enable", "disable"), route = "my_sources"),
        SOURCES(Group.SOURCES, "Sources", "",
            listOf("extensions", "repo", "repository", "addon", "jellyfin", "plex", "emby", "dlna", "smb", "webdav", "mangayomi",
                "script repos", "javascript", "cloudstream", "providers", "vega", "nuvio", "hikari", "zangetsu"), route = "sources"),
        SOURCE_STATUS(Group.SOURCES, "Source status", "",
            listOf("health", "broken", "working", "check"), route = "health"),
        WEBSITES(Group.SOURCES, "Websites", "",
            listOf("websites", "sites", "browser", "web", "link", "ad block", "ads", "pop-up", "popup", "short link", "shortener"), route = "websites"),
        TRACKING(Group.SOURCES, "Tracking", "",
            listOf("anilist", "mal", "myanimelist", "kitsu", "trakt", "simkl", "sync", "list", "progress", "account", "scrobble"), route = "tracking",
            settings = listOf("Scrobble what I play", "Last.fm", "Tracking V2")),
        TOGETHER(Group.SOURCES, "Watch together", "",
            listOf("party", "sync", "friends", "share"), route = "together"),

        BACKGROUND(Group.SYSTEM, "Background & battery", "",
            listOf("battery", "doze", "worker", "auto start", "autostart", "killed", "optimisation", "optimization"),
            settings = listOf("Background checks", "Wi-Fi only")),
        NETWORK(Group.SYSTEM, "Network", "",
            listOf("dns", "doh", "vpn", "blocked", "proxy", "socks", "cloudflare", "quad9", "internet"),
            settings = listOf("Get around blocked sites automatically", "Only when system DNS fails", "Automatic DNS fallback")),
        WEB_SERVER(Group.SYSTEM, "Web server", "",
            listOf("web", "browser", "lan", "wifi", "server", "tv", "pc", "windows", "qr", "pin", "http", "local"),
            settings = listOf("Enable local web server", "Require PIN to connect", "Auto-select free port if busy", "Share local device library")),
        PRIVACY(Group.SYSTEM, "Privacy & security", "",
            listOf("lock", "fingerprint", "biometric", "incognito", "history", "clear", "cache", "permissions", "recents", "pop-up", "popup", "popups", "extensions", "block"),
            settings = listOf("Incognito", "Lock CINOVA", "Hide content in recents", "Pop-ups from extensions", "Clear watch history", "Clear 18+ history", "Clear listening history", "Clear search history", "Clear notifications", "Clear cache", "All app permissions")),
        BACKUP(Group.SYSTEM, "Backup & restore", "",
            listOf("export", "import", "restore", "transfer", "phone"), route = "backup",
            settings = listOf("Back up automatically", "Save loaded pages on the phone", "Reset settings", "Erase everything")),

        UPDATES(Group.ABOUT, "App updates", "",
            listOf("update", "version", "release", "changelog", "beta")),
        SETUP(Group.ABOUT, "Setup guide", "",
            listOf("onboarding", "tour", "explore", "welcome", "start", "checklist", "getting started"), route = "setup"),
        GUIDE(Group.ABOUT, "User guide", "",
            listOf("help", "how to", "tutorial", "faq", "manual"), route = "guide"),
        CRASHES(Group.ABOUT, "Crash reports", "",
            listOf("crash", "log", "logs", "bug", "error", "freeze", "anr", "report", "diagnostics")),
        ABOUT(Group.ABOUT, "About & developer", "",
            listOf("github", "license", "credits", "social", "contact", "shintopc")),
    }

    fun byGroup(): List<Pair<Group, List<Category>>> =
        Group.entries.map { g -> g to Category.entries.filter { it.group == g } }.filter { it.second.isNotEmpty() }

    /**
     * Categories matching every word of [query] (title, summary or keywords; case-insensitive), best
     * matches first: title hits rank above summary hits, which rank above keyword-only hits.
     */
    fun search(query: String): List<Category> {
        val words = query.trim().lowercase().split(RX_SETTINGSCATALOG_1).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return Category.entries.mapNotNull { c ->
            val title = c.title.lowercase()
            val summary = c.summary.lowercase()
            val keys = (c.keywords + c.settings).joinToString(" ").lowercase()
            var score = 0
            for (w in words) {
                score += when {
                    title.contains(w) -> 3
                    summary.contains(w) -> 2
                    keys.contains(w) -> 1
                    else -> return@mapNotNull null
                }
            }
            c to score
        }.sortedWith(compareByDescending<Pair<Category, Int>> { it.second }.thenBy { it.first.ordinal }).map { it.first }
    }

    fun fromName(name: String?): Category? = Category.entries.firstOrNull { it.name == name }
}
