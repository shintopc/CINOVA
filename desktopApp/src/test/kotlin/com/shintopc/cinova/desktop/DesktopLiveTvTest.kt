package com.shintopc.cinova.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.LiveTvController
import com.shintopc.cinova.desktop.storage.WindowsKeyValueStoreProvider
import com.shintopc.cinova.desktop.theme.CinovaDesktopTheme
import com.shintopc.cinova.desktop.ui.DesktopLiveTvScreen
import com.shintopc.cinova.network.NetworkConfiguration
import com.shintopc.cinova.network.OkHttpClientProvider
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.stream.IptvPlaylistLoader
import com.shintopc.cinova.stream.IptvPlaylistStore
import com.shintopc.cinova.stream.PlaylistLoadResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalTestApi::class)
class DesktopLiveTvTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var store: IptvPlaylistStore

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val dataDir = File(tempFolder.root, "data")
        val paths = AppPaths(dataDir, File(dataDir, "cache")).ensureDirectories()
        val prefs = WindowsKeyValueStoreProvider(paths)
        val client = OkHttpClientProvider(NetworkConfiguration())
        val loader = IptvPlaylistLoader(client)
        store = IptvPlaylistStore(paths, prefs, loader)
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun controllerLoadsFiltersSearchesAndFavouritesRealPlaylist() = runBlocking {
        val m3u = """
            #EXTM3U x-playlist-name="India TV"
            #EXTINF:-1 group-title="News" tvg-language="Malayalam",Asianet News
            https://stream.example.com/asianet.m3u8
            #EXTINF:-1 group-title="Sports" tvg-language="English",CineSports HD
            https://stream.example.com/sports.m3u8
        """.trimIndent()
        server.enqueue(MockResponse.Builder().body(m3u).build())

        val controller = LiveTvController(storeProvider = { store }, dispatcher = Dispatchers.Unconfined)
        controller.loadInitial()
        assertTrue(controller.playlists.isEmpty())

        val res = controller.addRemotePlaylist(server.url("/india.m3u").toString())
        assertTrue(res is PlaylistLoadResult.Success)
        assertEquals(1, controller.playlists.size)
        assertEquals(2, controller.filteredChannels.size)
        val firstChannel = controller.filteredChannels.first()
        val nextChannel = controller.filteredChannels.last()
        controller.selectChannel(firstChannel)
        assertEquals(firstChannel.id, controller.selectedChannel?.id)
        controller.selectChannel(nextChannel)
        assertEquals(nextChannel.id, controller.selectedChannel?.id)
        controller.selectChannel(null)
        assertNull(controller.selectedChannel)
        assertEquals(listOf("News", "Sports"), controller.availableGroups.map { it.name })
        assertEquals(listOf("Malayalam" to 1, "English" to 1), controller.availableLanguages)

        // Filter by group
        controller.selectGroup("News")
        assertEquals(1, controller.filteredChannels.size)
        assertEquals("Asianet News", controller.filteredChannels[0].name)
        controller.selectGroup(null)

        // Filter by language
        controller.selectLanguage("English")
        assertEquals(1, controller.filteredChannels.size)
        assertEquals("CineSports HD", controller.filteredChannels[0].name)
        controller.selectLanguage(null)

        // Search
        controller.updateSearch("asianet")
        assertEquals(1, controller.filteredChannels.size)
        assertEquals("Asianet News", controller.filteredChannels[0].name)
        controller.updateSearch("")

        // Favourites
        val ch = controller.filteredChannels[0]
        controller.toggleFavourite(ch)
        controller.toggleFavouritesOnly()
        assertEquals(1, controller.filteredChannels.size)
        assertEquals(ch.id, controller.filteredChannels[0].id)

        // Error state on invalid URL
        val bad = controller.addRemotePlaylist("invalid-url")
        assertTrue(bad is PlaylistLoadResult.Failure)
        assertNotNull(controller.errorMessage)
        controller.dismissError()
        assertNull(controller.errorMessage)
    }

    @Test
    fun liveTvScreenRendersRealLoadedPlaylistAndFilters() = runComposeUiTest {
        val m3u = """
            #EXTM3U x-playlist-name="Test Live"
            #EXTINF:-1 group-title="News" tvg-language="English",Global News 24
            https://stream.example.com/global.m3u8
            #EXTINF:-1 group-title="Music" tvg-language="Malayalam",Kerala Beats
            https://stream.example.com/beats.m3u8
        """.trimIndent()
        server.enqueue(MockResponse.Builder().body(m3u).build())
        runBlocking {
            store.addRemotePlaylist(server.url("/test.m3u").toString())
        }

        val appState = DesktopAppState(playlistStoreProvider = { store })
        setContent {
            CinovaDesktopTheme {
                DesktopLiveTvScreen(appState)
            }
        }

        waitForIdle()
        onNodeWithText("Test Live (2)").assertIsDisplayed()
        onNodeWithText("Global News 24").assertIsDisplayed()
        onNodeWithText("Kerala Beats").assertIsDisplayed()

        onNodeWithText("News (1)").performClick()
        onNodeWithText("Global News 24").assertIsDisplayed()
    }
}
