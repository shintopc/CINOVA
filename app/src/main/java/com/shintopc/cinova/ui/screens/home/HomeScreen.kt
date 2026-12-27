/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.home

import androidx.compose.material3.minimumInteractiveComponentSize
import com.shintopc.cinova.online.toItem
import com.shintopc.cinova.ui.components.a11yLabel
import com.shintopc.cinova.ui.feed.feedCard
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.SpaceDashboard
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shintopc.cinova.data.PlayCounts
import com.shintopc.cinova.data.model.AudioTrack
import com.shintopc.cinova.data.model.StorageStats
import com.shintopc.cinova.data.model.VideoItem
import com.shintopc.cinova.online.OnlineBookmarks
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineRow
import com.shintopc.cinova.ui.components.EmptyMediaView
import com.shintopc.cinova.ui.components.GlassPill
import com.shintopc.cinova.ui.components.KanjiMark
import com.shintopc.cinova.ui.components.SkeletonBlock
import com.shintopc.cinova.ui.components.TrackArtwork
import com.shintopc.cinova.ui.components.VideoGridCard
import com.shintopc.cinova.ui.components.YuSection
import com.shintopc.cinova.ui.screens.extras.SetupGuide
import com.shintopc.cinova.ui.screens.extras.tourTarget
import com.shintopc.cinova.ui.screens.extras.rememberSetupStatus
import com.shintopc.cinova.ui.screens.home.v2.HeroOverlayHeader
import com.shintopc.cinova.ui.screens.home.v2.CarouselProfile
import com.shintopc.cinova.ui.screens.home.v2.HomeCatalogItem
import com.shintopc.cinova.ui.screens.home.v2.HomeCatalogShelf
import com.shintopc.cinova.ui.screens.home.v2.HomeContinueItem
import com.shintopc.cinova.ui.screens.home.v2.HomeContinueWatchingSection
import com.shintopc.cinova.ui.components.EmptyMediaView
import com.shintopc.cinova.ui.screens.home.v2.HomeHeader
import com.shintopc.cinova.ui.screens.home.v2.HomeHeroItem
import com.shintopc.cinova.ui.screens.home.v2.HomeHeroSection
import com.shintopc.cinova.ui.screens.home.v2.HomeHeroSkeleton
import com.shintopc.cinova.ui.screens.home.v2.HomeLayoutSpec
import com.shintopc.cinova.ui.screens.home.v2.HomeSectionHeader
import com.shintopc.cinova.ui.screens.home.v2.HybridDiscoveryShelves
import com.shintopc.cinova.ui.screens.home.v2.MalayalamHomeFeedCoordinator
import com.shintopc.cinova.ui.screens.home.v2.RegionalReleaseItem
import com.shintopc.cinova.ui.screens.home.v2.RegionalReleases
import com.shintopc.cinova.ui.screens.home.v2.TvCinematicHero
import com.shintopc.cinova.ui.screens.online.PosterCard
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.SectionTitleStyle
import com.shintopc.cinova.youtube.YouTube
import com.shintopc.cinova.youtube.YtHistory
import com.shintopc.cinova.youtube.YtItem
import kotlinx.coroutines.launch

// ---- Rhythm (8dp grid) ---------------------------------------------------------------------
private val Gutter = 16.dp
private val RowGap = 12.dp

/** The last thing you watched (device video, Yumix title or YouTube), shown next to "last played". */
@Immutable
data class ResumeVideo(
    val title: String,
    val subtitle: String,
    /** Coil model for the thumbnail (URL, [com.shintopc.cinova.ui.image.VideoThumb], …). */
    val thumbnail: Any?,
    val thumbnailHeaders: Map<String, String> = emptyMap(),
    val progress: Float = 0f,
    val onClick: () -> Unit,
)

/** COUNT-1: the Yumix tile counts feed sources (the same number the Yumix header shows); -1 falls back to extensions. */
internal fun yumixTileLabel(extensions: Int, sources: Int): String {
    val n = if (sources < 0) extensions else sources
    return if (n > 0) "$n source${if (n == 1) "" else "s"}" else "Add sources"
}

