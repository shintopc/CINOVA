/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.text

/**
 * R15: the pattern tables live in objects, and an object's patterns compile on first touch. The
 * first touch used to be a card being composed (release tags under a poster, audio-language
 * chips, Yumix feed rules) — on the main thread, during pager prefetch. The ANR trace from the
 * Xiaomi showed exactly that (`Pattern.compile` under `LazyLayoutPinnableItem`). Touching them
 * here, on the startup background thread, moves that one-time cost off the UI.
 */
object RegexWarmup {
    @Volatile var done = false
        private set

    fun run() {
        if (done) return
        // Each reference forces the object's static initialiser (its Regex constants) to run now.
        listOf<Any>(
            com.shintopc.cinova.online.ReleaseTags,
            com.shintopc.cinova.online.AudioLanguages,
            com.shintopc.cinova.online.SourceFacts,
            com.shintopc.cinova.online.EpisodeMatcher,
            com.shintopc.cinova.ui.screens.online.YumixFeed,
            com.shintopc.cinova.stream.LinkHosts,
            com.shintopc.cinova.stream.WebPageExtractor,
            com.shintopc.cinova.ui.components.Kana,
        ).forEach { it.hashCode() }
        // Every other class that holds a pattern constant (kept complete by RegexGuardTest).
        val loader = RegexWarmup::class.java.classLoader
        for (name in CLASSES) runCatching { Class.forName(name, true, loader) }
        // A real parse, so lazily built members are ready too.
        runCatching { com.shintopc.cinova.online.ReleaseTags.parse("Show S01E01 1080p WEB-DL HEVC x265 DDP5.1 Dual Audio") }
        runCatching { com.shintopc.cinova.ui.components.Kana.forTitle("Home") }
        done = true
    }

