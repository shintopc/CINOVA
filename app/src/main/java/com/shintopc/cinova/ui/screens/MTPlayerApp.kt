/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens

import com.shintopc.cinova.online.toItem

import com.shintopc.cinova.ui.screens.watch.StreamPlayerOverlay
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.shintopc.cinova.ui.components.Suggestion.Kind as SuggestionKind
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import com.shintopc.cinova.ui.theme.pageBackground
import com.shintopc.cinova.ui.components.greetingForNow
import androidx.compose.ui.graphics.Color
import android.Manifest
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shintopc.cinova.data.model.AudioTrack
import com.shintopc.cinova.ui.components.AddToPlaylistDialog
import com.shintopc.cinova.ui.components.MTBottomBar
import com.shintopc.cinova.ui.components.MTTopBar
import com.shintopc.cinova.ui.components.ManageHiddenFoldersDialog
import com.shintopc.cinova.ui.components.MiniPlayerBar
import com.shintopc.cinova.ui.components.SongActionBottomSheet
import com.shintopc.cinova.ui.components.SongDetailsDialog
import com.shintopc.cinova.ui.components.VideoDetailsDialog
import com.shintopc.cinova.ui.navigation.Screen
import com.shintopc.cinova.ui.navigation.bottomNavItems
import com.shintopc.cinova.ui.screens.stream.StreamScreen
import com.shintopc.cinova.ui.screens.stream.PlaylistDetailScreen
import com.shintopc.cinova.ui.screens.stream.PlaylistMarketScreen
import com.shintopc.cinova.ui.components.AppMessageHost
import com.shintopc.cinova.ui.components.PluginNotificationHost
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.shintopc.cinova.stream.IncomingMedia
import com.shintopc.cinova.stream.toVideoItem
import com.shintopc.cinova.ui.theme.ForceDarkTheme
import com.shintopc.cinova.ui.screens.equalizer.EqualizerScreen
import com.shintopc.cinova.ui.screens.home.HomeScreen
import com.shintopc.cinova.ui.screens.library.LibraryScreen
import com.shintopc.cinova.ui.screens.music.MusicScreen
import com.shintopc.cinova.ui.screens.music.musicSourceTitle
import com.shintopc.cinova.ui.screens.player.NowPlayingScreen
import com.shintopc.cinova.ui.screens.settings.SettingsScreen
import com.shintopc.cinova.ui.screens.splash.SplashScreen
import com.shintopc.cinova.ui.screens.video.VideoPlayerModal
import com.shintopc.cinova.ui.screens.video.VideoScreen
import com.shintopc.cinova.ui.screens.online.ExtensionMarketScreen
import com.shintopc.cinova.ui.screens.online.ExtensionsScreen
import com.shintopc.cinova.ui.screens.online.OnlineDetailScreen
import com.shintopc.cinova.ui.screens.online.OnlineHomeScreen
import com.shintopc.cinova.ui.screens.online.OnlineSearchScreen
import com.shintopc.cinova.ui.screens.online.OnlinePlayerOverlay
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.ui.theme.DarkBackground
import com.shintopc.cinova.ui.viewmodel.MainViewModel
import com.shintopc.cinova.update.ui.UpdateHost