/** One tile of the Spaces grid. */
@Immutable
private data class Feature(
    val tag: String,
    val title: String,
    val status: String,
    val icon: ImageVector,
    val kanji: String,
    /** The space's own colour (a traditional Japanese hue), used for its seal. */
    val hue: Color,
    val onClick: () -> Unit,
    val badge: String? = null,
)

/** One card of "Most played": a song (play count from the media database) or a video. */
@Immutable
private sealed interface Played {
    val count: Int
    val key: String
    data class Song(val track: AudioTrack) : Played { override val count get() = track.playCount; override val key get() = "s_${track.id}" }
    data class Video(val entry: PlayCounts.Entry, val device: VideoItem? = null) : Played { override val count get() = entry.count; override val key get() = "v_${entry.key}" }
}

/** Traditional Japanese colours, one per space: each seal is recognisable at a glance. */
private object SpaceHues {
    val Kobai = Color(0xFFD9668A)      // 紅梅 plum blossom
    val Shu = Color(0xFFD9553F)        // 朱 vermilion
    val Fuji = Color(0xFF8F6CC9)       // 藤 wisteria
    val Yamabuki = Color(0xFFE0A030)   // 山吹 kerria gold
    val Wakatake = Color(0xFF4FA87A)   // 若竹 young bamboo
    val Sora = Color(0xFF4C8FD6)       // 空 sky
    val Ai = Color(0xFF5866C2)         // 藍 indigo
    val Seiji = Color(0xFF3E9E94)      // 青磁 celadon
}

