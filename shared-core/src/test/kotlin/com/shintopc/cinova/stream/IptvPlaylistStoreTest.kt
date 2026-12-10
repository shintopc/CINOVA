package com.shintopc.cinova.stream

import com.shintopc.cinova.network.NetworkConfiguration
import com.shintopc.cinova.network.OkHttpClientProvider
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.FileKeyValueStore
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IptvPlaylistStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var paths: AppPaths
    private lateinit var prefsProvider: KeyValueStoreProvider
    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val dataDir = File(tempFolder.root, "data")
        val cacheDir = File(dataDir, "cache")
        paths = AppPaths(dataDir, cacheDir).ensureDirectories()
        prefsProvider = object : KeyValueStoreProvider {
            override fun store(name: String): KeyValueStore =
                FileKeyValueStore(paths.dataFile("prefs/$name.json"))
        }
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun newStore(): IptvPlaylistStore {
        val client = OkHttpClientProvider(NetworkConfiguration())
        val loader = IptvPlaylistLoader(client, clock = { now })
        return IptvPlaylistStore(paths, prefsProvider, loader)
    }

    @Test
    fun persistsReloadsRefreshesAndPreservesFavouritesAndSettings() = runTest {
        val v1 = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" group-title="News",Channel One
            https://stream.example.com/1.m3u8
            #EXTINF:-1 tvg-id="ch2" group-title="Sports",Channel Two
            https://stream.example.com/2.m3u8
        """.trimIndent()
        server.enqueue(MockResponse.Builder().body(v1).build())

        val store = newStore()
        val addRes = store.addRemotePlaylist(server.url("/tv.m3u").toString(), "My IPTV") as PlaylistLoadResult.Success
        val playlistId = addRes.playlist.id
        assertEquals(2, addRes.playlist.channelCount)
        assertEquals(1_700_000_000_000L, addRes.playlist.lastUpdatedMillis)

        // Toggle favourite & select playlist
        val favChannelId = addRes.playlist.channels[0].id
        store.toggleFavourite(favChannelId)
        store.setSelectedPlaylistId(playlistId)
        store.renamePlaylist(playlistId, "Custom Name")

        // Reload from disk in a fresh store instance
        val reloadedStore = newStore()
        val loaded = reloadedStore.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("Custom Name", loaded[0].name)
        assertEquals(2, loaded[0].channels.size)
        assertEquals(setOf(favChannelId), reloadedStore.getFavouriteChannelIds())
        assertEquals(playlistId, reloadedStore.getSelectedPlaylistId())

        // Refresh with updated remote playlist: favourites & custom name stay intact
        now = 1_700_000_060_000L
        val v2 = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" group-title="News",Channel One HD
            https://stream.example.com/1.m3u8
            #EXTINF:-1 tvg-id="ch3" group-title="Movies",Channel Three
            https://stream.example.com/3.m3u8
        """.trimIndent()
        server.enqueue(MockResponse.Builder().body(v2).build())

        val refreshRes = reloadedStore.refreshPlaylist(playlistId) as PlaylistLoadResult.Success
        assertEquals("Custom Name", refreshRes.playlist.name)
        assertEquals(1_700_000_060_000L, refreshRes.playlist.lastUpdatedMillis)
        assertEquals(setOf(favChannelId), reloadedStore.getFavouriteChannelIds())
        assertTrue(refreshRes.playlist.channels.any { it.id == favChannelId && it.name == "Channel One HD" })

        // Failed refresh keeps last successful channels and records lastError
        server.enqueue(MockResponse.Builder().code(503).build())
        val failedRefresh = reloadedStore.refreshPlaylist(playlistId)
        assertTrue(failedRefresh is PlaylistLoadResult.Failure)
        val afterFail = reloadedStore.getPlaylists().first()
        assertEquals(2, afterFail.channels.size)
        assertEquals(1_700_000_060_000L, afterFail.lastUpdatedMillis)
        assertNotNull(afterFail.lastError)

        // Remove playlist clears index, cache, and selected playlist ID
        assertTrue(reloadedStore.removePlaylist(playlistId))
        assertTrue(reloadedStore.getPlaylists().isEmpty())
        assertNull(reloadedStore.getSelectedPlaylistId())
        assertFalse(paths.dataFile("${IptvPlaylistStore.CACHE_DIR}/$playlistId.json").exists())
    }
}
