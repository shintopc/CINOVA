package com.shintopc.cinova.desktop

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.shintopc.cinova.desktop.navigation.DesktopSidebar
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaDesktopTheme
import com.shintopc.cinova.desktop.ui.DesktopContentHost
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class DesktopUiTest {

    @Test
    fun sidebarNavigationSwitchesRoutesAndRendersContent() = runComposeUiTest {
        setContent {
            val state = remember { DesktopAppState() }
            CinovaDesktopTheme {
                Row(Modifier.fillMaxSize()) {
                    DesktopSidebar(currentRoute = state.currentRoute, onSelect = state::navigate)
                    DesktopContentHost(state = state, modifier = Modifier.weight(1f))
                }
            }
        }

        onNodeWithText("Welcome back to CINOVA").assertIsDisplayed()
        onNodeWithText("Source-Driven Discovery Ready").assertIsDisplayed()

        onNodeWithText("Movies").performClick()
        onNodeWithText("Enable catalog providers in Settings → Developer Options or Addons & Cast").assertIsDisplayed()

        onNodeWithText("Live TV").performClick()
        onNodeWithText("No IPTV Playlists Added").assertIsDisplayed()
        onNodeWithText("Add M3U Playlist").assertIsDisplayed()

        onNodeWithText("Settings").performClick()
        onNodeWithText("Minimum Window Size").assertIsDisplayed()
    }
}