/**
 * Home — one calm editorial page, top to bottom, nothing folds:
 *  context line → setup (until done) → つづき Continue (two cards) → 新着 New episodes (auto
 *  carousel from My List reminders, else the extensions' latest) → 空間 Spaces (8 tiles + Show all)
 *  → 気分 Mood of the hour (picked by time, filled from YouTube Music / YouTube / extensions) →
 *  新作 New arrivals (from extensions) → 人気 Most played (songs and videos) → YouTube for you →
 *  乱 Yumix random (endless, grouped by extension). "Customize home" switches sections off/on.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    stats: StorageStats,
    allTracks: List<AudioTrack>,
    recentlyPlayed: List<AudioTrack>,
    mostPlayed: List<AudioTrack>,
    recentVideos: List<VideoItem>,
    selectedTrack: AudioTrack?,
    onTrackClick: (AudioTrack, List<AudioTrack>) -> Unit,
    onTrackOptionsClick: (AudioTrack) -> Unit,
    onVideoClick: (VideoItem, List<VideoItem>) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleVideoFavorite: (String) -> Unit = {},
    onVideoOptionsClick: (VideoItem) -> Unit = {},
    onRescanClick: () -> Unit,
    onNavigateToMusic: () -> Unit,
    onNavigateToVideos: () -> Unit,
    onNavigateToLibrary: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToEqualizer: () -> Unit = {},
    onOpenYouTubeMusic: () -> Unit = onNavigateToMusic,
    onOpenYouTube: () -> Unit = onNavigateToVideos,
    onOpenHues: () -> Unit = onNavigateToVideos,
    onOpenLive: () -> Unit = onNavigateToLibrary,
    onOpenSearch: () -> Unit = onNavigateToVideos,
    onOpenHueStore: () -> Unit = onNavigateToSettings,
    onOpenDownloads: () -> Unit = onNavigateToLibrary,
    onOpenManga: () -> Unit = onNavigateToLibrary,
    onOpenSources: () -> Unit = onOpenHueStore,
    onOpenMix: () -> Unit = onNavigateToMusic,
    /**
     * Round 8: the extra Spaces shortcuts behind "See more" (see [HomeShortcut]). The host maps
     * each one to its page or Settings category.
     */
    onOpenShortcut: (HomeShortcut) -> Unit = {},
    onOpenOnlineTitle: (OnlineItem) -> Unit = {},
    /** Opens one extension row on its own page (paged "See all"). */
    onOpenRow: (OnlineRow) -> Unit = {},
    /** Number of installed + enabled extension packages (the Extensions tile). */
    huesCount: Int = 0,
    /** COUNT-1: number of sources feeding Yumix (the Yumix tile); -1 = same as [huesCount]. */
    yumixSources: Int = -1,
    isPlaying: Boolean = false,
    durationMs: Long = 0L,
    positionMs: () -> Long = { 0L },
    onTogglePlayPause: () -> Unit = {},
    onOpenNowPlaying: () -> Unit = {},
    /** Last watched video of any source (null → "nothing yet" card). */
    resumeVideo: ResumeVideo? = null,
    /** Round 13: plays the last song from where it was left (Home → Continue). */
    onResumeTrack: ((AudioTrack, List<AudioTrack>, Long) -> Unit)? = null,
    /** Plays a YouTube item (music → as a song, otherwise as a video). */
    onPlayYouTube: (YtItem, List<YtItem>) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    androidx.compose.runtime.SideEffect { com.shintopc.cinova.diagnostics.DrawCounter.hit("home") } // FREEZE-4
    val context = LocalContext.current
    val p = LocalMtPalette.current
    val scope = rememberCoroutineScope()
    // Round 13: the song really played last (any source) and where it was left, as in 1.5.
    val lastAudio by com.shintopc.cinova.player.LastPlayed.audio.collectAsState()
    val continueTrack = selectedTrack ?: lastAudio?.track ?: recentlyPlayed.firstOrNull()
    val savedAudio = lastAudio?.takeIf { selectedTrack == null && it.track.id == continueTrack?.id }
    val resumeTrack: (AudioTrack) -> Unit = { t ->
        val at = savedAudio?.positionMs?.takeIf { p -> savedAudio.durationMs <= 0 || p < savedAudio.durationMs - 3_000 } ?: 0L
        // G6-QP (ADR-019): the queue the song was played in, saved across a process death; a
        // missing, broken or old-format file falls back to the queue built before G6-QP.
        val queue = com.shintopc.cinova.player.LastPlayed.continueQueue(com.shintopc.cinova.player.LastPlayed.queue.value, t) {
            recentlyPlayed.ifEmpty { allTracks }.let { q -> if (q.any { it.id == t.id }) q else listOf(t) }
        }
        if (onResumeTrack != null && at > 0) onResumeTrack(t, queue, at) else onTrackClick(t, queue)
    }

    LaunchedEffect(Unit) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { OnlineBookmarks.ensureLoaded(context) } }
    val bookmarks by OnlineBookmarks.items.collectAsState()
    remember { HomeLayout.load(context); true }
    val hidden by HomeLayout.hidden.collectAsState()
    val isOnline by com.shintopc.cinova.network.Connectivity.online.collectAsState()
    val allProfiles by com.shintopc.cinova.profiles.Profiles.profiles.collectAsState()
    val currentProfileId by com.shintopc.cinova.profiles.Profiles.currentFlow.collectAsState()
    val contentMode = remember(allProfiles, currentProfileId) {
        allProfiles.firstOrNull { it.id == currentProfileId }?.contentMode ?: com.shintopc.cinova.profiles.Profiles.ContentMode.STANDARD
    }

    // ---- New episodes: My List reminders first; checked again when Home opens ----------------
    LaunchedEffect(Unit) { com.shintopc.cinova.notify.Inbox.ensureLoaded(context) }
    val inbox by com.shintopc.cinova.notify.Inbox.items.collectAsState()
    val episodeCards = remember(bookmarks, inbox) { episodeCards(bookmarks, inbox) }
    val freshSeries = episodeCards.count { it.fresh }
    val following = remember(bookmarks) { bookmarks.any { it.notify } }
    LaunchedEffect(following) {
        if (following) runCatching { com.shintopc.cinova.online.NewEpisodesWorker.checkSoon(context) }
    }

    // ---- Online: extension home rows (shared cache with the Yumix tab) -----------------------
    val feed = rememberExtensionFeed()
    val channels = feed.ready

    val tvLayout = com.shintopc.cinova.ui.tv.LocalTvMode.current
    val contextLine = when {
        freshSeries == 1 -> "${episodeCards.first { it.fresh }.bookmark.name} has a new episode waiting."
        freshSeries > 1 -> "$freshSeries series you follow have new episodes."
        !isOnline -> "You're offline. Videos on this phone still play."
        else -> null
    }

    val currentProfile = remember(allProfiles, currentProfileId) {
        allProfiles.firstOrNull { it.id == currentProfileId }
    }
    val currentProfileName = currentProfile?.name
    val allowRegionalMovies = currentProfile?.allowMovies ?: true

    var tmdbDiscovery by remember { mutableStateOf<List<HomeCatalogItem>>(emptyList()) }
    var hybridShelves by remember { mutableStateOf(HybridDiscoveryShelves()) }
    var regionalDiscovery by remember { mutableStateOf<List<RegionalReleaseItem>>(emptyList()) }
    var discoveryLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshNonce by remember { mutableStateOf(0) }
    val traktEnabled by com.shintopc.cinova.online.OnlineSettings.traktDiscoveryEnabled.collectAsState()

    LaunchedEffect(contentMode, isOnline, allowRegionalMovies, currentProfileId, traktEnabled, refreshNonce) {
        if (contentMode == com.shintopc.cinova.profiles.Profiles.ContentMode.NSFW_ONLY || !isOnline || !allowRegionalMovies) {
            tmdbDiscovery = emptyList()
            hybridShelves = HybridDiscoveryShelves()
            regionalDiscovery = emptyList()
            discoveryLoading = false
            isRefreshing = false
            return@LaunchedEffect
        }
        val force = refreshNonce > 0
        discoveryLoading = true
        val hybrid = MalayalamHomeFeedCoordinator.fetchHybridDiscovery(context, forceRefresh = force)
        tmdbDiscovery = hybrid.regionalItems
        hybridShelves = hybrid.shelves
        regionalDiscovery = if (hybrid.regionalItems.isEmpty()) RegionalReleases.fetchDiscovery(context) else emptyList()
        discoveryLoading = false
        isRefreshing = false
    }

    val extensionCatalog = remember(channels, feed.providers) {
        MalayalamHomeFeedCoordinator.fromExtensions(channels, feed.providers)
    }
    val regionalFallbackCatalog = remember(regionalDiscovery) {
        MalayalamHomeFeedCoordinator.fromRegionalReleases(regionalDiscovery)
    }
    val malayalamFeed = remember(extensionCatalog, tmdbDiscovery, regionalFallbackCatalog) {
        MalayalamHomeFeedCoordinator.composeFeed(
            items = extensionCatalog + tmdbDiscovery + regionalFallbackCatalog,
        )
    }

    var enrichedHeroes by remember(malayalamFeed.heroItems) { mutableStateOf(malayalamFeed.heroItems) }
    LaunchedEffect(malayalamFeed.heroItems, isOnline) {
        if (isOnline && malayalamFeed.heroItems.isNotEmpty()) {
            enrichedHeroes = MalayalamHomeFeedCoordinator.enrichHeroMetadata(context, malayalamFeed.heroItems)
        } else {
            enrichedHeroes = malayalamFeed.heroItems
        }
    }

    val adultOn by com.shintopc.cinova.online.OnlineSettings.adult.collectAsState()
    val adultPrivate by com.shintopc.cinova.online.OnlineSettings.adultPrivate.collectAsState()
    val onlineHistoryAll by com.shintopc.cinova.online.OnlineHistory.entries.collectAsState()
    val continueWatchItems = remember(onlineHistoryAll, adultOn, adultPrivate) {
        com.shintopc.cinova.online.OnlineHistory.forFeed(onlineHistoryAll, adultOn, adultPrivate)
            .take(12)
            .map { e ->
                val item = e.toItem()
                HomeContinueItem(
                    id = e.key,
                    title = e.name,
                    subtitle = listOfNotNull(e.episodeLabel, e.api).joinToString(" · "),
                    eyebrow = if (e.fraction >= 0.85f && e.episodeLabel != null) "Next Up" else "Resume",
                    thumbnail = e.posterUrl,
                    headers = e.posterHeaders,
                    progress = e.fraction,
                    onlineItem = item,
                )
            }
    }

    var tvFocusedHero by remember { mutableStateOf<HomeHeroItem?>(null) }

    fun openCatalogItem(item: HomeCatalogItem) {
        if (item.onlineItem != null) {
            onOpenOnlineTitle(item.onlineItem)
        } else {
            com.shintopc.cinova.ui.screens.online.OnlineSearchPending.query = item.title
            onOpenSearch()
        }
    }

    fun openHeroItem(hero: HomeHeroItem) {
        if (hero.onlineItem != null) {
            onOpenOnlineTitle(hero.onlineItem)
        } else {
            com.shintopc.cinova.ui.screens.online.OnlineSearchPending.query = hero.title
            onOpenSearch()
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black).testTag("home_screen_root")) {
        val spec = remember(maxWidth, maxHeight, tvLayout) {
            HomeLayoutSpec.from(maxWidth = maxWidth, maxHeight = maxHeight, isTv = tvLayout)
        }
        val listState = com.shintopc.cinova.ui.components.ScrollMemory.list("home")
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                isRefreshing = true
                com.shintopc.cinova.web.TmdbDiscoveryService.clearCache()
                com.shintopc.cinova.web.TraktDiscoveryService.clearCache()
                refreshNonce++
            },
            modifier = Modifier.fillMaxSize(),
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().background(Color.Black).testTag("home_list"),
            contentPadding = PaddingValues(top = if (tvLayout) 12.dp else 0.dp, bottom = spec.bottomContentPadding),
        ) {
            val heroOverlay: @Composable () -> Unit = {
                HeroOverlayHeader(
                    onOpenSearch = onOpenSearch,
                    onOpenProfiles = { onOpenShortcut(HomeShortcut.PROFILES) },
                    onOpenSettings = onNavigateToSettings,
                    profileName = currentProfileName ?: "Me",
                    isWide = spec.isWide,
                )
            }

            // ---- A. Full-Bleed Cinematic Hero (Malayalam-first + Compact Overlay Header) ---------
            if ("hero" !in hidden && enrichedHeroes.isNotEmpty()) {
                item(key = "home_hero", contentType = "hero") {
                    if (tvLayout) {
                        TvCinematicHero(
                            focusedItem = tvFocusedHero ?: enrichedHeroes.firstOrNull(),
                            spec = spec,
                            onPlay = { openHeroItem(it) },
                            onDetails = { openHeroItem(it) },
                            modifier = Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = 12.dp),
                        )
                    } else {
                        HomeHeroSection(
                            items = enrichedHeroes,
                            spec = spec,
                            onPlay = { openHeroItem(it) },
                            onDetails = { openHeroItem(it) },
                            fullBleed = true,
                            scrollOffsetPx = {
                                if (listState.firstVisibleItemIndex == 0) {
                                    listState.firstVisibleItemScrollOffset.toFloat()
                                } else {
                                    0f
                                }
                            },
                            topOverlay = heroOverlay,
                            modifier = Modifier.padding(bottom = 12.dp),
                            tag = "home_hero_carousel",
                        )
                    }
                }
            } else if (!tvLayout) {
                item(key = "home_hero_fallback", contentType = "hero_skeleton") {
                    Box(Modifier.fillMaxWidth()) {
                        if (discoveryLoading || feed.loading) {
                            HomeHeroSkeleton(spec = spec, modifier = Modifier.padding(bottom = 12.dp))
                        } else {
                            Spacer(Modifier.height(92.dp))
                        }
                        heroOverlay()
                    }
                }
            }

            item(key = "home_developer_credit", contentType = "developer_credit") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spec.horizontalGutter)
                        .padding(top = 2.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    com.shintopc.cinova.ui.screens.home.v2.DevelopedByShintoPc(
                        fontSize = when {
                            tvLayout -> 16.sp
                            spec.isWide -> 14.sp
                            else -> 13.sp
                        },
                        logoHeight = when {
                            tvLayout -> 96.dp
                            spec.isWide -> 84.dp
                            else -> 72.dp
                        },
                        spacing = if (tvLayout) 14.dp else 10.dp,
                        textColor = p.textSecondary,
                    )
                }
            }

            contextLine?.let { line ->
                item(key = "context", contentType = "context") {
                    Box(Modifier.padding(horizontal = spec.horizontalGutter)) { ContextLine(line) }
                }
            }

            // ---- 1. Continue Watching ------------------------------------------------------------
            if ("continue" !in hidden && (continueWatchItems.isNotEmpty() || resumeVideo != null || continueTrack != null)) {
                item(key = "continue_watching", contentType = "continue") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "続き", overline = "RESUME", title = "Continue Watching", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeContinueWatchingSection(
                            spec = spec,
                            resumeVideo = resumeVideo,
                            onOpenVideosFallback = onNavigateToVideos,
                            continueTrack = continueTrack,
                            isPlaying = isPlaying,
                            audioProgress = {
                                if (durationMs > 0L) (positionMs().toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                            },
                            onResumeTrack = resumeTrack,
                            onTogglePlayPause = onTogglePlayPause,
                            onOpenNowPlaying = onOpenNowPlaying,
                            onOpenMusicFallback = onNavigateToMusic,
                            continueItems = continueWatchItems,
                            onContinueItemClick = { item -> item.onlineItem?.let(onOpenOnlineTitle) },
                        )
                    }
                }
            }

            // ---- 2. Malayalam Movies -------------------------------------------------------------
            if ("ml_movies" !in hidden && malayalamFeed.malayalamMovies.isNotEmpty()) {
                item(key = "ml_movies_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "映画", overline = "PRIMARY", title = "Malayalam Movies", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.malayalamMovies,
                            spec = spec,
                            onItemClick = ::openCatalogItem,
                            onFocusItem = { item ->
                                tvFocusedHero = malayalamFeed.heroItems.firstOrNull { it.id == item.id }
                                    ?: HomeHeroItem(
                                        id = item.id,
                                        title = item.title,
                                        badge = "Malayalam · Movie",
                                        subtitle = listOfNotNull(item.year, item.sourceName).joinToString(" · ").ifBlank { null },
                                        description = item.overview,
                                        backdropUrl = item.backdropUrl ?: item.posterUrl,
                                        posterUrl = item.posterUrl,
                                        headers = item.headers,
                                        rating = item.rating,
                                        sourceName = item.sourceName,
                                        onlineItem = item.onlineItem,
                                    )
                            },
                            testTag = "shelf_malayalam_movies",
                        )
                    }
                }
            }

            // ---- D. Malayalam Series -------------------------------------------------------------
            if ("ml_series" !in hidden && malayalamFeed.malayalamSeries.isNotEmpty()) {
                item(key = "ml_series_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "連続", overline = "SHOWS", title = "Malayalam Series", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.malayalamSeries,
                            spec = spec,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_malayalam_series",
                        )
                    }
                }
            }

            // ---- E. Latest Malayalam Movies ------------------------------------------------------
            if ("ml_latest" !in hidden && malayalamFeed.latestMalayalamMovies.isNotEmpty()) {
                item(key = "ml_latest_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "新作", overline = "NEW RELEASES", title = "Latest Malayalam Movies", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.latestMalayalamMovies,
                            spec = spec,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_latest_malayalam_movies",
                        )
                    }
                }
            }

            // ---- F. Popular Malayalam Movies -----------------------------------------------------
            if ("ml_popular" !in hidden && malayalamFeed.popularMalayalamMovies.isNotEmpty()) {
                item(key = "ml_popular_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "人気", overline = "TRENDING", title = "Popular Malayalam Movies", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.popularMalayalamMovies,
                            spec = spec,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_popular_malayalam_movies",
                        )
                    }
                }
            }

            // ---- F2. Latest Malayalam Series -----------------------------------------------------
            if ("ml_series_latest" !in hidden && malayalamFeed.latestMalayalamSeries.isNotEmpty()) {
                item(key = "ml_series_latest_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "新番", overline = "NEW SERIES", title = "Latest Malayalam Series", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.latestMalayalamSeries,
                            spec = spec,
                            profile = CarouselProfile.COMPACT,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_latest_malayalam_series",
                        )
                    }
                }
            }

            // ---- G. Tamil Movies -----------------------------------------------------------------
            if ("ta_movies" !in hidden && malayalamFeed.tamilMovies.isNotEmpty()) {
                item(key = "ta_movies_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "南印", overline = "REGIONAL", title = "Tamil Movies", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.tamilMovies,
                            spec = spec,
                            profile = CarouselProfile.COMPACT,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_tamil_movies",
                        )
                    }
                }
            }

            // ---- H. Hindi Movies -----------------------------------------------------------------
            if ("hi_movies" !in hidden && malayalamFeed.hindiMovies.isNotEmpty()) {
                item(key = "hi_movies_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "印語", overline = "REGIONAL", title = "Hindi Movies", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.hindiMovies,
                            spec = spec,
                            profile = CarouselProfile.COMPACT,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_hindi_movies",
                        )
                    }
                }
            }

            // ---- I. Tamil Series -----------------------------------------------------------------
            if ("ta_series" !in hidden && malayalamFeed.tamilSeries.isNotEmpty()) {
                item(key = "ta_series_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "連続", overline = "SHOWS", title = "Tamil Series", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.tamilSeries,
                            spec = spec,
                            profile = CarouselProfile.COMPACT,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_tamil_series",
                        )
                    }
                }
            }

            // ---- J. Hindi Series -----------------------------------------------------------------
            if ("hi_series" !in hidden && malayalamFeed.hindiSeries.isNotEmpty()) {
                item(key = "hi_series_sec", contentType = "shelf") {
                    Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                        HomeSectionHeader(kana = "連続", overline = "SHOWS", title = "Hindi Series", topSpacing = 4.dp)
                        Spacer(Modifier.height(8.dp))
                        HomeCatalogShelf(
                            items = malayalamFeed.hindiSeries,
                            spec = spec,
                            profile = CarouselProfile.COMPACT,
                            onItemClick = ::openCatalogItem,
                            testTag = "shelf_hindi_series",
                        )
                    }
                }
            }

            // ---- K. Hybrid TMDB + Trakt Discovery Shelves ----------------------------------------
            val extraDiscoveryShelves = listOf(
                Triple("trending_movies", "TRENDING" to "Trending Movies", hybridShelves.trendingMovies),
                Triple("trending_series", "TRENDING" to "Trending TV Series", hybridShelves.trendingSeries),
                Triple("latest_english", "NEW RELEASES" to "Latest English Movies", hybridShelves.latestEnglishMovies),
                Triple("upcoming_movies", "COMING SOON" to "Upcoming Movies", hybridShelves.upcomingMovies),
                Triple("popular_movies", "POPULAR" to "Popular Movies", hybridShelves.popularMovies),
                Triple("anticipated_movies", "ANTICIPATED" to "Anticipated Movies", hybridShelves.anticipatedMovies),
                Triple("popular_series", "POPULAR" to "Popular TV Series", hybridShelves.popularSeries),
            )
            extraDiscoveryShelves.forEach { (key, headerPair, shelfItems) ->
                if (key !in hidden && shelfItems.isNotEmpty()) {
                    item(key = "hybrid_${key}_sec", contentType = "shelf") {
                        Column(Modifier.padding(horizontal = spec.horizontalGutter).padding(bottom = spec.sectionGap)) {
                            HomeSectionHeader(
                                kana = "発見",
                                overline = headerPair.first,
                                title = headerPair.second,
                                topSpacing = 4.dp,
                            )
                            Spacer(Modifier.height(8.dp))
                            HomeCatalogShelf(
                                items = shelfItems,
                                spec = spec,
                                profile = if (key == "latest_english") CarouselProfile.COMPACT else CarouselProfile.STANDARD,
                                onItemClick = ::openCatalogItem,
                                testTag = "shelf_$key",
                            )
                        }
                    }
                }
            }

            if (malayalamFeed.isEmpty && !discoveryLoading && !feed.loading) {
                item(key = "home_empty", contentType = "empty") {
                    Box(Modifier.padding(horizontal = spec.horizontalGutter)) {
                        EmptyMediaView(
                            title = if (!isOnline) "You're offline" else "No Malayalam, Tamil, or Hindi titles loaded yet",
                            subtitle = if (!isOnline) {
                                "Local music and downloaded videos remain available in Library."
                            } else {
                                "Use Search to discover any title, or add sources in Settings."
                            },
                            buttonText = if (isOnline) "Search" else "Open Library",
                            onButtonClick = if (isOnline) onOpenSearch else onNavigateToLibrary,
                        )
                    }
                }
            }

            item(key = "end") {
                Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "CINOVA · Malayalam-first discovery", style = MaterialTheme.typography.bodySmall, color = p.textTertiary,
                        modifier = Modifier.padding(top = 4.dp).testTag("home_end"),
                    )
                }
            }
        }
        }
    }
}