@Composable
fun MTPlayerApp(
    viewModel: MainViewModel,
    navController: NavHostController = rememberNavController()
) {
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val navRoute = navBackStackEntry?.destination?.route ?: Screen.Home.route
    // Bottom-bar tabs are pages of one pager on the Home destination (finger-following swipe).
    // Settings → Navigation bar decides which tabs the bar shows; tabs hidden from the bar stay
    // as pages after the shown ones, so Home's shortcuts into them keep working.
    val navContext = LocalContext.current
    remember(navContext) { com.shintopc.cinova.ui.navigation.NavPrefs.init(navContext); 0 }
    val navConfig by com.shintopc.cinova.ui.navigation.NavPrefs.config.collectAsState()
    val pageItems = remember(navConfig) {
        com.shintopc.cinova.ui.navigation.NavPrefs.tabItems(navConfig) + bottomNavItems.filter { it.route !in navConfig.tabs }
    }
    val barItems = remember(navConfig) { com.shintopc.cinova.ui.navigation.NavPrefs.barItems(navConfig) }
    val pageItemsNow by androidx.compose.runtime.rememberUpdatedState(pageItems)
    val tabPager = rememberPagerState { bottomNavItems.size }
    LaunchedEffect(tabPager) { androidx.compose.runtime.snapshotFlow { tabPager.settledPage }.collect { TabPagerProbe.page = it; android.util.Log.i("YuGateTab", "settled page $it") } }
    val tabScope = rememberCoroutineScope()
    // R15 (run 43650046635): the tab pager must never rest between two pages. With nothing
    // dragging or animating it, an offset left over (a fling cut short by a focus move) is settled
    // to the nearest page, so the next focus move cannot start a tug-of-war with it.
    LaunchedEffect(tabPager) {
        androidx.compose.runtime.snapshotFlow {
            tabPager.isScrollInProgress to (kotlin.math.abs(tabPager.currentPageOffsetFraction) > 0.001f)
        }.collect { (moving, between) ->
            if (!moving && between) {
                kotlinx.coroutines.delay(200)
                if (!tabPager.isScrollInProgress && kotlin.math.abs(tabPager.currentPageOffsetFraction) > 0.001f) {
                    runCatching { tabPager.animateScrollToPage(tabPager.currentPage) }
                }
            }
        }
    }
    // Fade-through state for far tab jumps (see navigateTop).
    val tabFade = remember { androidx.compose.animation.core.Animatable(1f) }
    val tabShift = remember { androidx.compose.animation.core.Animatable(0f) }
    val reducedMotionNow = remember { com.shintopc.cinova.ui.components.isReducedMotion(navContext) }
    /** The visible top-level page: the pager's tab on the root, otherwise the navigation route. */
    val currentRoute = if (navRoute == Screen.Home.route) pageItems[tabPager.currentPage.coerceIn(0, pageItems.lastIndex)].route else navRoute
    val context = LocalContext.current

    // Splash is an overlay instead of a navigation destination, so the back stack always
    // starts at Home and can never be left in a broken state after navigation.
    // OWN-15: no second logo right after "Who's watching?" (ProfileSession.showLogo).
    var showSplash by rememberSaveable { mutableStateOf(com.shintopc.cinova.ui.screens.profiles.ProfileSession.showLogo()) }
    // ST-18: on a cold start the opaque splash covers Home for at least 900 ms. Home's content then
    // joins one frame later, so the first frame is the splash and the app shell instead of the whole
    // Home page (traces 44185180596: frame 1 4.2–4.5 s, most of it the RenderThread's first flush of
    // everything drawn under the splash). Fixed per composition: a recreate (splash already gone)
    // composes Home at once, so restored scroll state and focus are unchanged.
    val homeUnderColdSplash = remember { showSplash }

    // One navigation entry point for every top-level destination (bottom bar and the quick
    // access cards). Home is always the root of the back stack: going "home" pops back to it
    // instead of restoring a saved state, which previously re-opened the last tab and made the
    // Home tab look dead.
    // The running tab jump (slide or fade-through), so Back can cancel it instead of racing it.
    val tabJump = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // TV-FP-1: user drags on the tab pager (a retry never fights the user's own swipe).
    val tabJumpHold = remember { com.shintopc.cinova.FeatureFlags.on(navContext, com.shintopc.cinova.FeatureFlags.Flag.TAB_JUMP_HOLD) }
    val tabDrags = remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(tabPager) {
        tabPager.interactionSource.interactions.collect { if (it is androidx.compose.foundation.interaction.DragInteraction.Start) tabDrags.intValue++ }
    }
    val navigateTop: (String) -> Unit = remember(navController, tabPager, tabFade, tabShift, tabJumpHold) {
        { route ->
            runCatching {
                if (navController.currentDestination?.route != Screen.Home.route &&
                    !navController.popBackStack(Screen.Home.route, inclusive = false)
                ) {
                    navController.navigate(Screen.Home.route) { launchSingleTop = true }
                }
            }
            val page = pageItemsNow.indexOfFirst { it.route == route }
            android.util.Log.i("YuGateTab", "navigateTop $route → page $page (now ${tabPager.currentPage})")
            if (page >= 0 && page != tabPager.currentPage) tabJump.value?.cancel()
            if (page >= 0 && page != tabPager.currentPage) tabJump.value = tabScope.launch {
                // Neighbouring tab: the pager slides. Far tab (Home → Videos / Library, Spaces and
                // dock shortcuts): this used to be scrollToPage, an instant cut with no motion at all,
                // which is why Yumix, YouTube, Live TV and Library felt like "click and load" when
                // opened from Home. Now it fades through: the current page leaves fast, the pager
                // jumps while invisible (no page in between is composed), and the target fades in
                // with a short glide from the side it lives on.
                val dir = if (page > tabPager.currentPage) 1f else -1f
                if (kotlin.math.abs(page - tabPager.currentPage) == 1 || reducedMotionNow) {
                    tabPager.animateScrollToPage(page, animationSpec = androidx.compose.animation.core.tween(360, easing = com.shintopc.cinova.ui.components.YuMotion.Emphasized))
                } else {
                    tabFade.animateTo(0f, androidx.compose.animation.core.tween(110, easing = com.shintopc.cinova.ui.components.YuMotion.EmphasizedAccelerate))
                    if (tabJumpHold) {
                        // TV-FP-1: a focus bring-into-view (Default priority) cannot interrupt this snap.
                        tabPager.scroll(androidx.compose.foundation.MutatePriority.PreventUserInput) { with(tabPager) { updateCurrentPage(page) } }
                    } else {
                        tabPager.scrollToPage(page)
                    }
                    tabShift.snapTo(dir)
                    launch { tabShift.animateTo(0f, androidx.compose.animation.core.tween(320, easing = com.shintopc.cinova.ui.components.YuMotion.Emphasized)) }
                    tabFade.animateTo(1f, androidx.compose.animation.core.tween(240, easing = com.shintopc.cinova.ui.components.YuMotion.Standard))
                }
            }.also { j -> j.invokeOnCompletion { c -> android.util.Log.i("YuGateTab", "jump to $page ended (${c?.javaClass?.simpleName ?: "done"}), page ${tabPager.currentPage}") } }
            if (tabJumpHold && page >= 0 && page != tabPager.currentPage) {
                // TV-FP-1: after the jump, check the page; a jump pulled off its target (not by the user) snaps again.
                val dragsAtStart = tabDrags.intValue
                val jump = tabJump.value
                tabScope.launch {
                    jump?.join()
                    // A far jump cut off mid-fade must not leave the page invisible or shifted.
                    if (tabJump.value === jump && jump?.isCancelled == true) { tabFade.snapTo(1f); tabShift.snapTo(0f) }
                    var retries = 0
                    while (true) {
                        kotlinx.coroutines.delay(300)
                        if (tabJump.value !== jump) break // a newer jump took over
                        val dragged = tabDrags.intValue != dragsAtStart
                        if (!com.shintopc.cinova.ui.navigation.TabJump.needsRetry(page, tabPager.currentPage, dragged, retries)) break
                        retries++
                        android.util.Log.i("YuGateTab", "jump to $page landed on ${tabPager.currentPage}: snap again ($retries)")
                        runCatching { tabPager.scroll(androidx.compose.foundation.MutatePriority.PreventUserInput) { with(tabPager) { updateCurrentPage(page) } } }
                    }
                }
            }
        }
    }
    // A page that is already open further down the stack is brought back instead of stacked again:
    // Extensions → Market → "Manage" used to push a second Extensions page (and so on), so Back
    // kept re-opening Extensions as if it had been tapped again.
    val navGuard = remember(navController) { com.shintopc.cinova.ui.navigation.NavGuard() }
    val navGuardOn = remember { com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.NAV_GUARD) }
    val navigateSub: (String) -> Unit = remember(navController) {
        { route ->
            // OWN-1: a second tap on the same route within the guard window is dropped.
            if (!navGuardOn || navGuard.allowPush(route, android.os.SystemClock.uptimeMillis(), navController.currentBackStackEntry?.id)) runCatching {
                if (!(com.shintopc.cinova.ui.navigation.SubNav.reusable(route) && navController.popBackStack(route, inclusive = false))) {
                    navController.navigate(route) { launchSingleTop = true }
                }
                navGuard.pushed(navController.currentBackStackEntry?.id)
            }
        }
    }
    val popSub: () -> Unit = remember(navController) {
        {
            if (navController.previousBackStackEntry != null) {
                if (!navGuardOn || navGuard.allowPop(android.os.SystemClock.uptimeMillis())) navController.popBackStack()
            }
        }
    }
    // Tap on an online title: movies play straight away; series open their episode list.
    val openOnline: (com.shintopc.cinova.online.OnlineItem) -> Unit = remember(navigateSub) {
        { item -> com.shintopc.cinova.online.OnlineSession.open(context, item) { navigateSub(Screen.OnlineTitle.route(it.api, it.url)) } }
    }

    // Extensions that open another title (CloudStream's loadResult) land on our title page.
    androidx.compose.runtime.DisposableEffect(navigateSub) {
        com.lagradost.cloudstream3.utils.AppContextUtils.opener = { url, api, _ -> navigateSub(Screen.OnlineTitle.route(api, url)) }
        onDispose { com.lagradost.cloudstream3.utils.AppContextUtils.opener = null }
    }
    // "Resume" on the home-screen widget.
    LaunchedEffect(openOnline) {
        com.shintopc.cinova.widget.TitleNav.pending.collect { item ->
            if (item != null) { com.shintopc.cinova.widget.TitleNav.consumed(); openOnline(item) }
        }
    }

    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val positionState = viewModel.playbackPositionMs.collectAsStateWithLifecycle()
    val positionProvider: () -> Long = remember(positionState) { { positionState.value } }
    val equalizerState by viewModel.equalizerState.collectAsStateWithLifecycle()
    val isNowPlayingExpanded by viewModel.isNowPlayingExpanded.collectAsStateWithLifecycle()
    val actionTrack by viewModel.actionTrack.collectAsStateWithLifecycle()
    val showAddToPlaylistDialog by viewModel.showAddToPlaylistDialog.collectAsStateWithLifecycle()
    val pendingPlaylistTrackIds by viewModel.pendingPlaylistTrackIds.collectAsStateWithLifecycle()

    val stats by viewModel.storageStats.collectAsStateWithLifecycle()
    val filteredTracks by viewModel.filteredAudioTracks.collectAsStateWithLifecycle()
    val rawTracks by viewModel.rawAudioTracks.collectAsStateWithLifecycle()
    val albums by viewModel.filteredAlbums.collectAsStateWithLifecycle()
    val artists by viewModel.filteredArtists.collectAsStateWithLifecycle()
    val folders by viewModel.filteredFolders.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val recentlyPlayed by viewModel.recentlyPlayedTracks.collectAsStateWithLifecycle()
    val mostPlayed by viewModel.mostPlayedTracks.collectAsStateWithLifecycle()

    val filteredVideos by viewModel.filteredVideoItems.collectAsStateWithLifecycle()
    val videoFolders by viewModel.videoFolders.collectAsStateWithLifecycle()
    val continueWatchingVideos by viewModel.continueWatchingVideos.collectAsStateWithLifecycle()
    val recentlyWatchedVideos by viewModel.recentlyWatchedVideos.collectAsStateWithLifecycle()
    val favoriteVideos by viewModel.favoriteVideos.collectAsStateWithLifecycle()
    val hiddenVideoFolderPaths by viewModel.hiddenVideoFolderPaths.collectAsStateWithLifecycle()
    val videoSort by viewModel.videoSort.collectAsStateWithLifecycle()
    val isVideoGridView by viewModel.isVideoGridView.collectAsStateWithLifecycle()
    val selectedVideoFolder by viewModel.selectedVideoFolder.collectAsStateWithLifecycle()
    val activePlayingVideo by viewModel.activePlayingVideo.collectAsStateWithLifecycle()
    var videoMinimized by rememberSaveable { mutableStateOf(false) }
    // "View downloads" after starting a download, the download notification, Home and Library open
    // the Downloads page. R15: a playing video moves to the floating player first (it used to stay
    // full screen on top, so Downloads opened hidden behind it).
    val latestPlaying = androidx.compose.runtime.rememberUpdatedState(activePlayingVideo)
    LaunchedEffect(navigateSub) {
        com.shintopc.cinova.ui.screens.downloads.DownloadsNav.requests.collect {
            if (it != 0L) {
                if (latestPlaying.value != null) videoMinimized = true
                navigateSub(Screen.Downloads.route); com.shintopc.cinova.ui.screens.downloads.DownloadsNav.consumed()
            }
        }
    }
    val videoForDetails by viewModel.videoForDetails.collectAsStateWithLifecycle()
    val showManageHiddenFoldersDialog by viewModel.showManageHiddenFoldersDialog.collectAsStateWithLifecycle()

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val trackSort by viewModel.trackSort.collectAsStateWithLifecycle()
    val activeMusicTab by viewModel.activeMusicTab.collectAsStateWithLifecycle()
    val activeVideoTab by viewModel.activeVideoTab.collectAsStateWithLifecycle()

    val isSelectionMode by viewModel.isSelectionMode.collectAsStateWithLifecycle()
    val selectedTrackIds by viewModel.selectedTrackIds.collectAsStateWithLifecycle()

    var trackForDetailsDialog by remember { mutableStateOf<AudioTrack?>(null) }

    // Permissions launcher for Android media access & notifications
    var permissionAskedAt by remember { mutableLongStateOf(0L) }
    var startupPermissionsDone by rememberSaveable { mutableStateOf(false) }
    // G6-SP1: Music needs the audio permission itself (videos allowed is not music access). Read off
    // the main thread at start, on every resume (back from Android settings) and after each answer;
    // null until read, so the card never flashes.
    var audioAccess by remember { mutableStateOf<Boolean?>(null) }
    var audioCheck by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var musicAccessAsked by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { audioCheck++; onPauseOrDispose { } }
    LaunchedEffect(audioCheck) {
        val now = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.shintopc.cinova.ui.screens.extras.PermissionCenter.audioAllowed(context)
        }
        // Allowed outside the app (Android settings): scan now instead of after a restart.
        if (audioAccess == false && now) viewModel.onPermissionResult(true, false)
        audioAccess = now
    }
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // A result that comes back almost instantly means Android didn't show its dialog (asked
        // before / blocked); then our own "Turn on notifications" card may explain. If the user
        // really saw the system dialog, don't ask again in this version.
        if (Manifest.permission.POST_NOTIFICATIONS in results && SystemClock.elapsedRealtime() - permissionAskedAt > 600) {
            com.shintopc.cinova.ui.screens.extras.PermissionCenter.markNotificationsPrompted(context)
        }
        startupPermissionsDone = true
        val mediaGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.READ_MEDIA_AUDIO] == true ||
                results[Manifest.permission.READ_MEDIA_VIDEO] == true ||
                hasMediaPermission(context)
        } else {
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        viewModel.onPermissionResult(mediaGranted, false)
        audioCheck++
        val audioPerm = com.shintopc.cinova.ui.screens.extras.PermissionCenter.audioPermission()
        if (musicAccessAsked && audioPerm in results) {
            musicAccessAsked = false
            if (results[audioPerm] != true) com.shintopc.cinova.ui.screens.extras.PermissionCenter.explainDenied(context, audioPerm, "Music access")
        }
    }

    // Videos opens on Hues when there is a network, otherwise on device videos. It follows the
    // connection until the user picks a source themselves; from then on their choice sticks.
    var videoSourcePicked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var videoSource by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(com.shintopc.cinova.ui.screens.online.VideoSource.defaultFor(com.shintopc.cinova.network.Connectivity.isOnline(context)))
    }
    LaunchedEffect(Unit) {
        com.shintopc.cinova.network.Connectivity.online.collect { online ->
            if (!videoSourcePicked) videoSource = com.shintopc.cinova.ui.screens.online.VideoSource.defaultFor(online)
        }
    }
    // Music modes: on device · online (YouTube Music) · mix of both. Saved as a key string.
    // Round 13: Online when there is internet, On device when not, switching by itself as the
    // connection changes. Once the user picks a mode it sticks, except that losing the connection
    // always leaves Online for On device (Online cannot play anything offline).
    // G6-MO1: the mode the user picked (key), null until they pick one.
    var musicModePicked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var musicModeKey by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(com.shintopc.cinova.ui.screens.music.MusicMode.defaultFor(com.shintopc.cinova.network.Connectivity.isOnline(context)).key)
    }
    LaunchedEffect(Unit) {
        com.shintopc.cinova.network.Connectivity.online.collect { online ->
            musicModeKey = com.shintopc.cinova.ui.screens.music.MusicMode.follow(
                com.shintopc.cinova.ui.screens.music.MusicMode.of(musicModeKey), online,
                musicModePicked?.let { com.shintopc.cinova.ui.screens.music.MusicMode.of(it) },
            ).key
        }
    }
    val musicMode = com.shintopc.cinova.ui.screens.music.MusicMode.of(musicModeKey)
    val musicOnline = musicMode == com.shintopc.cinova.ui.screens.music.MusicMode.ONLINE
    // Which tab's source menu is open (Music or Videos route), null = closed.
    var sourceMenuFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(currentRoute) { if (sourceMenuFor != null && sourceMenuFor != currentRoute) sourceMenuFor = null }
    fun openMusic(mode: com.shintopc.cinova.ui.screens.music.MusicMode) { musicModeKey = mode.key; navigateTop(Screen.Music.route) }
    fun openVideos(source: com.shintopc.cinova.ui.screens.online.VideoSource) { videoSourcePicked = true; videoSource = source; navigateTop(Screen.Videos.route) }
    // First run: extensions stay asleep until the welcome screen / tour is finished or skipped.
    // Decided before any screen can call ExtensionManager.start.
    val firstRunAtLaunch = remember { com.shintopc.cinova.ui.screens.extras.SetupGuide.shouldAutoShow(context).also { com.shintopc.cinova.online.OnboardingGate.begin(it) } }
    // NBUG-16 NB16-7: extension and market-playlist update checks run each time the app comes to the
    // front (each keeps its 6 h gate), not only once per activity creation (a TV keeps it for days).
    suspend fun backgroundUpdates() {
        val o = com.shintopc.cinova.online.BackgroundUpdates.run(context.applicationContext) ?: return
        if (o.extensions.installed.isNotEmpty() || o.extensions.updated.isNotEmpty()) com.shintopc.cinova.online.OnlineRepository.refreshAfterExtensionChange()
        val lines = com.shintopc.cinova.online.BackgroundUpdates.messages(o)
        if (lines.isEmpty()) return
        val text = lines.joinToString(". ")
        if (o.extensions.heldBack.isEmpty()) com.shintopc.cinova.ui.components.AppMessages.success(context, text)
        else com.shintopc.cinova.ui.components.AppMessages.info(context, text)
    }
    var firstChecksDone by remember { mutableStateOf(false) }
    var startTick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleStartEffect(Unit) { startTick++; onStopOrDispose { } }
    LaunchedEffect(startTick) { if (firstChecksDone && Build.FINGERPRINT != "robolectric") backgroundUpdates() }
    // Online extensions: load installed ones, then sync updates in the background (like stream playlists).
    LaunchedEffect(Unit) {
        // Round 12: tell the user what the last restore / reset did (applied before this screen).
        com.shintopc.cinova.backup.BackupMeta.takeNote(context)?.let { com.shintopc.cinova.ui.components.AppMessages.success(context, it) }
        ExtensionManager.start(context)
        if (Build.FINGERPRINT == "robolectric") return@LaunchedEffect
        // SPD-4 (ADR-038): while a new user reads the welcome screen, the market list (a small JSON file,
        // nothing is installed or run) is fetched, so the starter extensions begin downloading the moment
        // the guide closes instead of waiting for the list first.
        if (firstRunAtLaunch && com.shintopc.cinova.network.Connectivity.isOnline(context)) launch {
            runCatching { com.shintopc.cinova.online.ExtensionMarket.load(context.applicationContext) }
        }
        // A new user first finishes (or skips) the welcome screen and tour: no installs, syncs or
        // "extension updated" messages over it.
        com.shintopc.cinova.online.OnboardingGate.awaitOpen()
        // SPD-3 (ADR-038): a new user already waited for the welcome screen; returning users keep the pause
        // so the first frames stay smooth.
        kotlinx.coroutines.delay(com.shintopc.cinova.online.StartupSpeed.firstChecksDelayMs(firstRunAtLaunch))
        // Owner decision 2026-11-21: no third-party "starter" extensions are installed on first run
        // (B-26: one ran a WebView on the main thread and showed a donation dialog). The Yumeiro
        // master extension (E1) will be the only built-in source; until then Get started lets the user pick.
        backgroundUpdates()
        firstChecksDone = true
    }

    LaunchedEffect(Unit) {
        startupPermissionsDone = true
    }

    val isSettings = currentRoute == Screen.Settings.route
    LaunchedEffect(Unit) { com.shintopc.cinova.notify.Inbox.ensureLoaded(context) }
    val inboxUnread by com.shintopc.cinova.notify.Inbox.unread.collectAsStateWithLifecycle()
    val appPage by com.shintopc.cinova.ui.screens.extras.AppPages.page.collectAsStateWithLifecycle()
    val isOnline by com.shintopc.cinova.network.Connectivity.online.collectAsStateWithLifecycle()
    val sourceExtCount = com.shintopc.cinova.online.ExtensionManager.state.collectAsStateWithLifecycle().value.installed.count { it.enabled }
    val updateDialogOpen by remember { com.shintopc.cinova.update.UpdateManager.get(context).dialogVisible }.collectAsStateWithLifecycle()
    val inPip by com.shintopc.cinova.player.PipController.inPip.collectAsStateWithLifecycle()
    val isEqualizer = currentRoute == Screen.Equalizer.route
    val isSubpage = isSettings || isEqualizer || isSubRoute(currentRoute)

    val topBarTitle = when (currentRoute) {
        Screen.Home.route -> "CINOVA"
        Screen.Videos.route -> "Videos"
        Screen.Library.route -> "My videos"
        Screen.Stream.route -> "Stream"
        Screen.Settings.route -> "Settings"
        else -> "CINOVA"
    }

    // Typeahead for the top-bar search: recent searches plus matching songs, artists, albums and videos.
    var recentTick by remember { mutableStateOf(0) }
    // R16 (G1 H10): ranked on a background thread after a short pause in typing. It folds up to
    // 600 titles (Unicode normalise + two regex passes each) and reads the recent-search prefs,
    // which ran in composition on the main thread on every keystroke (StrictMode, run 43683520404).
    val onlineSearchFlag = remember(context) { com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.TV4_ONLINE_SEARCH) }
    val topBarSuggestions by androidx.compose.runtime.produceState(emptyList<com.shintopc.cinova.ui.components.Suggestion>(), searchQuery, filteredTracks, albums, artists, filteredVideos, recentTick) {
        if (searchQuery.isBlank()) { value = emptyList(); return@produceState }
        kotlinx.coroutines.delay(120)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val c = buildList {
                addAll(com.shintopc.cinova.ui.components.RecentSearches.asSuggestions(context, "library"))
                filteredTracks.take(200).forEach { add(com.shintopc.cinova.ui.components.Suggestion(it.title, SuggestionKind.SONG, it.artist.takeIf { a -> a.isNotBlank() && !a.startsWith("<") })) }
                artists.take(100).forEach { add(com.shintopc.cinova.ui.components.Suggestion(it.name, SuggestionKind.ARTIST, "Artist")) }
                albums.take(100).forEach { add(com.shintopc.cinova.ui.components.Suggestion(it.name, SuggestionKind.ALBUM, "Album · ${it.artist}")) }
                filteredVideos.take(200).forEach { add(com.shintopc.cinova.ui.components.Suggestion(it.title, SuggestionKind.VIDEO, it.folderName.takeIf { f -> f.isNotBlank() })) }
            }
            com.shintopc.cinova.ui.components.SearchSuggest.rank(searchQuery, c, limit = 7)
        }
    }

    val offlineExits = remember {
        com.shintopc.cinova.ui.components.OfflineExits(
            deviceMusic = { openMusic(com.shintopc.cinova.ui.screens.music.MusicMode.DEVICE) },
            deviceVideos = { openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE) },
            downloads = { navigateSub(Screen.Downloads.route) },
            library = { navigateTop(Screen.Library.route) },
        )
    }
    val reducedMotionOn = remember { com.shintopc.cinova.ui.components.isReducedMotion(context) }
    val ambientColor = com.shintopc.cinova.ui.theme.rememberAmbientColor(playbackState.currentTrack?.albumArtUri)
    androidx.compose.runtime.CompositionLocalProvider(
        com.shintopc.cinova.ui.components.LocalIsPlaying provides playbackState.isPlaying,
        com.shintopc.cinova.ui.components.LocalCurrentTrackId provides playbackState.currentTrack?.id,
        com.shintopc.cinova.ui.components.LocalReducedMotion provides reducedMotionOn,
        com.shintopc.cinova.ui.components.LocalOfflineExits provides offlineExits,
        com.shintopc.cinova.ui.theme.LocalAmbientColor provides ambientColor,
    ) {
    // The tab chrome (top bar + dock) belongs to the tab layer, not to the Scaffold: it slides out
    // together with the tab page when a sub-page opens and comes back with it on Back. Before, the
    // bars vanished the instant the route changed, so the outgoing tab (e.g. Videos → Yumix) lost
    // its header, jumped to full screen and only then gave way to Extensions. [tabRoute] freezes the
    // last tab so the leaving bars keep their title while they animate out.
    val lastTabRoute = remember { mutableStateOf(currentRoute) }
    if (!isSubpage && lastTabRoute.value != currentRoute) lastTabRoute.value = currentRoute
    val tabRoute = lastTabRoute.value
    var tabTopH by remember { mutableStateOf(0.dp) }
    var tabBottomH by remember { mutableStateOf(0.dp) }
    val tabTopBar: @Composable () -> Unit = {
                val kanaOn = com.shintopc.cinova.ui.components.kanaEnabled()
                val homeProfiles by com.shintopc.cinova.profiles.Profiles.profiles.collectAsState()
                val homeProfileId by com.shintopc.cinova.profiles.Profiles.currentFlow.collectAsState()
                val homeProfileName = homeProfiles.firstOrNull { it.id == homeProfileId }?.name ?: "Me"
                run {
                    MTTopBar(
                        // Home keeps the signature mark; Music and Videos show their source as the title.
                        title = when (tabRoute) {
                            Screen.Home.route -> greetingForNow()
                            Screen.Videos.route -> "Videos"
                            else -> topBarTitle
                        },
                        sourceLabel = when (tabRoute) {
                            Screen.Videos.route -> videoSource.label
                            else -> null
                        },
                        overline = when (tabRoute) {
                            Screen.Home.route -> "CINOVA"
                            Screen.Videos.route -> com.shintopc.cinova.ui.components.Kana.overline("映像", "WATCH", kanaOn)
                            else -> com.shintopc.cinova.ui.components.Kana.overline(androidx.compose.runtime.remember(topBarTitle) { com.shintopc.cinova.ui.components.Kana.forTitle(topBarTitle) }, null, kanaOn)
                        },
                        onTitleClick = if (tabRoute == Screen.Videos.route) {
                            { sourceMenuFor = if (sourceMenuFor == tabRoute) null else tabRoute }
                        } else null,
                        titleExpanded = sourceMenuFor == tabRoute,
                        titleTag = when (tabRoute) { Screen.Videos.route -> "video_source_switch"; else -> null },
                        searchQuery = searchQuery,
                        onSearchQueryChange = viewModel::onSearchQueryChange,
                        suggestions = topBarSuggestions,
                        onSubmit = { q -> com.shintopc.cinova.ui.components.RecentSearches.add(context, "library", q); recentTick++ },
                        onSettingsClick = { navigateSub(Screen.Settings.route) },
                        onInboxClick = { com.shintopc.cinova.ui.screens.extras.AppPages.open(com.shintopc.cinova.ui.screens.extras.AppPages.Page.INBOX) },
                        unreadCount = inboxUnread,
                        // Videos (Hues / YouTube / device) and Stream have their own search box, so does online Music.
                        // One search entry per tab, always the magnifier up here (no fixed boxes on the page).
                        showSearch = when (tabRoute) {
                            Screen.Stream.route -> false
                            Screen.Videos.route -> videoSource != com.shintopc.cinova.ui.screens.online.VideoSource.LIVE
                            else -> true
                        },
                        onSearchClick = { navigateSub(Screen.OnlineSearch.route) },
                        searchDescription = "Search online",
                        offline = !isOnline,
                        onSearchOnline = if (onlineSearchFlag) ({ q ->
                            com.shintopc.cinova.ui.screens.online.OnlineSearchPending.query = q
                            navigateSub(Screen.OnlineSearch.route)
                        }) else null,
                        profileName = if (tabRoute == Screen.Home.route) homeProfileName else null,
                        onProfileClick = if (tabRoute == Screen.Home.route) ({
                            com.shintopc.cinova.ui.screens.settings.SettingsLaunch.request(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.PROFILES)
                            navigateSub(Screen.Settings.route)
                        }) else null,
                    )
                }
    }
    val tvLayout = com.shintopc.cinova.ui.tv.LocalTvMode.current
    // Focus target of the TV rail's selected tab (pages send D-pad Left here).
    val railFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // X9-4: the page that holds focus (-1: none). See TvPageFocus.
    val focusedTabPage = remember { androidx.compose.runtime.mutableIntStateOf(-1) }
    if (tvLayout) LaunchedEffect(tabPager) {
        androidx.compose.runtime.snapshotFlow { Triple(tabPager.settledPage, focusedTabPage.intValue, tabPager.isScrollInProgress) }
            .collect { (settled, focused, scrolling) ->
                if (com.shintopc.cinova.ui.tv.TvPageFocus.isStranded(settled, focused, scrolling)) {
                    android.util.Log.i("YuTvFocus", "focus left on page $focused after the tab changed to $settled → rail")
                    runCatching { railFocus.requestFocus() }
                }
            }
    }
    val onBarNavigate: (String) -> Unit = { route ->
        val shortcut = com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.of(route.removePrefix(com.shintopc.cinova.ui.navigation.NavPrefs.SHORTCUT_PREFIX))
        when (if (route.startsWith(com.shintopc.cinova.ui.navigation.NavPrefs.SHORTCUT_PREFIX)) shortcut else null) {
            null -> {
                if (route == Screen.Videos.route &&
                    videoSource == com.shintopc.cinova.ui.screens.online.VideoSource.LIVE &&
                    com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.LIVE in navConfig.shortcuts
                ) {
                    openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE)
                } else {
                    navigateTop(route)
                }
            }
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.LIVE -> openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.LIVE)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.DOWNLOADS -> navigateSub(Screen.Downloads.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.EXTENSIONS -> navigateSub(Screen.Extensions.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.SOURCES -> navigateSub(Screen.SourcesHub.route(0))
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.SEARCH -> navigateSub(Screen.OnlineSearch.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.WEBSITES -> navigateSub(Screen.WebSites.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.YUMIX -> openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.MY_LIST -> navigateSub(Screen.OnlineLibrary.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.HISTORY -> navigateSub(Screen.OnlineHistory.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.MARKET -> navigateSub(Screen.ExtensionMarket.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.HEALTH -> navigateSub(Screen.SourceHealth.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.WATCH_TOGETHER -> navigateSub(Screen.WatchTogether.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.SETTINGS -> navigateSub(Screen.Settings.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.TORRENT_HUB -> {
                if (navController.currentDestination?.route != Screen.TorrentHub.route) {
                    navigateSub(Screen.TorrentHub.route)
                }
            }
            // OL-10: the newer pages.
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.PROFILES -> {
                com.shintopc.cinova.ui.screens.settings.SettingsLaunch.request(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.PROFILES)
                navigateSub(Screen.Settings.route)
            }
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.STATS -> navigateSub(Screen.Stats.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.UPCOMING -> navigateSub(Screen.OnlineUpcoming.route)
            com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.TRACKING -> navigateSub(Screen.Tracking.route)
        }
    }
    val renderBottomBar: @Composable (String) -> Unit = { activeRoute ->
                run {
                    // One floating dock: the mini player joins the nav bar while music is playing.
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Column(modifier = Modifier.fillMaxWidth().widthIn(max = com.shintopc.cinova.ui.components.DockMaxWidth)) {
                        // ArchiveTune-style dock: with music playing, the mini player sits right on
                        // the nav bar (small junction corners, rounded outer corners) as one piece.
                        // On the TV layout the rail is the navigation, so the mini player floats alone.
                        val castState by com.shintopc.cinova.cast.CastSupport.state.collectAsState()
                        var expandedCastOpen by remember { mutableStateOf(false) }
                        if (expandedCastOpen) {
                            com.shintopc.cinova.ui.screens.video.ExpandedCastDialog(
                                onDismiss = { expandedCastOpen = false },
                            )
                        }
                        if (activePlayingVideo == null || videoMinimized) {
                            com.shintopc.cinova.ui.screens.video.MiniCastBar(
                                attachedToNav = !tvLayout && playbackState.currentTrack == null && castState.isConnected && castState.mediaLoaded,
                                onOpenExpanded = { expandedCastOpen = true },
                            )
                        }
                        val dockJoined = playbackState.currentTrack != null && !tvLayout
                        MiniPlayerBar(
                            attachedToNav = dockJoined,
                            playbackState = playbackState,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNext = viewModel::next,
                            onPrevious = viewModel::previous,
                            onClick = viewModel::openNowPlaying,
                            onClose = viewModel::stopPlayback,
                            positionMs = positionProvider
                        )

                        if (!tvLayout) MTBottomBar(
                            currentRoute = activeRoute,
                            items = barItems,
                            onNavigateToRoute = { route -> if (route != activeRoute) onBarNavigate(route) },
                            joinedWithMiniPlayer = dockJoined,
                        )
                    }
                    }
                }
    }
    val liveBarRoute = com.shintopc.cinova.ui.navigation.NavPrefs.SHORTCUT_PREFIX + com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.LIVE.id
    val activeTabBarRoute = if (
        tabRoute == Screen.Videos.route &&
        videoSource == com.shintopc.cinova.ui.screens.online.VideoSource.LIVE &&
        com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.LIVE in navConfig.shortcuts
    ) liveBarRoute else tabRoute
    val tabBottomBar: @Composable () -> Unit = { renderBottomBar(activeTabBarRoute) }
    Box(modifier = Modifier.fillMaxSize().pageBackground()) {
        // GATE-1-RENDER: first-use GPU programs compile in idle frames, drawn under every page.
        com.shintopc.cinova.ui.components.ShaderPrewarmHost(remember { com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.SHADER_PREWARM) })
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .testTag("app_root_scaffold"),
            containerColor = Color.Transparent,
        ) { innerPadding ->
            // Each layer keeps its own padding through the page transition. The bars disappear the
            // moment a sub-page opens; with one shared padding the outgoing tab (e.g. Yumix) jumped
            // to full screen for the length of the slide before Extensions / Sources appeared, and
            // the reverse on Back. Tabs keep the padding they had with bars, sub-pages theirs.
            val layoutDir = androidx.compose.ui.platform.LocalLayoutDirection.current
            val nowPad = PaddingValues(
                innerPadding.calculateStartPadding(layoutDir), innerPadding.calculateTopPadding(),
                innerPadding.calculateEndPadding(layoutDir), innerPadding.calculateBottomPadding(),
            )
            val density = androidx.compose.ui.platform.LocalDensity.current
            val isHomeOverlayTab = tabRoute == Screen.Home.route && !tvLayout
            val tabNow = PaddingValues(
                innerPadding.calculateStartPadding(layoutDir) + (if (tvLayout) com.shintopc.cinova.ui.tv.TvRailWidth else 0.dp),
                if (isHomeOverlayTab) 0.dp else maxOf(tabTopH, innerPadding.calculateTopPadding()),
                innerPadding.calculateEndPadding(layoutDir),
                if (isHomeOverlayTab) 0.dp else maxOf(tabBottomH, innerPadding.calculateBottomPadding()),
            )
            val tabPad = remember { mutableStateOf(tabNow) }
            val subPad = remember { mutableStateOf(nowPad) }
            if (subPad.value != nowPad) subPad.value = nowPad
            if (tabPad.value != tabNow) tabPad.value = tabNow
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                // No tab swipes under the full-screen video or Now Playing.
                val tabSwipeEnabled = (activePlayingVideo == null || videoMinimized) && !isNowPlayingExpanded
                val nextFramePages = remember { com.shintopc.cinova.ui.components.NextFramePages(com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.TAB_NEXT_FRAME)) }
                val tabPage: @Composable (Int) -> Unit = { page ->
                    when (pageItems[page].route) {
                        Screen.Home.route -> {
                            val huesEngine by com.shintopc.cinova.online.ExtensionManager.state.collectAsState()
                            val onlineHistoryAll by com.shintopc.cinova.online.OnlineHistory.entries.collectAsState()
                            val adultOn by com.shintopc.cinova.online.OnlineSettings.adult.collectAsState()
                            val adultPrivate by com.shintopc.cinova.online.OnlineSettings.adultPrivate.collectAsState()
                            val onlineHistory = remember(onlineHistoryAll, adultOn, adultPrivate) { com.shintopc.cinova.online.OnlineHistory.forFeed(onlineHistoryAll, adultOn, adultPrivate) }
                            val homeResumeVideo = remember(onlineHistory) {
                                val online = onlineHistory.firstOrNull()
                                online?.let {
                                    com.shintopc.cinova.ui.screens.home.ResumeVideo(
                                        title = it.name, subtitle = listOfNotNull(it.episodeLabel, it.api).joinToString(" · "),
                                        thumbnail = it.posterUrl, thumbnailHeaders = it.posterHeaders, progress = it.fraction,
                                        onClick = { openOnline(it.toItem()) },
                                    )
                                }
                            }
                            OpaquePage {
                            com.shintopc.cinova.ui.components.AfterFirstFrame(enabled = homeUnderColdSplash) {
                            HomeScreen(
                                stats = stats,
                                allTracks = filteredTracks,
                                recentlyPlayed = recentlyPlayed,
                                mostPlayed = mostPlayed,
                                recentVideos = filteredVideos,
                                selectedTrack = playbackState.currentTrack,
                                onTrackClick = { track, queue ->
                                    viewModel.playTrack(track, queue)
                                },
                                onTrackOptionsClick = viewModel::openTrackOptions,
                                onVideoClick = viewModel::playVideo,
                                onToggleVideoFavorite = viewModel::toggleVideoFavorite,
                                onVideoOptionsClick = viewModel::showVideoDetails,
                                onToggleFavorite = viewModel::onToggleFavorite,
                                onRescanClick = viewModel::scanMedia,
                                onNavigateToMusic = { openMusic(com.shintopc.cinova.ui.screens.music.MusicMode.DEVICE) },
                                onNavigateToVideos = { videoSourcePicked = true; videoSource = com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE; navigateTop(Screen.Videos.route) },
                                onOpenYouTubeMusic = { openMusic(com.shintopc.cinova.ui.screens.music.MusicMode.ONLINE) },
                                onOpenMix = { openMusic(com.shintopc.cinova.ui.screens.music.MusicMode.MIX) },
                                onOpenShortcut = { sc ->
                                    fun settings(c: com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category) {
                                        com.shintopc.cinova.ui.screens.settings.SettingsLaunch.request(c)
                                        navigateSub(Screen.Settings.route)
                                    }
                                    when (sc) {
                                        // OL-9: the newer pages.
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.PROFILES -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.PROFILES)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.STATS -> navigateSub(Screen.Stats.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.UPCOMING -> navigateSub(Screen.OnlineUpcoming.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.SEARCH -> navigateSub(Screen.OnlineSearch.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.MY_LIST -> navigateSub(Screen.OnlineLibrary.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.HISTORY -> navigateSub(Screen.OnlineHistory.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.MARKET -> navigateSub(Screen.ExtensionMarket.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.WEBSITES -> navigateSub(Screen.WebSites.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.SOURCE_HEALTH -> navigateSub(Screen.SourceHealth.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.TOGETHER -> navigateSub(Screen.WatchTogether.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.THEME -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.APPEARANCE)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.DNS, com.shintopc.cinova.ui.screens.home.HomeShortcut.NETWORK -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.NETWORK)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.TRACKING -> navigateSub(Screen.Tracking.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.PLAYER -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.PLAYER)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.NAV_BAR -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.NAVIGATION)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.PRIVACY -> settings(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.PRIVACY)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.BACKUP -> navigateSub(Screen.Backup.route)
                                        com.shintopc.cinova.ui.screens.home.HomeShortcut.SETTINGS -> navigateSub(Screen.Settings.route)
                                    }
                                },
                                onOpenSources = { navigateSub(Screen.SourcesHub.route(0)) },
                                onOpenOnlineTitle = openOnline,
                                onOpenHues = { videoSourcePicked = true; videoSource = com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE; navigateTop(Screen.Videos.route) },
                                onOpenLive = { openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.LIVE) },
                                onOpenSearch = { navigateSub(Screen.OnlineSearch.route) },
                                onOpenHueStore = { navigateSub(Screen.Extensions.route) },
                                huesCount = huesEngine.installed.count { it.enabled },
                                yumixSources = run {
                                    val adultOn by com.shintopc.cinova.online.OnlineSettings.adult.collectAsState()
                                    val adultPrivate by com.shintopc.cinova.online.OnlineSettings.adultPrivate.collectAsState()
                                    val allProfiles by com.shintopc.cinova.profiles.Profiles.profiles.collectAsState()
                                    val currentProfileId by com.shintopc.cinova.profiles.Profiles.currentFlow.collectAsState()
                                    val mode = remember(allProfiles, currentProfileId) {
                                        allProfiles.firstOrNull { it.id == currentProfileId }?.contentMode ?: com.shintopc.cinova.profiles.Profiles.ContentMode.STANDARD
                                    }
                                    remember(huesEngine.generation, huesEngine.usable, adultOn, adultPrivate, mode) {
                                        com.shintopc.cinova.online.ExtensionManager.feedProviders(adultOn, adultPrivate, mode).size
                                    }
                                },
                                onNavigateToLibrary = { navigateTop(Screen.Library.route) },
                                onNavigateToSettings = { navigateSub(Screen.Settings.route) },
                                onNavigateToEqualizer = { navigateSub(Screen.Equalizer.route) },
                                onOpenDownloads = { navigateSub(Screen.Downloads.route) },
                                isPlaying = playbackState.isPlaying,
                                durationMs = playbackState.durationMs,
                                positionMs = positionProvider,
                                onTogglePlayPause = viewModel::togglePlayPause,
                                onOpenNowPlaying = viewModel::openNowPlaying,
                                resumeVideo = homeResumeVideo,
                                onResumeTrack = { t, q, at ->
                                    // G6-QP: Home picked the queue (saved queue, or the old fallback).
                                    viewModel.playTrack(t, q.ifEmpty { listOf(t) }, at)
                                },
                                onPlayYouTube = { item, list ->
                                    if (item.music) {
                                        com.shintopc.cinova.youtube.YtHistory.record(context, item)
                                        val queue = list.map { com.shintopc.cinova.youtube.YouTubePlayback.toTrack(it) }
                                        viewModel.playTrack(com.shintopc.cinova.youtube.YouTubePlayback.toTrack(item), queue)
                                    } else {
                                        com.shintopc.cinova.youtube.YouTubePlayback.playVideo(context, item)
                                    }
                                },
                                onOpenRow = { row -> navigateSub(Screen.OnlineRow.route(row.api, row.title, row.pageName.orEmpty(), row.pageData.orEmpty())) },
                            )
                            }
                            }
                        }
                        Screen.Music.route -> {
                            OpaquePage {
                            Column(Modifier.fillMaxSize()) {
                            com.shintopc.cinova.ui.components.FadeThrough(musicMode, Modifier.weight(1f), label = "music_mode") { mm ->
                            if (mm == com.shintopc.cinova.ui.screens.music.MusicMode.MIX) {
                                com.shintopc.cinova.ui.screens.music.MusicMixScreen(
                                    tracks = filteredTracks,
                                    mostPlayed = mostPlayed,
                                    recentlyPlayed = recentlyPlayed,
                                    currentTrackId = playbackState.currentTrack?.id,
                                    onPlayTrack = { track, queue -> viewModel.playTrack(track, queue) },
                                    onPlayOnline = { item, list ->
                                        com.shintopc.cinova.youtube.YtHistory.record(context, item.copy(music = true))
                                        val queue = list.map { com.shintopc.cinova.youtube.YouTubePlayback.toTrack(it) }
                                        viewModel.playTrack(com.shintopc.cinova.youtube.YouTubePlayback.toTrack(item), queue)
                                    },
                                    onOpenDevice = { musicModeKey = com.shintopc.cinova.ui.screens.music.MusicMode.DEVICE.key },
                                    onOpenOnline = { musicModeKey = com.shintopc.cinova.ui.screens.music.MusicMode.ONLINE.key },
                                )
                            } else if (mm == com.shintopc.cinova.ui.screens.music.MusicMode.ONLINE) {
                                Column(Modifier.fillMaxSize()) {
                                if (!isOnline) com.shintopc.cinova.ui.components.OfflineNotice("YouTube Music", tag = "offline_notice_music")
                                com.shintopc.cinova.ui.screens.youtube.YouTubeMusicScreen(onPlay = { item, list ->
                                    com.shintopc.cinova.youtube.YtHistory.record(context, item.copy(music = true))
                                    val queue = list.map { com.shintopc.cinova.youtube.YouTubePlayback.toTrack(it) }
                                    viewModel.playTrack(com.shintopc.cinova.youtube.YouTubePlayback.toTrack(item), queue)
                                })
                                }
                            } else
                            MusicScreen(
                                tracks = filteredTracks,
                                albums = albums,
                                artists = artists,
                                folders = folders,
                                stats = stats,
                                currentPlayingTrack = playbackState.currentTrack,
                                isPlaying = playbackState.isPlaying,
                                activeTab = activeMusicTab,
                                currentSort = trackSort,
                                isSelectionMode = isSelectionMode,
                                selectedTrackIds = selectedTrackIds,
                                onTabChange = viewModel::onMusicTabChange,
                                onSortChange = viewModel::onSortChange,
                                onTrackClick = { track, queue ->
                                    viewModel.playTrack(track, queue)
                                },
                                onToggleFavorite = viewModel::onToggleFavorite,
                                onTrackOptionsClick = viewModel::openTrackOptions,
                                onToggleSelectionMode = viewModel::toggleSelectionMode,
                                onToggleTrackSelection = viewModel::toggleTrackSelection,
                                onSelectAll = viewModel::selectAllTracks,
                                onClearSelection = viewModel::clearSelection,
                                onPlaySelected = viewModel::playSelectedTracks,
                                onAddSelectedToQueue = viewModel::addSelectedToQueue,
                                onAddSelectedToFavorites = viewModel::addSelectedToFavorites,
                                onAddSelectedToPlaylist = {
                                    viewModel.openAddToPlaylist(selectedTrackIds.toList())
                                },
                                onRescanClick = viewModel::scanMedia,
                                audioAccess = audioAccess,
                                onRequestPermission = {
                                    // G6-SP1: ask for music access; the answer is explained (ER-11 flow).
                                    musicAccessAsked = true
                                    permissionsLauncher.launch(arrayOf(com.shintopc.cinova.ui.screens.extras.PermissionCenter.audioPermission()))
                                }
                            )
                            }
                            }
                            }
                        }
                        Screen.Videos.route -> {
                            Box(Modifier.fillMaxSize().background(Color.Black)) {
                            Column(Modifier.fillMaxSize().background(Color.Black)) {
                            val extState by com.shintopc.cinova.online.ExtensionManager.state.collectAsState()
                            if (!isOnline && videoSource != com.shintopc.cinova.ui.screens.online.VideoSource.DEVICE) {
                                com.shintopc.cinova.ui.components.OfflineNotice(
                                    when (videoSource) {
                                        com.shintopc.cinova.ui.screens.online.VideoSource.LIVE -> "Live TV"
                                        else -> "Cinova"
                                    },
                                    tag = "offline_notice_videos",
                                )
                            }
                            // Round 8: the source switch fades through instead of cutting to the new page.
                            com.shintopc.cinova.ui.components.FadeThrough(videoSource, Modifier.weight(1f), label = "video_source") { vs ->
                            if (vs == com.shintopc.cinova.ui.screens.online.VideoSource.LIVE) {
                                StreamScreen(
                                    onOpenPlaylist = { id -> navigateSub(Screen.PlaylistDetail.route(id)) },
                                    onOpenMarket = { navigateSub(Screen.Market.route) },
                                    onOpenWebsites = { navigateSub(Screen.WebSites.route) },
                                )
                            } else {
                                OnlineHomeScreen(
                                    onOpenSearch = { navigateSub(Screen.OnlineSearch.route) },
                                    onOpenTitle = openOnline,
                                    onOpenExtensions = { navigateSub(Screen.Extensions.route) },
                                    onOpenMarket = { navigateSub(Screen.ExtensionMarket.route) },
                                    onOpenRow = { row -> navigateSub(Screen.OnlineRow.route(row.api, row.title, row.pageName.orEmpty(), row.pageData.orEmpty())) },
                                    onOpenHistory = { navigateSub(Screen.OnlineHistory.route) },
                                    onOpenInfo = { navigateSub(Screen.OnlineTitle.route(it.api, it.url)) },
                                    onOpenLibrary = { navigateSub(Screen.OnlineLibrary.route) },
                                    onOpenUpcoming = { navigateSub(Screen.OnlineUpcoming.route) },
                                )
                            }
                            }
                            }
                            }
                        }
                        Screen.Library.route -> {
                            Box(Modifier.fillMaxSize().background(Color.Black)) {
                                com.shintopc.cinova.ui.screens.library.VideoLibraryContent(
                                    deviceContinue = continueWatchingVideos,
                                    onOpenTitle = openOnline,
                                    onPlayVideo = viewModel::playVideo,
                                    onBrowseOnline = {
                                        videoSourcePicked = true
                                        videoSource = com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE
                                        navigateTop(Screen.Videos.route)
                                    },
                                    onOpenHistory = { navigateSub(Screen.OnlineHistory.route) },
                                    onOpenDownloads = { navigateSub(Screen.Downloads.route) },
                                    header = {
                                        val h by com.shintopc.cinova.online.OnlineHistory.entries.collectAsState()
                                        val b by com.shintopc.cinova.online.OnlineBookmarks.items.collectAsState()
                                        val d by com.shintopc.cinova.online.download.PrivateDownloads.visibleState()
                                        com.shintopc.cinova.ui.screens.library.VideoLibraryHero(
                                            historyCount = h.size,
                                            savedCount = b.count { it.listed },
                                            downloadCount = d.size,
                                            onHistory = { navigateSub(Screen.OnlineHistory.route) },
                                            onDownloads = { navigateSub(Screen.Downloads.route) },
                                            onTogether = { navigateSub(Screen.WatchTogether.route) },
                                            onSources = { navigateSub(Screen.SourcesHub.route()) },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                NavHost(
                    navController = navController,
                    startDestination = Screen.Home.route,
                    // Pages are opaque and slide (no cross-fade of two half-transparent pages, which
                    // read as two pages mixed together): a sub-page comes in from the right over the
                    // page below, which drifts a little to the left; Back reverses it. Switching
                    // tabs happens inside the pager, so it never runs these.
                    // Round 8: shared push / pop motion (PageMotion). 420 ms emphasized push with the page
                    // underneath drifting and dimming a little; Back is the same motion reversed (OWN-14).
                    enterTransition = { com.shintopc.cinova.ui.components.PageMotion.push(reducedMotionOn) },
                    exitTransition = { com.shintopc.cinova.ui.components.PageMotion.pushExit(reducedMotionOn) },
                    popEnterTransition = { com.shintopc.cinova.ui.components.PageMotion.popEnter(reducedMotionOn) },
                    popExitTransition = { com.shintopc.cinova.ui.components.PageMotion.popExit(reducedMotionOn) },
                    // R19 NAV-1: the system Back gesture runs these, not popEnter / popExit (library default: scale-down).
                    predictivePopEnterTransition = { _ -> com.shintopc.cinova.ui.components.PageMotion.predictivePopEnter(reducedMotionOn) },
                    predictivePopExitTransition = { _ -> com.shintopc.cinova.ui.components.PageMotion.predictivePopExit(reducedMotionOn) },
                    sizeTransform = null
                ) {
                    // The five bottom-bar tabs live in one pager: swipe anywhere on a page (rows and
                    // carousels keep their own drags first), the page follows the finger like Facebook / Instagram.
                    composable(Screen.Home.route) {
                        // NAV-1: coming back to Home (pop) shows the tab content in the first frame, not a blank page.
                        remember { nextFramePages.restoring(); true } // once per Home entry composition (lint: remember must not return Unit)
                        // One opaque layer: page background, the tab pager and the tab chrome
                        // (top bar, dock), so the whole tab moves as one piece in page transitions.
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(if (tabRoute == Screen.Home.route) Modifier.background(Color.Black) else Modifier.pageBackground()),
                        ) {
                            HorizontalPager(
                                state = tabPager,
                                userScrollEnabled = tabSwipeEnabled,
                                key = { pageItems[it].route },
                                beyondViewportPageCount = 0,
                                // R15: no page nested-scroll connection. The default one takes every
                                // UserInput pre-scroll from the page while the pager sits between pages,
                                // and a focused card's bring-into-view is UserInput: the card scrolled
                                // the pager, the pager settled back, forever (1,717 state applies in 3 s,
                                // DefaultPagerNestedScrollConnection.onPreScroll on main, run 43650046635).
                                // Rows and carousels keep their own drags; the pager still follows the
                                // finger through its own scrollable.
                                pageNestedScrollConnection = TabPagerNoNestedScroll,
                                modifier = Modifier.fillMaxSize().padding(tabPad.value).consumeWindowInsets(tabPad.value)
                                    .graphicsLayer { alpha = tabFade.value; translationX = tabShift.value * 28.dp.toPx() }
                                    .testTag("tab_pager"),
                            ) { page ->
                                // R16 (G1 H5, run 43694972929): on TV, D-pad Left at a page's edge let the
                                // pager lay out the previous page and move focus into it (the tab changed
                                // instead of the rail opening). Pages are focus groups: Left out goes to
                                // the rail's selected tab, Right out stays on the page.
                                if (tvLayout) Box(
                                    Modifier.fillMaxSize()
                                        .focusProperties {
                                            // TV 45045033098 h5: Right from the rail put focus into Home, a page the
                                            // pager still kept off screen after the jump to Music, so the pager slid back
                                            // to Home. Only the page on screen (or being moved to) can take focus.
                                            onEnter = { if (page != tabPager.settledPage && page != tabPager.targetPage) cancelFocusChange() }
                                            onExit = {
                                                when (requestedFocusDirection) {
                                                    androidx.compose.ui.focus.FocusDirection.Left -> { cancelFocusChange(); runCatching { railFocus.requestFocus() } }
                                                    androidx.compose.ui.focus.FocusDirection.Right -> cancelFocusChange()
                                                    else -> Unit
                                                }
                                            }
                                        }
                                        .focusGroup()
                                        .onFocusChanged { st ->
                                            if (st.hasFocus) focusedTabPage.intValue = page
                                            else if (focusedTabPage.intValue == page) focusedTabPage.intValue = -1
                                        },
                                    propagateMinConstraints = true,
                                ) { tabPage(page) } else {
                                    // GATE-1-VIDEOS-LOWRAM: the jump frame composes the page, its content comes a frame later.
                                    val waitFrame = remember { nextFramePages.deferNext() }
                                    com.shintopc.cinova.ui.components.NextFramePage(waitFrame) { tabPage(page) }
                                }
                            }
                            val railPad = if (tvLayout) com.shintopc.cinova.ui.tv.TvRailWidth else 0.dp
                            if (tabRoute != Screen.Home.route || tvLayout) {
                                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = railPad).onSizeChanged { with(density) { it.height.toDp() }.let { h -> if (h != tabTopH) tabTopH = h } }) { tabTopBar() }
                            }
                            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = railPad).onSizeChanged { with(density) { it.height.toDp() }.let { h -> if (h != tabBottomH) tabBottomH = h } }) { tabBottomBar() }
                            if (tvLayout) com.shintopc.cinova.ui.tv.TvNavRail(
                                currentRoute = activeTabBarRoute,
                                selectedFocus = railFocus,
                                items = barItems,
                                onNavigate = onBarNavigate,
                                onSettings = { navigateSub(Screen.Settings.route) },
                                modifier = Modifier.align(Alignment.CenterStart),
                            )
                        }
                    }
                    // Old direct routes of the tabs (deep links, saved state) land on the pager page.
                    composable(Screen.Music.route) { LaunchedEffect(Unit) { navigateTop(Screen.Music.route) } }
                    composable(Screen.Videos.route) { LaunchedEffect(Unit) { navigateTop(Screen.Videos.route) } }
                    composable(Screen.Stream.route) { LaunchedEffect(Unit) { openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.LIVE) } }
                    composable(Screen.Library.route) { LaunchedEffect(Unit) { navigateTop(Screen.Library.route) } }

                    page(subPad, Screen.OnlineSearch.route) {
                        OpaquePage {
                        OnlineSearchScreen(
                            onBack = popSub,
                            onOpenTitle = openOnline,
                            onOpenExtensions = { navigateSub(Screen.Extensions.route) },
                            onSearchTorrents = { q ->
                                com.shintopc.cinova.torrenthub.ui.TorrentHubSearchPending.query = q
                                navigateSub(Screen.TorrentHub.route)
                            },
                            currentRoute = { navController.currentBackStackEntry?.destination?.route },
                        )
                        }
                    }
                    page(
                        subPad,
                        Screen.OnlineTitle.route,
                        arguments = listOf(
                            navArgument(Screen.OnlineTitle.ARG_API) { type = NavType.StringType; defaultValue = "" },
                            navArgument(Screen.OnlineTitle.ARG_URL) { type = NavType.StringType; defaultValue = "" },
                        ),
                    ) { entry ->
                        OpaquePage {
                        OnlineDetailScreen(
                            api = entry.arguments?.getString(Screen.OnlineTitle.ARG_API).orEmpty(),
                            url = entry.arguments?.getString(Screen.OnlineTitle.ARG_URL).orEmpty(),
                            onBack = popSub,
                            onOpenTitle = openOnline,
                            onOpenExtensions = { navigateSub(Screen.Extensions.route) },
                        )
                        }
                    }
                    page(
                        subPad,
                        Screen.OnlineRow.route,
                        arguments = listOf(Screen.OnlineRow.ARG_API, Screen.OnlineRow.ARG_TITLE, Screen.OnlineRow.ARG_NAME, Screen.OnlineRow.ARG_DATA)
                            .map { a -> navArgument(a) { type = NavType.StringType; defaultValue = "" } },
                    ) { entry ->
                        OpaquePage {
                        com.shintopc.cinova.ui.screens.online.OnlineRowScreen(
                            api = entry.arguments?.getString(Screen.OnlineRow.ARG_API).orEmpty(),
                            title = entry.arguments?.getString(Screen.OnlineRow.ARG_TITLE).orEmpty(),
                            pageName = entry.arguments?.getString(Screen.OnlineRow.ARG_NAME).orEmpty(),
                            pageData = entry.arguments?.getString(Screen.OnlineRow.ARG_DATA).orEmpty(),
                            onBack = popSub,
                            onOpenTitle = openOnline,
                            onOpenExtensions = { navigateSub(Screen.Extensions.route) },
                        )
                        }
                    }
                    page(subPad, Screen.Stats.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.stats.StatsScreen(onBack = popSub) }
                    }
                    page(subPad, Screen.OnlineUpcoming.route) {
                        OpaquePage {
                        com.shintopc.cinova.ui.screens.online.UpcomingScreen(onBack = popSub, onSearch = { q ->
                            com.shintopc.cinova.ui.screens.online.OnlineSearchPending.query = q
                            navigateSub(Screen.OnlineSearch.route)
                        })
                        }
                    }
                    page(subPad, Screen.OnlineHistory.route) {
                        OpaquePage {
                        com.shintopc.cinova.ui.screens.online.OnlineHistoryScreen(onBack = popSub, onOpenTitle = openOnline)
                        }
                    }
                    page(subPad, Screen.Extensions.route) {
                        OpaquePage {
                        ExtensionsScreen(onBack = popSub, onOpenMarket = { navigateSub(Screen.ExtensionMarket.route) }, onOpenSources = { navigateSub(Screen.SourcesHub.route()) }, onOpenScriptRepos = { navigateSub(Screen.SourcesHub.route(5)) })
                        }
                    }
                    page(subPad, Screen.ExtensionMarket.route) {
                        OpaquePage {
                        ExtensionMarketScreen(onBack = popSub, onOpenExtensions = { navigateSub(Screen.Extensions.route) })
                        }
                    }

                    page(subPad, Screen.SourcesHub.route, arguments = listOf(navArgument(Screen.SourcesHub.ARG) { type = NavType.IntType; defaultValue = 0 })) { entry ->
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.sources.SourcesHubScreen(
                                onBack = popSub,
                                initialTab = entry.arguments?.getInt(Screen.SourcesHub.ARG) ?: 0,
                                onOpenExtensions = { navigateSub(Screen.Extensions.route) },
                                onOpenAddSource = { navigateSub(Screen.AddSource.route) },
                                onOpenSourceHealth = { navigateSub(Screen.SourceHealth.route) },
                            )
                        }
                    }
                    page(subPad, Screen.SourceHealth.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.sources.SourceHealthScreen(onBack = popSub) }
                    }
                    page(subPad, Screen.TorrentHub.route) {
                        OpaquePage {
                            val torrentRoute = com.shintopc.cinova.ui.navigation.NavPrefs.SHORTCUT_PREFIX + com.shintopc.cinova.ui.navigation.NavPrefs.Shortcut.TORRENT_HUB.id
                            val railPad = if (tvLayout) com.shintopc.cinova.ui.tv.TvRailWidth else 0.dp
                            Box(Modifier.fillMaxSize()) {
                                com.shintopc.cinova.torrenthub.ui.TorrentHubScreen(
                                    onBack = popSub,
                                    modifier = Modifier.padding(start = railPad, bottom = tabBottomH),
                                )
                                Box(
                                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = railPad)
                                        .onSizeChanged { with(density) { it.height.toDp() }.let { h -> if (h != tabBottomH) tabBottomH = h } },
                                ) {
                                    renderBottomBar(torrentRoute)
                                }
                                if (tvLayout) com.shintopc.cinova.ui.tv.TvNavRail(
                                    currentRoute = torrentRoute,
                                    selectedFocus = railFocus,
                                    items = barItems,
                                    onNavigate = onBarNavigate,
                                    onSettings = { navigateSub(Screen.Settings.route) },
                                    modifier = Modifier.align(Alignment.CenterStart),
                                )
                            }
                        }
                    }
                    page(subPad, Screen.AddSource.route) {
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.sources.AddSourceScreen(
                                onBack = popSub,
                                onOpenMySources = { navigateSub(Screen.MySources.route) },
                            )
                        }
                    }
                    page(subPad, Screen.MySources.route) {
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.sources.MySourcesScreen(
                                onBack = popSub,
                                onOpenAddSource = { navigateSub(Screen.AddSource.route) },
                            )
                        }
                    }
                    page(subPad, Screen.DeveloperAccess.route) {
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.developer.DeveloperAccessScreen(
                                onBack = popSub,
                                onUnlocked = {
                                    navController.navigate(Screen.DeveloperOptions.route) {
                                        popUpTo(Screen.DeveloperAccess.route) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                },
                            )
                        }
                    }
                    page(subPad, Screen.DeveloperOptions.route) {
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.developer.DeveloperOptionsScreen(
                                onBack = popSub,
                                onExitDeveloperMode = {
                                    navController.popBackStack(Screen.DeveloperOptions.route, inclusive = true)
                                },
                            )
                        }
                    }
                    page(subPad, Screen.WebSites.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.sites.WebSitesScreen(onBack = popSub, only = com.shintopc.cinova.online.web.SavedSites.Kind.WEBSITE) }
                    }
                    page(subPad, Screen.Privacy.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.settings.PrivacyScreen(onBack = popSub) }
                    }
                    page(subPad, Screen.Tracking.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.settings.TrackingScreen(onBack = popSub) }
                    }
                    page(subPad, Screen.Backup.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.settings.BackupScreen(onBack = popSub) }
                    }
                    page(subPad, Screen.WatchTogether.route) {
                        OpaquePage { com.shintopc.cinova.ui.screens.watch.WatchTogetherScreen(onBack = popSub) }
                    }

                    page(subPad, Screen.Downloads.route) {
                        OpaquePage {
                            com.shintopc.cinova.ui.screens.downloads.DownloadsScreen(
                                onBack = popSub,
                                onPlayVideo = viewModel::playVideo,
                                onBrowse = { videoSourcePicked = true; videoSource = com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE; navigateTop(Screen.Videos.route) },
                            )
                        }
                    }

                    page(subPad, Screen.OnlineLibrary.route) {
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            Column(Modifier.fillMaxSize().background(Color.Black)) {
                                com.shintopc.cinova.ui.screens.library.LibraryTopBar("My videos", onBack = popSub)
                                com.shintopc.cinova.ui.screens.library.VideoLibraryContent(
                                    deviceContinue = continueWatchingVideos,
                                    onOpenTitle = openOnline,
                                    onPlayVideo = viewModel::playVideo,
                                    onBrowseOnline = popSub,
                                    onOpenHistory = { navigateSub(Screen.OnlineHistory.route) },
                                    onOpenDownloads = { navigateSub(Screen.Downloads.route) },
                                    // The old Library "Videos" tab header (stats + History / Downloads /
                                    // Watch together / Sources) moved here with the tab.
                                    header = {
                                        val h by com.shintopc.cinova.online.OnlineHistory.entries.collectAsState()
                                        val b by com.shintopc.cinova.online.OnlineBookmarks.items.collectAsState()
                                        val d by com.shintopc.cinova.online.download.PrivateDownloads.visibleState()
                                        com.shintopc.cinova.ui.screens.library.VideoLibraryHero(
                                            historyCount = h.size, savedCount = b.count { it.listed }, downloadCount = d.size,
                                            onHistory = { navigateSub(Screen.OnlineHistory.route) },
                                            onDownloads = { navigateSub(Screen.Downloads.route) },
                                            onTogether = { navigateSub(Screen.WatchTogether.route) },
                                            onSources = { navigateSub(Screen.SourcesHub.route()) },
                                        )
                                    },
                                )
                            }
                        }
                    }

                    page(
                        subPad,
                        Screen.PlaylistDetail.route,
                        arguments = listOf(navArgument(Screen.PlaylistDetail.ARG) { type = NavType.StringType }),
                    ) { entry ->
                        OpaquePage {
                        PlaylistDetailScreen(
                            slug = entry.arguments?.getString(Screen.PlaylistDetail.ARG).orEmpty(),
                            onBack = popSub,
                            onOpenMarket = { navigateSub(Screen.Market.route) },
                        )
                        }
                    }

                    page(subPad, Screen.Market.route) {
                        OpaquePage {
                        PlaylistMarketScreen(
                            onBack = popSub,
                            onOpenPlaylist = { id -> navigateSub(Screen.PlaylistDetail.route(id)) },
                        )
                        }
                    }

                    page(subPad, Screen.Settings.route) {
                        OpaquePage {
                        SettingsScreen(
                            onBackClick = popSub,
                            onRescanClick = viewModel::scanMedia,
                            onNavigateToEqualizer = { navigateSub(Screen.Equalizer.route) },
                            onClearWatchHistory = viewModel::clearWatchHistory,
                            onClearListeningHistory = viewModel::clearListeningHistory,
                            onOpenPage = { page ->
                                navigateSub(when (page) {
                                    "add_source" -> Screen.AddSource.route
                                    "my_sources" -> Screen.MySources.route
                                    "sources" -> Screen.SourcesHub.route()
                                    "tracking" -> Screen.Tracking.route
                                    "backup" -> Screen.Backup.route
                                    "together" -> Screen.WatchTogether.route
                                    "health" -> Screen.SourceHealth.route
                                    "stats" -> Screen.Stats.route
                                    "websites" -> Screen.WebSites.route
                                    "developer_access" -> Screen.DeveloperAccess.route
                                    "developer_options" -> Screen.DeveloperOptions.route
                                    else -> Screen.Privacy.route
                                })
                            },
                        )
                        }
                    }

                    page(subPad, Screen.Equalizer.route) {
                        OpaquePage {
                        EqualizerScreen(
                            state = equalizerState,
                            onBackClick = popSub,
                            onToggleEnabled = viewModel::setEqualizerEnabled,
                            onBandLevelChange = viewModel::setEqualizerBandLevel,
                            onPresetSelect = viewModel::applyEqualizerPreset,
                            onBassBoostChange = viewModel::setBassBoostStrength,
                            onVirtualizerChange = viewModel::setVirtualizerStrength,
                            onResetToDefault = viewModel::resetEqualizerToDefault
                        )
                        }
                    }
                }
                // Source menu of Music / Videos, dropping down from the tab title (round 3).
                val menuOpen = sourceMenuFor != null && sourceMenuFor == currentRoute
                Box(Modifier.fillMaxSize().padding(tabPad.value)) {
                com.shintopc.cinova.ui.components.SourceMenu(
                    visible = menuOpen,
                    heading = "Watch from",
                    options = remember(stats.videoCount, sourceExtCount, isOnline) {
                        com.shintopc.cinova.ui.screens.online.videoSourceOptions(sourceExtCount, stats.videoCount, isOnline)
                    },
                    selectedKey = videoSource.tag,
                    onSelect = { key ->
                        com.shintopc.cinova.ui.screens.online.VideoSource.entries.firstOrNull { it.tag == key }?.let { videoSourcePicked = true; videoSource = it }
                        sourceMenuFor = null
                    },
                    onDismiss = { sourceMenuFor = null },
                    menuTag = "video_source_menu",
                )
                }
            }
        }

        // Full Now Playing Screen Overlay
        AnimatedVisibility(
            visible = isNowPlayingExpanded && playbackState.currentTrack != null,
            enter = slideInVertically(initialOffsetY = { it }, animationSpec = tween(280, easing = FastOutSlowInEasing)),
            exit = slideOutVertically(targetOffsetY = { it }, animationSpec = tween(280, easing = FastOutSlowInEasing)) // OWN-14: as long as the way in
        ) {
            NowPlayingScreen(
                playbackState = playbackState,
                positionMs = positionProvider,
                onClose = viewModel::closeNowPlaying,
                onTogglePlayPause = viewModel::togglePlayPause,
                onNext = viewModel::next,
                onPrevious = viewModel::previous,
                onSeek = viewModel::seekTo,
                onToggleShuffle = viewModel::toggleShuffle,
                onCycleRepeat = viewModel::cycleRepeatMode,
                onToggleFavorite = viewModel::onToggleFavorite,
                onPlayQueueIndex = viewModel::playQueueIndex,
                onDismissError = viewModel::clearPlaybackError,
                onOpenEqualizer = {
                    viewModel.closeNowPlaying()
                    navigateSub(Screen.Equalizer.route)
                },
                onMoreOptions = { playbackState.currentTrack?.let(viewModel::openTrackOptions) },
                sleepTimer = viewModel.sleepTimer,
            )
        }

        // Song Options Bottom Sheet
        actionTrack?.let { track ->
            SongActionBottomSheet(
                track = track,
                onDismiss = viewModel::closeTrackOptions,
                onPlayNext = { viewModel.playNext(track) },
                onAddToQueue = { viewModel.addToQueue(track) },
                onAddToPlaylist = { viewModel.openAddToPlaylist(listOf(track.id)) },
                onToggleFavorite = { viewModel.onToggleFavorite(track.id) },
                onShowDetails = { trackForDetailsDialog = track },
                onDownload = if (com.shintopc.cinova.online.download.SongDownloads.fromTrack(track) != null) ({
                    com.shintopc.cinova.online.download.SongDownloads.ask(track)
                }) else null,
            )
        }

        // Add to Playlist Dialog
        if (showAddToPlaylistDialog) {
            AddToPlaylistDialog(
                playlists = playlists,
                onSelectPlaylist = { playlistId ->
                    viewModel.addTracksToPlaylist(playlistId, pendingPlaylistTrackIds)
                },
                onCreateNewPlaylist = { name ->
                    viewModel.createPlaylist(name, pendingPlaylistTrackIds)
                    viewModel.closeAddToPlaylist()
                },
                onDismiss = viewModel::closeAddToPlaylist
            )
        }

        // Song Details Dialog
        trackForDetailsDialog?.let { track ->
            SongDetailsDialog(
                track = track,
                onDismiss = { trackForDetailsDialog = null }
            )
        }

        // Video Details Dialog
        videoForDetails?.let { video ->
            VideoDetailsDialog(
                video = video,
                onDismiss = viewModel::dismissVideoDetails,
                onPlay = { viewModel.playVideo(video) },
                onToggleFavorite = { viewModel.toggleVideoFavorite(video.id) },
                onHideFolder = { viewModel.hideVideoFolder(video.folderPath) }
            )
        }

        // Manage Hidden Folders Dialog
        if (showManageHiddenFoldersDialog) {
            ManageHiddenFoldersDialog(
                hiddenFolderPaths = hiddenVideoFolderPaths,
                folders = videoFolders,
                onDismiss = { viewModel.setShowManageHiddenFolders(false) },
                onUnhideFolder = viewModel::unhideVideoFolder,
                onUnhideAll = viewModel::unhideAllVideoFolders
            )
        }

        // Full-screen Video Player Modal
        // Media opened from the Stream tab or from other apps ("Open with" / "Share")
        val incoming by IncomingMedia.pending.collectAsStateWithLifecycle()
        LaunchedEffect(activePlayingVideo == null) {
            if (activePlayingVideo == null) {
                videoMinimized = false
                // OL-1: a website tab hidden by playing one of its videos comes back when the player closes.
                com.shintopc.cinova.ui.screens.sites.WebsiteTab.onPlayerClosed()
            }
        }
        LaunchedEffect(incoming) {
            incoming?.let { viewModel.playVideo(it); IncomingMedia.consume() }
        }

        activePlayingVideo?.let { video ->
            // R15: a new video from any source opens full screen, also out of the floating player
            // and out of system picture-in-picture. A failover / quality switch of the same title
            // (new link id, same title) keeps the window where it is.
            val shownKey = rememberSaveable { mutableStateOf<String?>(null) }
            val hostActivity = LocalContext.current.findActivityOrNull()
            LaunchedEffect(video.id) {
                if (com.shintopc.cinova.player.PlayerSurfaceRules.isNewVideo(shownKey.value, video.id)) {
                    videoMinimized = false
                    hostActivity?.let { com.shintopc.cinova.player.PlayerSurfaceRules.expandFromPip(it) }
                }
                shownKey.value = video.id
            }
            ForceDarkTheme {
                val videoQueue by viewModel.videoQueue.collectAsStateWithLifecycle()
                val nextVideo = remember(video.id, videoQueue) { viewModel.nextVideoInQueue() }
                val hasPreviousVideo = remember(video.id, videoQueue) { viewModel.previousVideoInQueue() != null }
                val onlineState by com.shintopc.cinova.online.OnlineSession.state.collectAsStateWithLifecycle()
                // Online title: episodes, sources, Sub/Dub and next episode come from the session.
                val online = onlineState?.takeIf { video.id.startsWith("online:") }
                val nextEpisode = remember(online?.index, online?.episodes) { if (online != null) com.shintopc.cinova.online.OnlineSession.nextItem() else null }
                val closePlayer: () -> Unit = { viewModel.closeVideoPlayer(); com.shintopc.cinova.online.OnlineSession.end() }
                // YouTube videos and online titles open on a watch page (player docked on top,
                // details / episodes / related below). Device videos keep the classic full player.
                val isYt = video.id.startsWith("yt:")
                // Stream tab: previous / next channel of the open playlist, like episodes.
                val isStream = video.id.startsWith("stream:")
                val streamPlaylist by com.shintopc.cinova.stream.StreamRepository.playlist.collectAsStateWithLifecycle()
                val streamQueue by com.shintopc.cinova.ui.screens.watch.StreamWatch.queue.collectAsStateWithLifecycle()
                // UP-NEXT-1: next / previous only within the list this video belongs to, never the last Live TV playlist.
                val streamChannels = remember(streamPlaylist, streamQueue, video.uri) { com.shintopc.cinova.ui.screens.watch.StreamWatch.upNext(streamPlaylist, streamQueue, video.uri) }
                val streamNext = remember(video.uri, streamChannels, isStream) { if (isStream) com.shintopc.cinova.ui.screens.watch.StreamWatch.neighbour(streamChannels, video.uri, 1) else null }
                val streamNextItem = remember(streamNext) { streamNext?.toVideoItem() }
                val streamPrev = remember(video.uri, streamChannels, isStream) { if (isStream) com.shintopc.cinova.ui.screens.watch.StreamWatch.neighbour(streamChannels, video.uri, -1) else null }
                val watchPage: (@Composable androidx.compose.foundation.layout.ColumnScope.(com.shintopc.cinova.ui.screens.video.PlayerHandle) -> Unit)? = when {
                    online != null -> { handle ->
                        com.shintopc.cinova.ui.screens.online.OnlineWatchPanel(player = handle, onOpenItem = { item -> closePlayer(); openOnline(item) })
                    }
                    // Stream tab (IPTV / links): same docked watch page with the playlist's channels.
                    isStream -> { _ ->
                        com.shintopc.cinova.ui.screens.watch.StreamWatchPanel(currentUrl = video.uri, title = video.title)
                    }
                    else -> null
                }
                VideoPlayerModal(
                    video = video,
                    onClose = if (online != null) closePlayer else viewModel::closeVideoPlayer,
                    onProgressUpdate = if (online != null) { id, pos, dur -> com.shintopc.cinova.online.OnlineSession.onProgress(context, id, pos, dur) } else viewModel::updateVideoPlaybackProgress,
                    nextVideo = when { online != null -> nextEpisode; streamNextItem != null -> streamNextItem; else -> nextVideo },
                    hasPreviousVideo = online?.hasPrevious ?: (streamPrev != null || hasPreviousVideo),
                    onNextVideo = {
                        when {
                            online != null -> com.shintopc.cinova.online.OnlineSession.next(context)
                            streamNext != null -> com.shintopc.cinova.ui.screens.watch.StreamWatch.play(context, streamNext)
                            else -> viewModel.playNextVideo()
                        }
                    },
                    onPreviousVideo = {
                        when {
                            online != null -> com.shintopc.cinova.online.OnlineSession.previous(context)
                            streamPrev != null -> com.shintopc.cinova.ui.screens.watch.StreamWatch.play(context, streamPrev)
                            else -> viewModel.playPreviousVideo()
                        }
                    },
                    // F-14: a dead link first tries the channel's other links, then Auto-zap moves to the next channel.
                    onGiveUp = if (isStream) ({
                        com.shintopc.cinova.ui.screens.watch.StreamWatch.failover(context, video.uri) ||
                            (streamNext != null && com.shintopc.cinova.ui.screens.watch.StreamWatch.autoSwitch(context, video.uri))
                    }) else null,
                    overlay = when {
                        online != null -> { visible, player -> OnlinePlayerOverlay(visible, player, closePlayer) }
                        // G8-TV7A: Download for links / website videos when no watch page is docked (TV, landscape).
                        isStream -> { visible, _ -> StreamPlayerOverlay(visible, video.uri) }
                        else -> null
                    },
                    onFatalError = if (online != null) { pos -> com.shintopc.cinova.online.OnlineSession.failover(context, pos, video.id) } else null,
                    watchPage = watchPage,
                    minimized = videoMinimized,
                    onMinimize = { videoMinimized = true },
                    onExpand = { videoMinimized = false },
                    minimizedBottomInset = when {
                        isSubpage -> 16.dp
                        playbackState.currentTrack != null -> 170.dp
                        else -> 100.dp
                    },
                )
            }
        }

        // ST-18: the loading layers below show nothing at start; they join from the second frame
        // (AfterFirstFrame) so the first Home frame doesn't load their code.
        // Online: "Opening…" / "Finding the best source…" before the player opens, or why nothing played.
        com.shintopc.cinova.ui.components.AfterFirstFrame {
        ForceDarkTheme {
        com.shintopc.cinova.ui.screens.online.OnlineResolveLayer(
            playerOpen = activePlayingVideo != null,
            onOpenTitle = { api, url -> navigateSub(Screen.OnlineTitle.route(api, url)) },
            onOpenItem = { item -> com.shintopc.cinova.online.OnlineSession.end(); openOnline(item) },
        )
        }
        }

        // One handler for in-app actions from the inbox and from tapped notifications (deep links).
        val runInboxAction: (String) -> Unit = { link ->
            when (link) {
                "update" -> com.shintopc.cinova.update.UpdateManager.get(context).showDialog()
                "extensions" -> navigateSub(Screen.Extensions.route)
                "market" -> navigateSub(Screen.ExtensionMarket.route)
                "streams" -> navigateSub(Screen.Market.route)
                "downloads" -> com.shintopc.cinova.ui.screens.downloads.DownloadsNav.open()
                "inbox" -> com.shintopc.cinova.ui.screens.extras.AppPages.open(com.shintopc.cinova.ui.screens.extras.AppPages.Page.INBOX)
                "support" -> Unit
            }
        }
        val pendingAction by com.shintopc.cinova.ui.screens.extras.AppPages.action.collectAsState()
        LaunchedEffect(pendingAction, showSplash) {
            if (pendingAction != null && !showSplash) com.shintopc.cinova.ui.screens.extras.AppPages.consumeAction()?.let(runInboxAction)
        }

        // Notification inbox / Support page, opened from the bell, a notification, a reminder or Settings.
        AnimatedVisibility(
            visible = appPage != null,
            // OWN-14: closes the way it opened (it used to rise in and then just blink out).
            enter = com.shintopc.cinova.ui.components.PageMotion.pageRiseIn(reducedMotionOn, NAV_ANIM_MS),
            exit = com.shintopc.cinova.ui.components.PageMotion.pageRiseOut(reducedMotionOn, NAV_ANIM_MS),
        ) {
            val closePage = { com.shintopc.cinova.ui.screens.extras.AppPages.close() }
            when (appPage) {
                com.shintopc.cinova.ui.screens.extras.AppPages.Page.SUPPORT -> Unit
                else -> com.shintopc.cinova.ui.screens.extras.InboxScreen(
                    onBack = closePage,
                    onAction = { link -> closePage(); runInboxAction(link) },
                )
            }
        }

        // Offline: a slim banner under the status bar; local music and videos keep working.
        // Hidden over full-screen views (Now Playing, pages) so it never covers their top buttons.
        AnimatedVisibility(
            // Tabs show "Offline" inside their header; the floating pill is only for sub-pages.
            visible = !isOnline && isSubpage && !showSplash && activePlayingVideo == null && appPage == null &&
                !(isNowPlayingExpanded && playbackState.currentTrack != null),
            enter = fadeIn(tween(200)), exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) { com.shintopc.cinova.ui.components.OfflineBanner() }

        // First-run setup guide (skippable; reopened from Home's setup card).
        val setupOpen by com.shintopc.cinova.ui.screens.extras.SetupGuide.open.collectAsState()
        LaunchedEffect(showSplash) {
            if (!showSplash && com.shintopc.cinova.ui.screens.extras.SetupGuide.shouldAutoShow(context)) com.shintopc.cinova.ui.screens.extras.SetupGuide.show()
        }
        // Popups take turns: never during splash, video, PiP, the update dialog or an open page.
        val tourStep by com.shintopc.cinova.ui.screens.extras.ExploreTour.step.collectAsState()
        // Extensions stay asleep while a first-run guide is on screen (see OnboardingGate).
        if (firstRunAtLaunch) {
            LaunchedEffect(showSplash, setupOpen, tourStep) {
                if (!com.shintopc.cinova.online.OnboardingGate.isHeld) return@LaunchedEffect
                if (com.shintopc.cinova.ui.screens.extras.OnboardingPlan.busy(showSplash, setupOpen, tourStep != null)) return@LaunchedEffect
                // Debounced: closing the welcome screen and starting the tour land in separate frames.
                // If the guide never appears (or the user left it), extensions are not blocked forever.
                kotlinx.coroutines.delay(com.shintopc.cinova.ui.screens.extras.OnboardingPlan.RELEASE_DEBOUNCE_MS)
                com.shintopc.cinova.online.OnboardingGate.release()
            }
        }
        // ADR-014: promotional windows from extensions wait while a video plays (any size, PiP too).
        val playerShowing = activePlayingVideo != null || inPip
        LaunchedEffect(playerShowing) { com.shintopc.cinova.online.ExtensionPopups.playerOnScreen = playerShowing }
        val popupBlocked = showSplash || setupOpen || tourStep != null || activePlayingVideo != null || inPip || updateDialogOpen || appPage != null ||
            (isNowPlayingExpanded && playbackState.currentTrack != null)
        // ST-18: prompt hosts that only read app-wide state join from the second frame. The extension
        // review and download prompt hosts stay in the first frame (they count as attached hosts), and
        // so do messages (no host = system toast).
        com.shintopc.cinova.ui.components.AfterFirstFrame {
            com.shintopc.cinova.ui.screens.extras.ReminderHost(blocked = popupBlocked || !startupPermissionsDone)
            com.shintopc.cinova.ui.screens.online.BrowserCheckHost()
            com.shintopc.cinova.ui.screens.sources.UniversalAddHost()
        }

        // Styled in-app messages (falls back to system toasts when no host is attached).
        com.shintopc.cinova.ui.screens.online.ExtensionReviewHost()
        com.shintopc.cinova.ui.screens.downloads.DownloadPromptHost()
        // G15-3 (TV-A11Y-1): 150 dp clears the phone's nav bar + mini player. The TV layout has neither
        // (the rail is on the left), so the pill floated at 72 % of a 540 dp screen, over the Home cards
        // (tv-api34: a quick card left 44 dp uncovered under it). TV: at the bottom, above the mini player.
        val tvMessages = com.shintopc.cinova.ui.tv.LocalTvMode.current
        val msgBottom = when {
            isSubpage -> androidx.compose.ui.unit.Dp(24f)
            tvMessages -> if (playbackState.currentTrack != null) androidx.compose.ui.unit.Dp(96f) else androidx.compose.ui.unit.Dp(24f)
            else -> androidx.compose.ui.unit.Dp(150f)
        }
        AppMessageHost(bottomPadding = msgBottom)
        PluginNotificationHost(bottomPadding = msgBottom)

        // In-app updater popup (GitHub Releases). Hidden during splash and fullscreen video.
        com.shintopc.cinova.ui.components.AfterFirstFrame { UpdateHost(enabled = !showSplash && activePlayingVideo == null) }

        AnimatedVisibility(visible = setupOpen && !showSplash, enter = fadeIn(tween(220)), exit = fadeOut(tween(200))) {
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                ) {}
            ) {
                com.shintopc.cinova.ui.screens.extras.SetupGuideOverlay(onAction = { step ->
                    when (step) {
                        com.shintopc.cinova.ui.screens.extras.SetupStep.MEDIA -> {
                            permissionAskedAt = SystemClock.elapsedRealtime()
                            permissionsLauncher.launch(com.shintopc.cinova.ui.screens.extras.PermissionCenter.mediaPermissions())
                        }
                        com.shintopc.cinova.ui.screens.extras.SetupStep.EXTENSIONS -> navigateSub(Screen.ExtensionMarket.route)
                        com.shintopc.cinova.ui.screens.extras.SetupStep.SEARCH -> navigateSub(Screen.OnlineSearch.route)
                        com.shintopc.cinova.ui.screens.extras.SetupStep.DNS -> {
                            com.shintopc.cinova.ui.screens.settings.SettingsLaunch.request(com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category.NETWORK)
                            navigateSub(Screen.Settings.route)
                        }
                        com.shintopc.cinova.ui.screens.extras.SetupStep.NOTIFICATIONS -> Unit
                        com.shintopc.cinova.ui.screens.extras.SetupStep.LIVE -> openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.LIVE)
                        com.shintopc.cinova.ui.screens.extras.SetupStep.EQUALIZER -> navigateSub(Screen.Equalizer.route)
                    }
                })
            }
        }

        // Explore tour: spotlights the real controls; taps on the highlighted one go through.
        if (!showSplash && !setupOpen && activePlayingVideo == null && !(isNowPlayingExpanded && playbackState.currentTrack != null)) {
            com.shintopc.cinova.ui.screens.extras.ExploreTourOverlay(
                currentRoute = currentRoute,
                sourceMenuOpen = sourceMenuFor != null,
                onPrepare = { place ->
                    when (place) {
                        com.shintopc.cinova.ui.screens.extras.TourPlace.HOME -> navigateTop(Screen.Home.route)
                        com.shintopc.cinova.ui.screens.extras.TourPlace.MUSIC -> navigateTop(Screen.Music.route)
                        com.shintopc.cinova.ui.screens.extras.TourPlace.VIDEOS_YUMIX -> openVideos(com.shintopc.cinova.ui.screens.online.VideoSource.ONLINE)
                        com.shintopc.cinova.ui.screens.extras.TourPlace.LIBRARY -> navigateTop(Screen.Library.route)
                    }
                },
                onOpenSetup = { com.shintopc.cinova.ui.screens.extras.SetupGuide.show(checklist = true) },
            )
        }

        // Splash overlay (fades out once, then never shown again for this task).
        AnimatedVisibility(
            visible = showSplash,
            enter = fadeIn(tween(0)),
            exit = fadeOut(tween(250))
        ) {
            SplashScreen(onSplashFinished = { showSplash = false })
        }

        // Double back press to exit. Only active on the Home root when no overlay (player,
        // sheet, dialog) is open; those register their own back handlers.
        val overlayOpen = showSplash || (activePlayingVideo != null && !videoMinimized) ||
            (isNowPlayingExpanded && playbackState.currentTrack != null) ||
            actionTrack != null || showAddToPlaylistDialog || trackForDetailsDialog != null ||
            videoForDetails != null || showManageHiddenFoldersDialog || appPage != null || setupOpen
        // R16 (G1 H6, predictive back): the first back on Home arms exit and shows a hint; for the
        // next two seconds our handler is off, so the second back goes to the system, which plays
        // its back-to-home animation and keeps the app warm in recents (no finish()).
        var exitArmed by remember { mutableStateOf(false) }
        LaunchedEffect(exitArmed) {
            if (exitArmed) { kotlinx.coroutines.delay(EXIT_WINDOW_MS); exitArmed = false }
        }
        // Back on another tab returns to Home first (like Instagram), then double back exits.
        // One handler, decided inside onBack: two handlers that flip as the page changes made the
        // system re-register callbacks mid-swipe and cancel a back pressed then (api36,
        // WindowOnBackDispatcher sendCancelIfRunning, run 43689402737). It turns off only while
        // exit is armed on Home, so the second back reaches the system.
        BackHandler(enabled = navRoute == Screen.Home.route && !overlayOpen && !(exitArmed && tabPager.currentPage == 0)) {
            if (tabPager.currentPage != 0) {
                android.util.Log.i("YuBack", "tab back: page ${tabPager.currentPage} → Home")
                tabJump.value?.cancel()
                tabJump.value = tabScope.launch {
                    // A far jump cancelled mid-fade must not leave Home invisible or shifted.
                    tabFade.snapTo(1f); tabShift.snapTo(0f)
                    tabPager.animateScrollToPage(0)
                }
            } else {
                exitArmed = true
                android.util.Log.i("YuBack", "home back: exit armed for ${EXIT_WINDOW_MS} ms")
                com.shintopc.cinova.ui.components.AppMessages.show(context, "Press back again to exit")
            }
        }
    }
    }
}

