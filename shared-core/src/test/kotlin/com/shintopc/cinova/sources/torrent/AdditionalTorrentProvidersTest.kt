package com.shintopc.cinova.sources.torrent

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdditionalTorrentProvidersTest {

    @Test
    fun `parses Internet Archive and Knaben JSON responses via MockWebServer`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        {"response":{"docs":[
                          {"title":"Public Domain Classic","identifier":"pd-classic","btih":"ABCDEF1234567890","item_size":1073741824}
                        ]}}
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """
                        {"hits":[
                          {"title":"Sample Release 1080p","magnetUrl":"magnet:?xt=urn:btih:123456","bytes":2147483648,"seeders":42,"peers":7,"hash":"123456"}
                        ]}
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.start()

            val ia = InternetArchiveTorrentProvider(http, baseUrl = server.url("").toString())
            val iaResults = ia.search("classic", TorrentCategory.MOVIES)
            assertEquals(1, iaResults.size)
            assertEquals("Public Domain Classic", iaResults.first().title)
            assertTrue(iaResults.first().magnetUri.startsWith("magnet:?xt=urn:btih:abcdef1234567890"))

            val knaben = KnabenTorrentProvider(http, apiUrl = server.url("/v1").toString())
            val kResults = knaben.search("sample", TorrentCategory.MOVIES)
            assertEquals(1, kResults.size)
            assertEquals(42, kResults.first().seeders)
            assertEquals(7, kResults.first().leechers)
        }
    }
}
