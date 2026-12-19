package com.shintopc.cinova.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.navigation.DesktopSidebar
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.desktop.theme.CinovaDesktopTheme
import com.shintopc.cinova.desktop.ui.DesktopContentHost
import java.awt.Dimension

fun main() = application {
    DesktopStorage.init()
    DesktopNetwork.init()
    val windowState = rememberWindowState(width = 1280.dp, height = 800.dp)
    val appState = remember {
        DesktopAppState().apply {
            uiPrefs.load()
            shortcuts.load()
            ecosystemAccess.load()
            ecosystemAccess.applyAllToOrchestrator(orchestrator)
            profiles.refresh()
            library.refresh()
            if (uiPrefs.defaultRoute != DesktopRoute.HOME) navigate(uiPrefs.defaultRoute)
        }
    }
    var restorePlacement by remember { mutableStateOf(WindowPlacement.Floating) }

    Window(
        onCloseRequest = {
            appState.shutdown()
            exitApplication()
        },
        title = "CINOVA",
        state = windowState,
        resizable = true,
        onKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown) {
                when {
                    event.key == Key.Escape && appState.playback.isFullscreen -> { appState.playback.requestFullscreen(false); true }
                    event.key == Key.Escape && appState.selectedItem != null -> {
                        appState.selectItem(null)
                        true
                    }
                    event.isCtrlPressed && event.key == Key.One -> { appState.navigate(DesktopRoute.HOME); true }
                    event.isCtrlPressed && event.key == Key.Two -> { appState.navigate(DesktopRoute.LIVE_TV); true }
                    event.isCtrlPressed && event.key == Key.Three -> { appState.navigate(DesktopRoute.MOVIES); true }
                    event.isCtrlPressed && event.key == Key.Four -> { appState.navigate(DesktopRoute.SERIES); true }
                    event.isCtrlPressed && event.key == Key.Five -> { appState.navigate(DesktopRoute.SEARCH); true }
                    event.isCtrlPressed && event.key == Key.Six -> { appState.navigate(DesktopRoute.SETTINGS); true }
                    event.isCtrlPressed && event.key == Key.Seven -> { appState.navigate(DesktopRoute.PLAYER); true }
                    event.isCtrlPressed && event.key == Key.Eight -> { appState.navigate(DesktopRoute.PROFILES); true }
                    event.isCtrlPressed && event.key == Key.Nine -> { appState.navigate(DesktopRoute.ADDONS); true }
                    event.isCtrlPressed && event.key == Key.Zero -> { appState.navigate(DesktopRoute.SMB); true }
                    event.isCtrlPressed && event.key == Key.T -> { appState.navigate(DesktopRoute.TORRENTS); true }
                    event.isCtrlPressed && event.key == Key.W -> { appState.navigate(DesktopRoute.WATCHLIST); true }
                    event.isCtrlPressed && event.key == Key.D -> { appState.navigate(DesktopRoute.DOWNLOADS); true }
                    appState.playback.isAttached && event.key == Key.Escape -> { appState.playback.requestFullscreen(false); true }
                    appState.playback.isAttached && event.key == Key.F && !event.isCtrlPressed -> { appState.playback.toggleFullscreen(); true }
                    appState.playback.isAttached && event.key == Key.M && !event.isCtrlPressed -> { appState.playback.setMuted(!appState.playback.snapshot.muted); true }
                    appState.playback.isAttached && event.key == Key.Spacebar -> { appState.playback.playPause(); true }
                    appState.playback.isAttached && event.key == Key.DirectionLeft && appState.playback.metadata?.isLive == false -> {
                        appState.playback.skipBy(if (event.isShiftPressed) -30_000 else -10_000); true
                    }
                    appState.playback.isAttached && event.key == Key.DirectionRight && appState.playback.metadata?.isLive == false -> {
                        appState.playback.skipBy(if (event.isShiftPressed) 30_000 else 10_000); true
                    }
                    appState.playback.isAttached && event.key == Key.DirectionUp -> { appState.playback.setVolume(appState.playback.snapshot.volume + 5); true }
                    appState.playback.isAttached && event.key == Key.DirectionDown -> { appState.playback.setVolume(appState.playback.snapshot.volume - 5); true }
                    appState.playback.isAttached && event.key == Key.S && !event.isCtrlPressed -> { appState.playback.toggleSubtitles(); true }
                    appState.playback.isAttached && event.key == Key.A && !event.isCtrlPressed -> { appState.playback.cycleAudioTrack(); true }
                    appState.playback.isAttached && event.key == Key.J && !event.isCtrlPressed -> { appState.playback.adjustSubtitleDelay(-250); true }
                    appState.playback.isAttached && event.key == Key.K && !event.isCtrlPressed -> { appState.playback.adjustSubtitleDelay(250); true }
                    appState.playback.isAttached && event.key == Key.LeftBracket && !event.isCtrlPressed -> { appState.playback.adjustPlaybackSpeed(-0.25); true }
                    appState.playback.isAttached && event.key == Key.RightBracket && !event.isCtrlPressed -> { appState.playback.adjustPlaybackSpeed(0.25); true }
                    appState.playback.isAttached && event.key == Key.Zero && !event.isCtrlPressed -> { appState.playback.resetPlaybackSpeed(); true }
                    else -> false
                }
            } else {
                false
            }
        },
    ) {
        LaunchedEffect(appState.playback.isFullscreen) {
            if (appState.playback.isFullscreen) {
                restorePlacement = windowState.placement
                windowState.placement = WindowPlacement.Fullscreen
            } else if (windowState.placement == WindowPlacement.Fullscreen) {
                windowState.placement = restorePlacement
            }
        }
        LaunchedEffect(window) {
            window.minimumSize = Dimension(1100, 700)
        }
        CinovaDesktopTheme {
            Row(Modifier.fillMaxSize()) {
                if (!appState.playback.isFullscreen) DesktopSidebar(
                    currentRoute = appState.currentRoute,
                    onSelect = appState::navigate,
                    collapsed = appState.uiPrefs.sidebarCollapsed,
                    onToggleCollapsed = appState.uiPrefs::toggleSidebar,
                    animationsEnabled = appState.uiPrefs.animationsEnabled,
                    activeProfileName = appState.profiles.activeProfile?.name ?: "Me",
                )
                DesktopContentHost(
                    state = appState,
                    modifier = Modifier.weight(1f),
                    fullscreen = appState.playback.isFullscreen,
                )
            }
        }
    }
}
