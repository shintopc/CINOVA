package com.shintopc.cinova.sources.discovery

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.model.CinovaMediaType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbDesktopClientTest {

    @Test
    fun `rejects blank key and parses trending movies via MockWebServer`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        {"results":[
                          {"id":101,"media_type":"movie","title":"Sample Film","release_date":"2026-05-01","vote_average":8.4,"poster_path":"/p.jpg","backdrop_path":"/b.jpg","overview":"Plot"},
                          {"id":202,"media_type":"tv","name":"Sample Show","first_air_date":"2025-10-12","vote_average":7.9}
                        ]}
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.start()
            val client = TmdbDesktopClient(http, baseUrl = server.url("/3").toString())

            assertTrue(client.trending("").isFailure)

            val items = client.trending("test-key").getOrThrow()
            assertEquals(2, items.size)
            assertEquals("Sample Film", items[0].metadata.title)
            assertEquals(CinovaMediaType.MOVIE, items[0].type)
            assertEquals(2026, items[0].metadata.year)
            assertEquals("8.4", items[0].metadata.rating)
            assertTrue(items[0].metadata.posterUrl!!.endsWith("/p.jpg"))
            assertEquals(CinovaMediaType.SERIES, items[1].type)
        }
    }
}