enum class HomeShortcut { PROFILES, STATS, UPCOMING, SEARCH, MY_LIST, HISTORY, MARKET, WEBSITES, SOURCE_HEALTH, TOGETHER, THEME, DNS, NETWORK, TRACKING, PLAYER, NAV_BAR, PRIVACY, BACKUP, SETTINGS }

@Composable
fun DeveloperMarqueeBanner(modifier: Modifier = Modifier) {
    val reduced = com.shintopc.cinova.ui.components.reducedMotion()
    val orange = Color(0xFFFF7A00)
    val orangeBright = Color(0xFFFF9100)
    val shape = RoundedCornerShape(14.dp)

    val transition = rememberInfiniteTransition(label = "devBanner")
    val scrollProgressState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "devMarquee",
    )
    val chevronAlphaState = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "devChevron",
    )

    val label = remember {
        buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xFFE4E4EC), fontWeight = FontWeight.SemiBold)) {
                append("DEVELOPED BY ")
            }
            withStyle(SpanStyle(color = orangeBright, fontWeight = FontWeight.ExtraBold)) {
                append("SHINTO PC")
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(shape)
            .background(Color(0xFF0C0D10))
            .background(
                Brush.horizontalGradient(
                    listOf(
                        orange.copy(alpha = 0.12f),
                        Color(0xFF0C0D10),
                        orange.copy(alpha = 0.08f),
                    ),
                ),
            )
            .border(1.dp, orange.copy(alpha = 0.5f), shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(orange.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Code,
                contentDescription = null,
                tint = orangeBright,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(24.dp)
                .clipToBounds(),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (reduced) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        letterSpacing = 1.2.sp,
                        maxLines = 1,
                    )
                }
            } else {
                androidx.compose.ui.layout.Layout(
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        Text(text = label, fontSize = 13.sp, letterSpacing = 1.2.sp, maxLines = 1)
                        Text(text = label, fontSize = 13.sp, letterSpacing = 1.2.sp, maxLines = 1)
                    },
                ) { measurables, constraints ->
                    val spacingPx = 48.dp.roundToPx()
                    val childConstraints = Constraints(maxHeight = constraints.maxHeight)
                    val first = measurables[0].measure(childConstraints)
                    val second = measurables[1].measure(childConstraints)
                    val cyclePx = (first.width + spacingPx).coerceAtLeast(1)
                    val y = ((constraints.maxHeight - first.height) / 2).coerceAtLeast(0)
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val offsetPx = -(scrollProgressState.value * cyclePx).toInt()
                        var x = offsetPx
                        if (x + first.width > 0) first.placeRelative(x, y)
                        x += cyclePx
                        if (x < constraints.maxWidth) second.placeRelative(x, y)
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Default.KeyboardDoubleArrowRight,
            contentDescription = null,
            tint = orangeBright,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    alpha = if (reduced) 0.7f else chevronAlphaState.value
                },
        )
    }
}

/** Kept public for other callers: a plain section header with an optional "See all". */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, onSeeAll: (() -> Unit)? = null) {
    YuSection(androidx.compose.runtime.remember(title) { com.shintopc.cinova.ui.components.Kana.forTitle(title) }, title, title, modifier, action = if (onSeeAll != null) "See all" else null, onAction = onSeeAll)
}

/** Kept for callers/tests that referenced the old Home helpers. */
@Composable
fun rememberGreeting(): String = com.shintopc.cinova.ui.components.greetingForNow()
