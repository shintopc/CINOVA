package com.shintopc.cinova.sources.stremio

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.storage.AppPaths
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StremioAddonClientTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `fetches manifest catalog and http streams via MockWebServer`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                    {
                      "id": "org.example.addon",
                      "name": "Example Addon",
                      "version": "1.0.0",
                      "description": "Test addon",
                      "types": ["movie", "series"],
                      "resources": ["catalog", {"name": "stream", "types": ["movie"], "idPrefixes": ["tt"]}],
                      "catalogs": [
                        {"type": "movie", "id": "top", "name": "Top Movies", "extra": [{"name": "search"}]}
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """
                    {
                      "metas": [
                        {"id": "tt1234567", "type": "movie", "name": "Sample Film", "releaseInfo": "2026"}
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """
                    {
                      "streams": [
                        {"name": "TorrentOnly", "infoHash": "abcdef"},
                        {
                          "name": "1080p",
                          "title": "Direct 1080p",
                          "url": "https://cdn.example.com/movie.mp4",
                          "behaviorHints": {"proxyHeaders": {"request": {"Referer": "https://cdn.example.com/"}}}
                        }
                      ]
                    }
                    """.trimIndent(),
                ),
            )
            server.start()
            val client = StremioAddonClient(createDefaultHttpClientProvider())
            val manifestUrl = server.url("/manifest.json").toString()
            val addon = client.fetchManifest(manifestUrl).getOrThrow()
            assertEquals("Example Addon", addon.name)
            assertEquals(1, addon.catalogs.size)
            assertTrue(addon.catalogs.first().searchable)

            val metas = client.fetchCatalog(addon, addon.catalogs.first(), searchQuery = "Sample").getOrThrow()
            assertEquals(1, metas.size)
            assertEquals("tt1234567", metas.first().id)

            val streams = client.fetchStreams(listOf(addon), "movie", "tt1234567")
            assertEquals(1, streams.size)
            assertEquals("https://cdn.example.com/movie.mp4", streams.first().url)
            assertEquals("https://cdn.example.com/", streams.first().headers["Referer"])
        }
    }

    @Test
    fun `persists and removes addon manifest urls in StremioAddonStore`() {
        val dataDir = File(temp.root, "CINOVA").apply { mkdirs() }
        val paths = AppPaths(dataDir = dataDir, cacheDir = File(dataDir, "cache")).ensureDirectories()
        val store = StremioAddonStore(paths)
        assertTrue(store.listUrls().isEmpty())

        store.addUrl(StremioAddonClient.CINEMETA_MANIFEST)
        store.addUrl(StremioAddonClient.CINEMETA_MANIFEST)
        assertEquals(listOf(StremioAddonClient.CINEMETA_MANIFEST), store.listUrls())

        store.removeUrl(StremioAddonClient.CINEMETA_MANIFEST)
        assertTrue(store.listUrls().isEmpty())
    }
}
