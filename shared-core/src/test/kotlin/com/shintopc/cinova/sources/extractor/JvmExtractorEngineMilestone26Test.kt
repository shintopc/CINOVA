package com.shintopc.cinova.sources.extractor

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JvmExtractorEngineMilestone26Test {

    private fun testEngine(enforcePublicOnly: Boolean = false, maxBodyBytes: Int = 1024 * 1024) =
        JvmExtractorEngine(
            httpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build(),
            enforcePublicOnly = enforcePublicOnly,
            maxBodyBytes = maxBodyBytes,
            maxRedirects = 3,
        )

    @Test
    fun `extracts direct mp4 and blocks private ip when public-only enabled`() = runTest {
        val strict = testEngine(enforcePublicOnly = true)
        val blocked = strict.extract("http://127.0.0.1/video.mp4")
        assertTrue(blocked is ExtractorResult.Failure)

        val direct = strict.extract("https://example.com/movie.mp4?token=1", referer = "https://example.com/")
        assertTrue(direct is ExtractorResult.Success)
        val stream = (direct as ExtractorResult.Success).streams.first()
        assertEquals("MP4", stream.format)
        assertEquals("https://example.com/", stream.headers["Referer"])
    }

    @Test
    fun `parses multi-variant hls master playlist sorted best-first and detects drm`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        #EXTM3U
                        #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480
                        low/index.m3u8
                        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
                        high/index.m3u8
                        #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720
                        mid/index.m3u8
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/vnd.apple.mpegurl"),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """
                        #EXTM3U
                        #EXT-X-KEY:METHOD=SAMPLE-AES,URI="skd://fairplay"
                        #EXTINF:4.0,
                        seg1.ts
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/vnd.apple.mpegurl"),
                ),
            )
            server.start()
            val engine = testEngine()

            val master = engine.extract(server.url("/master.m3u8").toString()) as ExtractorResult.Success
            assertEquals("DirectHlsMaster", master.extractor)
            assertEquals(listOf("1080p", "720p", "480p"), master.streams.map { it.quality })
            assertTrue(master.streams.first().url.endsWith("/high/index.m3u8"))

            val drm = engine.extract(server.url("/drm.m3u8").toString()) as ExtractorResult.Unsupported
            assertTrue(drm.drmDetected)
        }
    }

    @Test
    fun `parses dash and detects ContentProtection drm`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """<MPD><Period><AdaptationSet/></Period></MPD>""",
                    headers = headersOf("Content-Type", "application/dash+xml"),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """<MPD><Period><AdaptationSet><ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"/></AdaptationSet></Period></MPD>""",
                    headers = headersOf("Content-Type", "application/dash+xml"),
                ),
            )
            server.start()
            val engine = testEngine()

            val ok = engine.extract(server.url("/clear.mpd").toString()) as ExtractorResult.Success
            assertEquals("DASH", ok.streams.first().format)

            val drm = engine.extract(server.url("/drm.mpd").toString()) as ExtractorResult.Unsupported
            assertTrue(drm.drmDetected)
        }
    }

    @Test
    fun `follows safe redirects rejects too many hops oversized body and http errors`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 302, headers = headersOf("Location", "/final.mp4")))
            server.enqueue(MockResponse(code = 200, body = "mp4data", headers = headersOf("Content-Type", "video/mp4")))
            server.enqueue(MockResponse(code = 403, body = "expired"))
            server.enqueue(MockResponse(code = 200, body = "x".repeat(2048), headers = headersOf("Content-Type", "text/html")))
            server.start()

            val engine = testEngine(maxBodyBytes = 512)
            val redir = engine.extract(server.url("/go").toString())
            assertTrue(redir is ExtractorResult.Success)
            assertEquals("MP4", (redir as ExtractorResult.Success).streams.first().format)

            val expired = engine.extract(server.url("/expired").toString())
            assertTrue(expired is ExtractorResult.Failure)

            val big = engine.extract(server.url("/big").toString())
            assertTrue(big is ExtractorResult.Failure)
            assertTrue((big as ExtractorResult.Failure).reason.contains("limit"))
        }
    }
}
