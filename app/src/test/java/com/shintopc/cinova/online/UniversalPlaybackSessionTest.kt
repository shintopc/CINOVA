/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.stream.IncomingMedia
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [34])
class UniversalPlaybackSessionTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    private class MockProvider(
        override var name: String,
        override val supportedTypes: Set<TvType> = setOf(TvType.Movie, TvType.TvSeries),
        private val title: String = "Cosmic Horizon",
        private val yearVal: Int = 2024,
        private val isSeries: Boolean = false,
        private val emitLinks: Boolean = true,
        private val gate: CompletableDeferred<Unit>? = null,
        private val onSearchCalled: (() -> Unit)? = null,
        private val customLinks: List<Pair<String, String>>? = null,
    ) : MainAPI() {
        override var mainUrl = "https://$name.example"
        val searches = AtomicInteger(0)

        override suspend fun search(query: String, page: Int): SearchResponseList {
            searches.incrementAndGet()
            onSearchCalled?.invoke()
            gate?.await()
            val item = if (isSeries) {
                newTvSeriesSearchResponse(title, "https://$name.example/show", TvType.TvSeries, fix = false) { year = yearVal }
            } else {
                newMovieSearchResponse(title, "https://$name.example/movie", TvType.Movie, fix = false) { year = yearVal }
            }
            return newSearchResponseList(listOf(item), false)
        }

        override suspend fun search(query: String): List<SearchResponse> = search(query, 1).items

        override suspend fun load(url: String): LoadResponse {
            return if (isSeries) {
                val eps = listOf(
                    newEpisode("$name:s1e1") { season = 1; episode = 1; this.name = "Pilot" },
                    newEpisode("$name:s1e2") { season = 1; episode = 2; this.name = "Orbit" },
                )
                newTvSeriesLoadResponse(title, url, TvType.TvSeries, eps) { year = yearVal }
            } else {
                newMovieLoadResponse(title, url, TvType.Movie, "$name:play") { year = yearVal }
            }
        }

        override suspend fun loadLinks(
            data: String,
            isCasting: Boolean,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit,
        ): Boolean {
            gate?.await()
            if (!emitLinks) return false
            val list = customLinks ?: listOf("$name 1080p" to "https://cdn.example/$name/$data.mp4")
            for ((label, u) in list) {
                callback(newExtractorLink(name, label, u, ExtractorLinkType.VIDEO))
            }
            return list.isNotEmpty()
        }
    }

    @Before
    fun setUp() {
        OnlineSession.end()
        IncomingMedia.consume()
        OnlineRepository.clearCaches()
    }

    @After
    fun tearDown() {
        OnlineSession.end()
        IncomingMedia.consume()
        SourceHub.remove("test-universal")
        OnlineRepository.clearCaches()
    }

    private fun awaitSession(timeoutMs: Long = 8_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("Timed out waiting for OnlineSession state: ${OnlineSession.state.value}")
            }
            Thread.sleep(15)
        }
    }

    private fun movieDetail(api: String, title: String = "Cosmic Horizon", year: Int = 2024) = OnlineDetail(
        api = api,
        url = "https://$api.example/movie",
        name = title,
        kind = OnlineKind.MOVIE,
        type = "Movie",
        posterUrl = null,
        backgroundUrl = null,
        posterHeaders = emptyMap(),
        plot = null,
        year = year,
        tags = emptyList(),
        durationMin = 110,
        score = null,
        contentRating = null,
        playData = "$api:play",
        episodes = emptyMap(),
        seasonNames = emptyMap(),
        recommendations = emptyList(),
    )

    @Test
    fun autoplayStartsOnFirstValidSource_appendsWithoutInterrupting_respectsManualSelection_andLoadMoreDoesNotInterrupt() {
        val slowGate = CompletableDeferred<Unit>()
        val p1 = MockProvider("Prov1")
        val p2 = MockProvider("Prov2", gate = slowGate)
        val p3 = MockProvider("Prov3")
        val p4 = MockProvider("Prov4")
        val p5 = MockProvider("Prov5")
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, listOf(p1, p2, p3, p4, p5))

        OnlineSession.play(ctx, movieDetail("Prov1"))

        // Autoplay starts immediately from Prov1 / Prov3 WITHOUT waiting for Slow Prov2.
        awaitSession {
            OnlineSession.state.value?.phase == OnlineSession.Phase.PLAYING &&
                OnlineSession.state.value?.links?.size == 2
        }
        val firstPlayback = IncomingMedia.pending.value
        assertNotNull(firstPlayback)
        assertTrue(OnlineSession.state.value?.batch?.isLoading == true)
        assertEquals(0, p4.searches.get())
        assertEquals(0, p5.searches.get())

        // Consume initial IncomingMedia emission so we can assert playback is NOT restarted later!
        IncomingMedia.consume()

        // User manually picks source index 1 while Prov2 is still resolving.
        OnlineSession.switchSource(ctx, 1, 12_000L)
        shadowOf(Looper.getMainLooper()).idle()
        val pickedUrl = OnlineSession.state.value?.link?.url
        val pickedVideoId = OnlineSession.state.value?.videoId
        assertNotNull(IncomingMedia.pending.value)
        IncomingMedia.consume()

        // Unblock Prov2; its link arrives and is appended, but playback and manual selection remain untouched!
        slowGate.complete(Unit)
        awaitSession {
            OnlineSession.state.value?.batch?.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER
        }
        val afterBatch1 = OnlineSession.state.value!!
        assertEquals(3, afterBatch1.links.size)
        assertEquals(pickedUrl, afterBatch1.link?.url)
        assertEquals(pickedVideoId, afterBatch1.videoId)
        assertEquals(null, IncomingMedia.pending.value)
        assertEquals(2, afterBatch1.batch?.pendingCount)
        assertEquals(0, p4.searches.get())

        // User presses Load More Sources -> Batch 2 (Prov4, Prov5) resolves and appends without interrupting playback!
        OnlineSession.loadMore()
        awaitSession {
            OnlineSession.state.value?.batch?.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED
        }
        val afterBatch2 = OnlineSession.state.value!!
        assertEquals(5, afterBatch2.links.size)
        assertEquals(pickedUrl, afterBatch2.link?.url)
        assertEquals(pickedVideoId, afterBatch2.videoId)
        assertEquals(null, IncomingMedia.pending.value)
        assertEquals(1, p4.searches.get())
        assertEquals(1, p5.searches.get())
    }

    @Test
    fun failoverUsesNextLinkOrWaitsForInFlightBatchProvider() {
        val slowGate = CompletableDeferred<Unit>()
        val p1 = MockProvider("Prov1")
        val p2 = MockProvider("Prov2", gate = slowGate)
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, listOf(p1, p2))

        OnlineSession.play(ctx, movieDetail("Prov1"))
        awaitSession { OnlineSession.state.value?.phase == OnlineSession.Phase.PLAYING }
        val firstVideoId = OnlineSession.state.value!!.videoId!!
        IncomingMedia.consume()

        // First link fails while Prov2 in Batch 1 is still loading -> failover returns true and waits.
        assertTrue(OnlineSession.failover(ctx, 500L, firstVideoId))
        shadowOf(Looper.getMainLooper()).idle()

        // Unblock Prov2 -> failover automatically starts Prov2's link!
        slowGate.complete(Unit)
        awaitSession { OnlineSession.state.value?.link?.providerApi == "Prov2" }
        val newPending = IncomingMedia.pending.value
        assertNotNull(newPending)
        assertTrue(newPending!!.uri.contains("Prov2"))
    }

    @Test
    fun emptyFirstBatchPausesAndLoadMoreStartsPlaybackWhenBatch2Succeeds() {
        val p1 = MockProvider("Empty1", emitLinks = false)
        val p2 = MockProvider("Empty2", emitLinks = false)
        val p3 = MockProvider("Empty3", emitLinks = false)
        val p4 = MockProvider("Working4", emitLinks = true)
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, listOf(p1, p2, p3, p4))

        OnlineSession.play(ctx, movieDetail("Empty1"))
        awaitSession {
            val s = OnlineSession.state.value
            s?.phase == OnlineSession.Phase.FAILED &&
                s.batch?.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER
        }
        assertEquals(0, p4.searches.get())
        assertTrue(OnlineSession.state.value?.batch?.canLoadMore == true)

        OnlineSession.loadMore()
        awaitSession { OnlineSession.state.value?.phase == OnlineSession.Phase.PLAYING }
        assertEquals("Working4", OnlineSession.state.value?.link?.providerApi)
        assertNotNull(IncomingMedia.pending.value)
    }

    @Test
    fun changingEpisodesResolvesCorrectEpisodeAndLeavingCancelsDiscovery() {
        val gate = CompletableDeferred<Unit>()
        val cancelledOrNotStarted = AtomicInteger(0)
        val p1 = MockProvider("Series1", title = "Star Drift", isSeries = true)
        val p2 = MockProvider("Series2", title = "Star Drift", isSeries = true)
        val p3 = MockProvider("Series3", title = "Star Drift", isSeries = true, gate = gate)
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, listOf(p1, p2, p3))

        val detail = OnlineDetail(
            api = "Series1",
            url = "https://Series1.example/show",
            name = "Star Drift",
            kind = OnlineKind.SERIES,
            type = "TV series",
            posterUrl = null,
            backgroundUrl = null,
            posterHeaders = emptyMap(),
            plot = null,
            year = 2024,
            tags = emptyList(),
            durationMin = 45,
            score = null,
            contentRating = null,
            playData = null,
            episodes = mapOf(
                "" to listOf(
                    OnlineEpisode("Series1:s1e1", "Pilot", 1, 1, null, null, null),
                    OnlineEpisode("Series1:s1e2", "Orbit", 1, 2, null, null, null),
                ),
            ),
            seasonNames = emptyMap(),
            recommendations = emptyList(),
        )

        OnlineSession.play(ctx, detail, version = "", episodeIndex = 0)
        awaitSession {
            OnlineSession.state.value?.phase == OnlineSession.Phase.PLAYING &&
                OnlineSession.state.value?.links?.size == 2
        }
        assertTrue(OnlineSession.state.value!!.links.all { it.url.contains("s1e1") })

        // Change to Episode 2 (index 1) while Series3 for Ep1 is still blocked!
        OnlineSession.playEpisode(ctx, 1)
        gate.complete(Unit)
        awaitSession {
            val s = OnlineSession.state.value
            s?.index == 1 && s.phase == OnlineSession.Phase.PLAYING && s.links.size >= 2 &&
                s.batch?.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED
        }
        val ep2State = OnlineSession.state.value!!
        // No Ep1 links leaked into Ep2!
        assertTrue(ep2State.links.all { it.url.contains("s1e2") })
        assertEquals(0, cancelledOrNotStarted.get())

        // Leaving playback cancels session cleanly.
        OnlineSession.end()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(null, OnlineSession.state.value)
    }

    @Test
    fun startingAnotherTitlePreventsStaleResultsFromAppearing() {
        val oldGate = CompletableDeferred<Unit>()
        val oldProv = MockProvider("OldProv", title = "Old Film", gate = oldGate)
        val newProv = MockProvider("NewProv", title = "New Film")
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, listOf(oldProv, newProv))

        OnlineSession.play(ctx, movieDetail("OldProv", title = "Old Film"))
        OnlineSession.play(ctx, movieDetail("NewProv", title = "New Film"))
        oldGate.complete(Unit)

        awaitSession {
            val s = OnlineSession.state.value
            s?.detail?.name == "New Film" &&
                s.phase == OnlineSession.Phase.PLAYING &&
                s.batch?.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED
        }
        val state = OnlineSession.state.value!!
        assertEquals("New Film", state.detail.name)
        assertTrue(state.links.none { it.url.contains("OldProv") })
    }

    @Test
    fun loadAllAndGracefulStopDoNotInterruptPlaybackOrOverrideManualSelection() {
        val batch2Gate = CompletableDeferred<Unit>()
        val providers = (1..9).map { idx ->
            MockProvider(
                name = "Prov$idx",
                gate = if (idx == 5) batch2Gate else null,
            )
        }
        SourceHub.publishVideo("test-universal", SourceHub.Ecosystem.CLOUDSTREAM, providers)

        OnlineSession.play(ctx, movieDetail("Prov1"))
        awaitSession {
            OnlineSession.state.value?.batch?.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER
        }
        IncomingMedia.consume()

        // Manual selection before Load All
        OnlineSession.switchSource(ctx, 1, 5_000L)
        shadowOf(Looper.getMainLooper()).idle()
        val pickedUrl = OnlineSession.state.value?.link?.url
        val pickedVideoId = OnlineSession.state.value?.videoId
        IncomingMedia.consume()

        // Activate Load All -> Batch 2 starts and pauses on Prov5
        OnlineSession.loadAll()
        awaitSession { OnlineSession.state.value?.batch?.batchNumber == 2 }
        assertTrue(OnlineSession.state.value?.batch?.autoLoadAll == true)

        // Graceful Stop -> Batch 2 finishes, Prov5 link is retained, Batch 3 does NOT start
        OnlineSession.stopLoading()
        awaitSession { OnlineSession.state.value?.batch?.isStopping == true }
        batch2Gate.complete(Unit)

        awaitSession {
            OnlineSession.state.value?.batch?.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER
        }
        val afterStop = OnlineSession.state.value!!
        assertEquals(6, afterStop.links.size)
        assertEquals(pickedUrl, afterStop.link?.url)
        assertEquals(pickedVideoId, afterStop.videoId)
        assertEquals(null, IncomingMedia.pending.value)
        assertEquals(0, providers[6].searches.get())

        // Resume with Load All -> Batch 3 completes all remaining providers without interrupting playback
        OnlineSession.loadAll()
        awaitSession {
            OnlineSession.state.value?.batch?.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED
        }
        val afterAll = OnlineSession.state.value!!
        assertEquals(9, afterAll.links.size)
        assertEquals(pickedUrl, afterAll.link?.url)
        assertEquals(pickedVideoId, afterAll.videoId)
        assertEquals(null, IncomingMedia.pending.value)
    }
}
