package com.shintopc.cinova.sources.extractor

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JvmExtractorEngineTest {

    @Test
    fun `extracts hls dash html subtitles packed js and detects drm`() = runTest {
        val engine = JvmExtractorEngine(
            httpClient = JvmExtractorEngine.defaultHttpClient(enforcePublicOnly = false),
            enforcePublicOnly = false,
        )
        MockWebServer().use { server ->
            server.start()

            // Direct HLS
            server.enqueue(MockResponse(body = "#EXTM3U\n#EXTINF:6,\na.ts", headers = headersOf("Content-Type", "application/vnd.apple.mpegurl")))
            val hls = engine.extract(server.url("/clear.m3u8").toString())
            assertTrue(hls is ExtractorResult.Success && hls.streams.first().format == "HLS")

            // HLS DRM
            server.enqueue(MockResponse(body = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://x\"", headers = headersOf("Content-Type", "application/vnd.apple.mpegurl")))
            val hlsDrm = engine.extract(server.url("/drm.m3u8").toString())
            assertTrue(hlsDrm is ExtractorResult.Unsupported && hlsDrm.drmDetected)

            // DASH DRM
            server.enqueue(MockResponse(body = "<MPD><ContentProtection/></MPD>", headers = headersOf("Content-Type", "application/dash+xml")))
            val dashDrm = engine.extract(server.url("/drm.mpd").toString())
            assertTrue(dashDrm is ExtractorResult.Unsupported && dashDrm.drmDetected)

            // Embedded HTML + subtitles
            val streamUrl = server.url("/v.m3u8").toString()
            val subUrl = server.url("/en.vtt").toString()
            server.enqueue(
                MockResponse(
                    body = """<html><body><video><source src="$streamUrl" data-quality="1080p"/><track kind="subtitles" srclang="en" label="English" src="$subUrl"/></video></body></html>""",
                    headers = headersOf("Content-Type", "text/html"),
                ),
            )
            val embed = engine.extract(server.url("/embed").toString(), referer = "https://ref.example/")
            assertTrue(embed is ExtractorResult.Success)
            val s = (embed as ExtractorResult.Success).streams.first()
            assertEquals("1080p", s.quality)
            assertEquals(1, s.subtitles.size)
            assertEquals("https://ref.example/", s.headers["Referer"])

            // Packed JS
            server.enqueue(
                MockResponse(
                    body = """<script>eval(function(p,a,c,k,e,d){return p}('0="1://2/3.4"',10,5,'file|https|cdn.example|v|m3u8'.split('|'),0,{}))</script>""",
                    headers = headersOf("Content-Type", "text/html"),
                ),
            )
            val packed = engine.extract(server.url("/packed").toString())
            assertTrue(packed is ExtractorResult.Success && packed.streams.first().url == "https://cdn.example/v.m3u8")
        }
    }

    @Test
    fun `blocks ssrf loopback when enforcePublicOnly is true`() = runTest {
        val engine = JvmExtractorEngine(enforcePublicOnly = true)
        val res = engine.extract("http://127.0.0.1:8080/secret.m3u8")
        assertTrue(res is ExtractorResult.Failure)
    }
}
