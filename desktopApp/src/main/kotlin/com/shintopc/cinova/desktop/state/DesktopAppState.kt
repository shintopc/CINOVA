package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.downloads.CinovaDownloadManager
import com.shintopc.cinova.downloads.DownloadRepository
import com.shintopc.cinova.downloads.DownloadStorageManager
import com.shintopc.cinova.sources.extractor.ExtractorResult
import com.shintopc.cinova.sources.extractor.JvmExtractorEngine
import com.shintopc.cinova.sources.javascript.GraalJsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.sources.repository.InstalledPluginLoader
import com.shintopc.cinova.sources.repository.PluginLoadReport
import com.shintopc.cinova.sources.repository.ScriptRepoSynchronizer
import com.shintopc.cinova.sources.repository.ScriptRepositoryManager
import com.shintopc.cinova.sources.stremio.StremioCinovaSource
import com.shintopc.cinova.sources.torrent.AnimeToshoTorrentProvider
import com.shintopc.cinova.sources.torrent.InternetArchiveTorrentProvider
import com.shintopc.cinova.sources.torrent.KnabenTorrentProvider
import com.shintopc.cinova.sources.torrent.NyaaTorrentProvider
import com.shintopc.cinova.sources.torrent.SubsPleaseTorrentProvider
import com.shintopc.cinova.sources.torrent.ThePirateBayTorrentProvider
import com.shintopc.cinova.sources.torrent.TorrentSearchEngine
import com.shintopc.cinova.sources.torrent.TorrentsCsvTorrentProvider
import com.shintopc.cinova.sources.torrent.YtsTorrentProvider
import com.shintopc.cinova.stream.IptvPlaylistStore

data class DesktopMediaItem(
    val id: String,
    val title: String,
    val category: String,
    val year: Int,
    val rating: String,
    val badge: String,
    val accent: Color,
    val progress: Float? = null,
    val description: String = "",
    val posterUrl: String? = null,
    val sourceId: String? = null,
    val ecosystem: CinovaEcosystem? = null,
    val mediaRef: CinovaMedia? = null,
)