    /** JVM names of the classes whose static initialiser compiles patterns. */
    val CLASSES: List<String> = listOf(
        "com.shintopc.cinova.online.TitleDedupe",
        "com.shintopc.cinova.sources.novel.NovelSiteCheck",
        "com.shintopc.cinova.sources.manga.MangaChapterOrder",
        "com.shintopc.cinova.adchain.AdChainPages",
        "com.shintopc.cinova.sources.novel.NovelText",
        "com.shintopc.cinova.sources.novel.NovelSources",
        "com.shintopc.cinova.adchain.AdChainDestinations",
        // UI classes first: a screen's first composition is what touches them.
        "com.lagradost.cloudstream3.ui.home.HomeViewModelKt",
        "com.shintopc.cinova.ui.components.ErrorHelp",
        "com.shintopc.cinova.ui.components.SearchSuggestKt",
        "com.shintopc.cinova.ui.screens.home.HomeOnlineKt",
        "com.shintopc.cinova.ui.screens.music.MusicMixKt",
        "com.shintopc.cinova.ui.screens.music.MusicScreenKt",
        "com.shintopc.cinova.ui.screens.online.OnlineHomeHeroKt",
        "com.shintopc.cinova.ui.screens.online.YumixFeed",
        "com.shintopc.cinova.ui.screens.online.YumixFeed\$Category",
        "com.shintopc.cinova.online.web.WebDownloads\$Holder",
        "com.shintopc.cinova.ui.screens.online.YumixFilterKt",
        "com.shintopc.cinova.ui.screens.settings.SettingsCatalogKt",
        "com.shintopc.cinova.ui.screens.stream.StreamPlaylistUiKt",
        "com.shintopc.cinova.ui.screens.stream.StreamScreenKt",
        "com.shintopc.cinova.ui.screens.watch.StreamWatch",
        "com.shintopc.cinova.ui.screens.watch.StreamWatchPanelKt",
        "com.shintopc.cinova.ui.screens.watch.WatchKind",
        "com.shintopc.cinova.update.ui.UpdateFormatKt",
        "com.lagradost.cloudstream3.extractors.VidSrcExtractorKt",
        "com.lagradost.cloudstream3.network.DdosGuardKillerKt",
        "com.lagradost.cloudstream3.plugins.PluginManager",
        "com.lagradost.cloudstream3.plugins.RepositoryManagerKt",
        "com.shintopc.cinova.data.repository.MediaRepositoryKt",
        "com.shintopc.cinova.diagnostics.CrashLog",
        "com.shintopc.cinova.lyrics.LrcParser",
        "com.shintopc.cinova.lyrics.LyricsKt",
        "com.shintopc.cinova.lyrics.TrackDetailsRepositoryKt",
        "com.shintopc.cinova.network.SmartDnsKt",
        "com.shintopc.cinova.notify.FcmPlan",
        "com.shintopc.cinova.online.AudioLanguages",
        "com.shintopc.cinova.online.meta.TitleFacts",
        "com.shintopc.cinova.online.EpisodeMatcherKt",
        "com.shintopc.cinova.online.ExtensionFormats",
        "com.shintopc.cinova.online.ExtensionManagerKt",
        "com.shintopc.cinova.online.ExtensionMarketKt",
        "com.shintopc.cinova.online.ExtensionModelsKt",
        "com.shintopc.cinova.online.ExtensionScanner",
        "com.shintopc.cinova.online.ExtensionScannerKt",
        "com.shintopc.cinova.online.OnlinePlaybackKt",
        "com.shintopc.cinova.online.OnlineSessionKt",
        "com.shintopc.cinova.online.OnlineRepositoryKt",
        "com.shintopc.cinova.online.ReleaseTags",
        "com.shintopc.cinova.online.SearchRankerKt",
        "com.shintopc.cinova.online.SourceFacts",
        "com.shintopc.cinova.online.UrlFixKt",
        "com.shintopc.cinova.online.anime.AnimeIdsKt",
        "com.shintopc.cinova.online.download.DownloadNaming",
        "com.shintopc.cinova.online.download.DownloadNamingKt",
        "com.shintopc.cinova.online.download.ExternalDownloaderKt",
        "com.shintopc.cinova.online.download.HlsDownloaderKt",
        "com.shintopc.cinova.online.download.OnlineDownloads",
        "com.shintopc.cinova.online.subtitles.SubDLKt",
        "com.shintopc.cinova.online.subtitles.SubSourceKt",
        "com.shintopc.cinova.online.subtitles.SubtitleArchiveKt",
        "com.shintopc.cinova.cast.SrtToVtt",
        "com.shintopc.cinova.online.subtitles.SubtitleHubKt",
        "com.shintopc.cinova.online.web.AdFilter",
        "com.shintopc.cinova.stream.TeraBoxApi", // B-29 jsToken pattern
        "com.shintopc.cinova.stream.DiskWalaApi", // B-30 share id pattern
        "com.shintopc.cinova.online.ExtensionPopups", // ADR-014 classifier words (first touch is a window check on main)
        "com.shintopc.cinova.online.ExtensionCheckWindows", // ADR-059 check-window words (first touch is a window check on main)
        "com.shintopc.cinova.scrobble.ScrobbleRulesKt",
        "com.shintopc.cinova.scrobble.TrackNames",
        "com.shintopc.cinova.sources.UniversalAdd",
        "com.shintopc.cinova.sources.UniversalAddKt",
        "com.shintopc.cinova.sources.drama.DramaHealth",
        "com.shintopc.cinova.sources.drama.DramaHealthKt",
        "com.shintopc.cinova.sources.drama.OnShortCatalogKt",
        "com.shintopc.cinova.sources.drama.YumeiroDrama",
        "com.shintopc.cinova.sources.classics.YumeiroClassicsProvider", // OWN-9 adult words, ids, query cleaning
        "com.shintopc.cinova.sources.anime.YumeiroAnimeProvider", // ANIME-1 series / adult / title filters
        "com.shintopc.cinova.sources.anime.AnimeRx", // ANIME-1 id / series / adult / title patterns
        "com.shintopc.cinova.sources.manga.MangaTlPlan", // F-11 bubble filter (first touch is the reader)
        "com.shintopc.cinova.online.telegram.TelegramPublicKt", // F-02 public post / channel name
        "com.shintopc.cinova.sources.js.JsBridgeKt",
        "com.shintopc.cinova.sources.js.JsProvidersKt",
        "com.shintopc.cinova.sources.js.JsUnpacker",
        "com.shintopc.cinova.sources.servers.TreeProviderKt",
        "com.shintopc.cinova.sources.stremio.StremioProviderKt",
        "com.shintopc.cinova.sources.tachiyomi.AniyomiProviderKt",
        "com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensionsKt",
        "com.shintopc.cinova.stream.EpgGuide",
        "com.shintopc.cinova.stream.AdFilterDataSource",
        "com.shintopc.cinova.stream.HlsAdFilter",
        "com.shintopc.cinova.stream.IncomingMediaKt",
        "com.shintopc.cinova.stream.KvsPlayer",
        "com.shintopc.cinova.stream.LinkHostsKt",
        "com.shintopc.cinova.stream.LinkHosts", // T-1 info-hash patterns
        "com.shintopc.cinova.stream.torrent.TorrentPlan", // B-31 info-hash, episode in file names
        "com.shintopc.cinova.stream.LiveCountry", // Live TV country filter
        "com.shintopc.cinova.stream.LiveFindKt", // LIVE-1 Live TV channel and country search
        "com.shintopc.cinova.online.web.SiteMetaKt", // WEB-ADD-1 site name and icon from the page
        "com.shintopc.cinova.profiles.Profiles", // F-19 answer normalising
        "com.shintopc.cinova.stream.M3uParser",
        "com.shintopc.cinova.stream.PlaylistMarketKt",
        "com.shintopc.cinova.stream.PlaylistStoreKt",
        "com.shintopc.cinova.stream.SubtitleSniffer",
        "com.shintopc.cinova.stream.WebPageExtractor",
        "com.shintopc.cinova.stream.WebPageExtractorKt",
        "com.shintopc.cinova.subtitles.OnlineSubtitlesKt",
        "com.shintopc.cinova.subtitles.SubtitleSitesProviderKt",
        "com.shintopc.cinova.update.GitHubReleaseClientKt",
        "com.shintopc.cinova.update.UpdateManagerKt",
        "com.shintopc.cinova.web.WebMediaProxyKt",
        "com.shintopc.cinova.youtube.YouTubePlaybackKt",
        "com.shintopc.cinova.youtube.YtCookiePaste",
        "com.shintopc.cinova.youtube.YtDiscoveryKt",
        "com.shintopc.cinova.youtube.YtWatchKt",
        "com.shintopc.cinova.youtube.music.YmParser",
        "com.shintopc.cinova.youtube.music.YmParserKt",
        "com.shintopc.cinova.youtube.music.YtMusicApi",
        "eu.kanade.tachiyomi.animesource.model.Video",
    )
}
