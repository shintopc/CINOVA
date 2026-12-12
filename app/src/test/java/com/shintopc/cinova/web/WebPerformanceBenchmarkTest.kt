/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.shintopc.cinova.online.LinkEvent
import com.shintopc.cinova.online.OnlineLink
import com.shintopc.cinova.online.OnlinePlayback
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.stream.Resolution
import com.shintopc.cinova.stream.StreamResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Repeatable performance benchmark measuring Home loading, Link extraction,
 * StreamResolver fast vs thorough, and WebMediaProxy HLS/MP4 latency.
 */
class WebPerformanceBenchmarkTest {
    private lateinit var mockServer: MockWebServer

    @Before
    fun setUp() {
        mockServer = MockWebServer()
        mockServer.start()
    }

    @After
    fun tearDown() {
        runCatching { mockServer.close() }
    }

    @Test
    fun benchmarkHlsRewriteAndM3u8Processing() {
        val lines = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXT-X-VERSION:3")
            appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"enc.key\"")
            for (i in 1..200) {
                appendLine("#EXTINF:6.0,")
                appendLine("segment_$i.ts")
            }
        }
        val t0 = System.nanoTime()
        val rewritten = WebMediaProxy.rewriteHlsPlaylist(
            playlist = lines,
            baseUrl = "https://cdn.example.com/live/master.m3u8",
            token = "bench_tok",
            sessionToken = "bench_sess",
        )
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        println("BENCHMARK HLS_REWRITE_200_SEGMENTS=${"%.2f".format(ms)}ms")
        assertTrue(rewritten.contains("segment_200.ts"))
    }

    @Test
    fun benchmarkProgressiveHomeVsBlockingHome() = runBlocking {
        val fakeApi = object : MainAPI() {
            override var name = "BenchProvider"
            override var mainUrl = "https://example.invalid"
            override val hasMainPage = true
            override val mainPage = listOf(
                MainPageData("Fast Row", "fast", false),
                MainPageData("Slow Row", "slow", false),
            )

            override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
                if (request.data == "fast") {
                    delay(20)
                } else {
                    delay(600)
                }
                val item = newMovieSearchResponse("Movie ${request.data}", "https://example.invalid/${request.data}", TvType.Movie)
                return newHomePageResponse(HomePageList(request.name, listOf(item)), false)
            }
        }

        OnlineRepository.clearCaches()
        val tBlockStart = System.nanoTime()
        val full = OnlineRepository.home(fakeApi, force = true)
        val blockingMs = (System.nanoTime() - tBlockStart) / 1_000_000L

        OnlineRepository.clearCaches()
        var firstRowMs = -1L
        val tProgStart = System.nanoTime()
        OnlineRepository.home(fakeApi, force = true) { partial ->
            if (firstRowMs < 0 && partial.isNotEmpty()) {
                firstRowMs = (System.nanoTime() - tProgStart) / 1_000_000L
            }
        }
        val progFullMs = (System.nanoTime() - tProgStart) / 1_000_000L

        println("BENCHMARK HOME_BLOCKING_FULL=${blockingMs}ms HOME_PROGRESSIVE_FIRST_ROW=${firstRowMs}ms HOME_PROGRESSIVE_FULL=${progFullMs}ms")
        assertTrue(full.size == 2)
        assertTrue(firstRowMs in 0 until blockingMs)
    }

    @Test
    fun benchmarkProgressiveLinksVsFullCollection() = runBlocking {
        val fakeApi = object : MainAPI() {
            override var name = "BenchLinkProvider"
            override var mainUrl = "https://example.invalid"
            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit,
            ): Boolean {
                delay(25)
                callback(newExtractorLink("FastCDN", "Fast 1080p", "https://cdn.example.invalid/fast.m3u8", ExtractorLinkType.M3U8))
                delay(550)
                callback(newExtractorLink("SlowCDN", "Slow 720p", "https://cdn.example.invalid/slow.mp4", ExtractorLinkType.VIDEO))
                return true
            }
        }

        var firstLinkMs = -1L
        val t0 = System.nanoTime()
        OnlineRepository.links(fakeApi, "ep1").collect { ev ->
            if (ev is LinkEvent.Link && firstLinkMs < 0) {
                firstLinkMs = (System.nanoTime() - t0) / 1_000_000L
            }
        }
        val fullLinksMs = (System.nanoTime() - t0) / 1_000_000L

        println("BENCHMARK LINKS_FIRST=${firstLinkMs}ms LINKS_FULL=${fullLinksMs}ms")
        assertTrue(firstLinkMs in 0 until fullLinksMs)
    }

    @Test
    fun benchmarkStreamResolverFastVsThoroughWithSlowOrigin() = runBlocking {
        // Enqueue responses for HEAD + GET during thorough probe
        repeat(2) {
            mockServer.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                    .body("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\nseg0.ts\n")
                    .headersDelay(350, TimeUnit.MILLISECONDS)
                    .build(),
            )
        }
        val url = mockServer.url("/video/master.m3u8").toString()
        val req = com.shintopc.cinova.stream.StreamRequest(
            url = url,
            title = "Bench Title",
            format = com.shintopc.cinova.stream.StreamFormat.AUTO,
        )
        assertTrue(StreamResolver.isConfident(req))
        val client = okhttp3.OkHttpClient()
        // Warm up class initialization before timing
        StreamResolver.isConfident(req)

        val tFast = System.nanoTime()
        val fastRes = StreamResolver.resolveBlocking(
            request = req,
            userAgent = "CINOVA-Test",
            client = client,
            thorough = false,
        )
        val fastMs = (System.nanoTime() - tFast) / 1_000_000L

        val tThorough = System.nanoTime()
        val thoroughRes = StreamResolver.resolveBlocking(
            request = req,
            userAgent = "CINOVA-Test",
            client = client,
            thorough = true,
        )
        val thoroughMs = (System.nanoTime() - tThorough) / 1_000_000L

        println("BENCHMARK RESOLVER_FAST=${fastMs}ms RESOLVER_THOROUGH=${thoroughMs}ms")
        assertTrue(fastRes is Resolution.Playable)
        assertTrue(thoroughRes is Resolution.Playable)
        assertTrue(fastMs < thoroughMs)
    }
}