@Stable
class DesktopAppState(
    playlistStoreProvider: () -> IptvPlaylistStore? = { DesktopNetwork.playlistStoreOrNull() },
) {
    var currentRoute by mutableStateOf(DesktopRoute.HOME)
        private set

    var searchQuery by mutableStateOf("")
        private set

    var selectedItem by mutableStateOf<DesktopMediaItem?>(null)
        private set

    val ecosystemAccess: EcosystemAccessController = EcosystemAccessController(
        onEcosystemChanged = { id, enabled ->
            id.cinovaEcosystem?.let { eco ->
                orchestrator.setEcosystemEnabled(eco, enabled)
            }
            orchestrator.clearCache()
            if (!enabled) {
                when (id) {
                    EcosystemId.STREMIO -> addons.clearLoaded()
                    EcosystemId.IPTV -> liveTv.clearLoaded()
                    EcosystemId.SMB -> smb.clearLoaded()
                    else -> Unit
                }
                if (id == EcosystemId.NUVIO || id == EcosystemId.VEGA || id == EcosystemId.ZANGETSU || id == EcosystemId.SKYSTREAM) {
                    syncInstalledPlugins()
                }
                if (id == EcosystemId.VEGA || id == EcosystemId.ZANGETSU || id == EcosystemId.STREMIO) {
                    discovery.clearFeeds()
                    mediaDetails.clearCaches()
                    discovery.loadHomeFeeds(force = true)
                }
            } else {
                if (id == EcosystemId.NUVIO || id == EcosystemId.VEGA || id == EcosystemId.ZANGETSU || id == EcosystemId.SKYSTREAM) {
                    syncInstalledPlugins()
                }
                if (id == EcosystemId.VEGA || id == EcosystemId.ZANGETSU || id == EcosystemId.STREMIO) {
                    discovery.loadHomeFeeds(force = true)
                }
            }
        },
    )
    val liveTv: LiveTvController = LiveTvController(
        storeProvider = playlistStoreProvider,
        isEnabledProvider = { ecosystemAccess.isEnabled(EcosystemId.IPTV) },
    )
    val playback = DesktopPlaybackController()
    val library = DesktopLibraryController()
    val profiles = DesktopProfilesController(
        onProfileSwitched = {
            if (DesktopStorage.isInitialized()) DesktopStorage.reloadProfileStores()
            library.refresh()
            mediaDetails.dismissNextEpisodePrompt()
        },
    )
    val extractor = JvmExtractorEngine()
    val jsRuntime = GraalJsRuntimeEngine(extractorEngine = extractor, logger = DesktopStorage.logger)
    val orchestrator = CinovaSourceOrchestrator()
    val repositoryManager: ScriptRepositoryManager? by lazy {
        if (DesktopStorage.isInitialized()) ScriptRepositoryManager(DesktopStorage.paths, DesktopStorage.logger) else null
    }
    val repoSynchronizer: ScriptRepoSynchronizer? by lazy {
        val mgr = repositoryManager ?: return@lazy null
        ScriptRepoSynchronizer(
            paths = DesktopStorage.paths,
            repositoryManager = mgr,
            httpClientProvider = { DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider() },
            logger = DesktopStorage.logger,
        )
    }
    private var pluginLoader: InstalledPluginLoader? = null
    private val stremioSourceIds = mutableSetOf<String>()

    val addons: DesktopAddonsController = DesktopAddonsController(
        onAddonsChanged = ::syncStremioSources,
        isEnabledProvider = { ecosystemAccess.isEnabled(EcosystemId.STREMIO) },
    )
    val smb: DesktopSmbController = DesktopSmbController(
        isEnabledProvider = { ecosystemAccess.isEnabled(EcosystemId.SMB) },
    )
    val uiPrefs = DesktopUiPreferences()
    val shortcuts = DesktopShortcutsController()
    val discovery: DesktopDiscoveryController = DesktopDiscoveryController(
        orchestratorProvider = { orchestrator },
    )
    val downloads: CinovaDownloadManager? by lazy {
        if (!DesktopStorage.isInitialized()) return@lazy null
        val root = java.io.File(DesktopStorage.paths.dataDir, "downloads")
        val queueFile = java.io.File(DesktopStorage.paths.dataDir, "downloads_queue.json")
        CinovaDownloadManager(
            repository = DownloadRepository(queueFile, DesktopStorage.logger),
            storage = DownloadStorageManager(root),
            maxConcurrent = uiPrefs.maxConcurrentDownloads,
        )
    }
    val mediaDetails: DesktopMediaDetailsController = DesktopMediaDetailsController(
        orchestratorProvider = { orchestrator },
    )
    private var previousRoute: DesktopRoute = DesktopRoute.HOME

    init {
        ecosystemAccess.applyAllToOrchestrator(orchestrator)
        runCatching { syncInstalledPlugins() }
        playback.onProgressTick = { meta, pos, dur, force ->
            library.recordProgress(meta, pos, dur, force)
        }
        playback.onPlaybackEnded = { meta ->
            if (uiPrefs.showNextEpisodePrompt || uiPrefs.autoplayNextEpisode) {
                mediaDetails.onPlaybackEnded(meta)
            }
        }
    }

    val torrentEngine: TorrentSearchEngine by lazy {
        val http = DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider()
        TorrentSearchEngine(
            providers = listOf(
                YtsTorrentProvider(http),
                TorrentsCsvTorrentProvider(http),
                NyaaTorrentProvider(http),
                ThePirateBayTorrentProvider(http),
                AnimeToshoTorrentProvider(http),
                SubsPleaseTorrentProvider(http),
                InternetArchiveTorrentProvider(http),
                KnabenTorrentProvider(http),
            ),
        )
    }

    var lastPluginReport by mutableStateOf<PluginLoadReport?>(null)
        private set

    fun syncStremioSources(sources: List<StremioCinovaSource>) {
        stremioSourceIds.forEach { orchestrator.unregister(it) }
        stremioSourceIds.clear()
        sources.forEach { src ->
            orchestrator.register(src)
            stremioSourceIds += src.id
        }
    }

    fun syncInstalledPlugins(): PluginLoadReport? {
        val repoMgr = repositoryManager ?: return null
        val loader = pluginLoader ?: InstalledPluginLoader(repoMgr, jsRuntime, DesktopStorage.logger).also { pluginLoader = it }
        return loader.syncInto(orchestrator).also { lastPluginReport = it }
    }

    suspend fun resolveAndPlayStream(
        stream: CinovaStream,
        title: String,
        metadataOverride: PlaybackMetadata? = null,
    ): String? {
        if (!ecosystemAccess.isCinovaEcosystemEnabled(stream.ecosystem)) {
            return "${stream.ecosystem.label} is disabled. Enable it in Settings → Developer Options."
        }
        val directLower = stream.url.substringBefore('?').lowercase()
        val isDirect = directLower.endsWith(".mp4") || directLower.endsWith(".m3u8") ||
            directLower.endsWith(".mkv") || directLower.endsWith(".webm") || directLower.endsWith(".ts")
        val finalUrl: String
        val finalHeaders: Map<String, String>
        if (isDirect) {
            finalUrl = stream.url
            finalHeaders = stream.headers + listOfNotNull(stream.referer?.let { "Referer" to it })
        } else {
            when (val res = extractor.extract(stream.url, referer = stream.referer, cookies = stream.cookies, userAgent = stream.userAgent, extraHeaders = stream.headers)) {
                is ExtractorResult.Success -> {
                    val chosen = res.streams.first()
                    finalUrl = chosen.url
                    finalHeaders = chosen.headers
                }
                is ExtractorResult.Unsupported -> return res.reason
                is ExtractorResult.Failure -> return res.reason
            }
        }
        val subtitleLabel = "${stream.ecosystem.label} · ${stream.sourceName} · ${stream.quality}"
        val meta = metadataOverride?.copy(
            subtitle = metadataOverride.subtitle.ifBlank { subtitleLabel },
        ) ?: PlaybackMetadata(
            title = title,
            subtitle = subtitleLabel,
            isLive = finalUrl.contains(".m3u8", ignoreCase = true),
        )
        playback.open(
            request = PlaybackRequest(
                url = finalUrl,
                headers = finalHeaders,
                userAgent = stream.userAgent,
            ),
            metadata = meta,
        )
        navigate(DesktopRoute.PLAYER)
        return null
    }

    val featured = DesktopMediaItem(
        id = "feat_1",
        title = "Solaris Horizon",
        category = "Sci-Fi · Feature Film",
        year = 2026,
        rating = "8.7",
        badge = "4K HDR",
        accent = Color(0xFFFF7A00),
        description = "An orbital salvage crew uncovers a dormant relay beyond Neptune. Desktop preview showcase item.",
    )

    val continueWatching = listOf(
        DesktopMediaItem("cw_1", "Neon Drift", "Movie · 42m left", 2025, "8.2", "HD", Color(0xFFE05A2B), progress = 0.64f),
        DesktopMediaItem("cw_2", "Kochi Nights", "Series · S1 E4", 2026, "8.9", "4K", Color(0xFF2D8CFF), progress = 0.38f),
        DesktopMediaItem("cw_3", "Silent Meridian", "Movie · 18m left", 2024, "7.9", "HDR", Color(0xFF9B5DE5), progress = 0.82f),
        DesktopMediaItem("cw_4", "Monsoon Echo", "Series · S2 E1", 2026, "8.5", "HD", Color(0xFF00B894), progress = 0.21f),
    )

    val trendingMovies = listOf(
        DesktopMediaItem("m_1", "Solaris Horizon", "Sci-Fi", 2026, "8.7", "4K", Color(0xFFFF7A00)),
        DesktopMediaItem("m_2", "Ash & Ember", "Thriller", 2025, "8.1", "HDR", Color(0xFFD64550)),
        DesktopMediaItem("m_3", "Harbor 19", "Drama", 2025, "7.8", "HD", Color(0xFF3A86FF)),
        DesktopMediaItem("m_4", "Glass Citadel", "Action", 2026, "8.4", "4K", Color(0xFF00A896)),
        DesktopMediaItem("m_5", "Winter Signal", "Mystery", 2024, "8.0", "HD", Color(0xFF8338EC)),
        DesktopMediaItem("m_6", "Redwood Express", "Adventure", 2025, "7.6", "HD", Color(0xFFFB5607)),
    )

    val popularSeries = listOf(
        DesktopMediaItem("s_1", "Kochi Nights", "Crime · 2 Seasons", 2026, "8.9", "4K", Color(0xFF2D8CFF)),
        DesktopMediaItem("s_2", "Monsoon Echo", "Drama · 2 Seasons", 2026, "8.5", "HD", Color(0xFF00B894)),
        DesktopMediaItem("s_3", "Orbital Nine", "Sci-Fi · 1 Season", 2025, "8.3", "4K", Color(0xFFFF7A00)),
        DesktopMediaItem("s_4", "Paper Lanterns", "Anime · 24 Eps", 2026, "9.0", "SUB", Color(0xFFE84393)),
        DesktopMediaItem("s_5", "Deep Current", "Documentary", 2024, "8.6", "4K", Color(0xFF0984E3)),
        DesktopMediaItem("s_6", "Starlight Relay", "Animation", 2025, "8.4", "HD", Color(0xFF6C5CE7)),
    )

    val allItems: List<DesktopMediaItem>
        get() = (trendingMovies + popularSeries + continueWatching).distinctBy { it.id }

    fun navigate(route: DesktopRoute) {
        if (route != DesktopRoute.DETAILS && currentRoute == DesktopRoute.DETAILS) {
            mediaDetails.cancelAllJobs()
        }
        if (route != currentRoute && route != DesktopRoute.DETAILS) {
            previousRoute = currentRoute
        }
        currentRoute = route
        selectedItem = null
    }

    fun openDetails(media: CinovaMedia) {
        openDetails(DesktopMediaDetailsController.fromMedia(media))
    }

    fun openDetails(item: DesktopMediaItem) {
        openDetails(DesktopMediaDetailsController.parseTarget(item))
    }

    fun openDetails(target: MediaDetailsTarget) {
        if (currentRoute != DesktopRoute.DETAILS) {
            previousRoute = currentRoute
        }
        currentRoute = DesktopRoute.DETAILS
        selectedItem = null
        mediaDetails.open(target)
    }

    fun navigateBack() {
        mediaDetails.cancelAllJobs()
        val dest = if (previousRoute == DesktopRoute.DETAILS) DesktopRoute.HOME else previousRoute
        currentRoute = dest
    }

    fun shutdown() {
        mediaDetails.cancelAllJobs()
        discovery.clearFeeds()
        runCatching { jsRuntime.shutdown() }
    }

    fun updateSearch(query: String) {
        searchQuery = query
    }

    fun selectItem(item: DesktopMediaItem?) {
        selectedItem = item
    }
}