/** Current tab page for device tests (BackNavigationDeviceTest); written by the shell. */
object TabPagerProbe { @Volatile var page: Int = 0 }

private const val NAV_ANIM_MS = 340
private const val NAV_POP_MS = 280
private const val EXIT_WINDOW_MS = 2_000L

/** A sub-page destination padded by its own (frozen) insets; see the Scaffold content above. */
private fun androidx.navigation.NavGraphBuilder.page(
    pad: androidx.compose.runtime.State<PaddingValues>,
    route: String,
    arguments: List<androidx.navigation.NamedNavArgument> = emptyList(),
    content: @Composable (androidx.navigation.NavBackStackEntry) -> Unit,
) = composable(route, arguments) { entry ->
    Box(Modifier.fillMaxSize().pageBackground().padding(pad.value).consumeWindowInsets(pad.value)) { content(entry) }
}

/** Every destination draws its own opaque background so pages never show through each other. */
@Composable
private fun OpaquePage(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pageBackground()
    ) { content() }
}

private fun hasMediaPermission(context: Context): Boolean {
    val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    return perms.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Every page that is not one of the bottom-bar tabs is a sub-page: it brings its own header (back,
 * kanji overline, title), so the tab top bar and dock must not stack on top of it. Listing the
 * tabs (not the sub-pages) means a new page can never get two headers again.
 */
private fun isSubRoute(route: String?): Boolean =
    route != null && route !in TabRoutes

private val TabRoutes = setOf(Screen.Home.route, Screen.Videos.route, Screen.Stream.route, Screen.Library.route)


/** The activity behind a Compose context (contexts can be wrapped). */
private fun android.content.Context.findActivityOrNull(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    return null
}

/** The tab pager takes no nested scroll from its pages (see the HorizontalPager in [MTPlayerApp]). */
private val TabPagerNoNestedScroll = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {}
