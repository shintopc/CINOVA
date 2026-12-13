/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class UniversalSourceResolverTest {

    private class FakeProvider(
        override var name: String,
        override val supportedTypes: Set<TvType> = setOf(TvType.Movie, TvType.TvSeries),
    ) : MainAPI()

    private class FakeOps(
        private val searchBehavior: suspend (MainAPI, String) -> List<SearchResponse> = { api, q ->
            listOf(with(api) { newMovieSearchResponse(q, "https://${api.name}.example/item", TvType.Movie, fix = false) { year = 2024 } })
        },
        private val loadBehavior: suspend (MainAPI, String) -> OnlineDetail? = { api, url ->
            movieDetail(api.name, "Target Movie", 2024, url = url, playData = "${api.name}:play")
        },
        private val linksBehavior: (MainAPI, String, Boolean) -> Flow<LinkEvent> = { api, _, _ ->
            flow {
                emit(LinkEvent.Link(link("${api.name} 1080p", "https://cdn.example/${api.name}.mp4", providerApi = api.name)))
                emit(LinkEvent.Done(true))
            }
        },
    ) : UniversalSourceResolver.ProviderOps {
        val searchCalls = ConcurrentHashMap<String, AtomicInteger>()
        val loadCalls = ConcurrentHashMap<String, AtomicInteger>()
        val linkCalls = ConcurrentHashMap<String, AtomicInteger>()

        override suspend fun search(api: MainAPI, query: String): List<SearchResponse> {
            searchCalls.computeIfAbsent(api.name) { AtomicInteger(0) }.incrementAndGet()
            return searchBehavior(api, query)
        }

        override suspend fun load(api: MainAPI, url: String): OnlineDetail? {
            loadCalls.computeIfAbsent(api.name) { AtomicInteger(0) }.incrementAndGet()
            return loadBehavior(api, url)
        }

        override fun links(
            api: MainAPI,
            data: String,
            isOrigin: Boolean,
            detail: OnlineDetail?,
            episode: OnlineEpisode?,
            context: Context?,
        ): Flow<LinkEvent> {
            linkCalls.computeIfAbsent(api.name) { AtomicInteger(0) }.incrementAndGet()
            return linksBehavior(api, data, isOrigin)
        }
    }

    companion object {
        fun movieDetail(
            api: String,
            name: String = "Target Movie",
            year: Int? = 2024,
            url: String = "https://$api.example/item",
            playData: String? = "$api:play",
        ) = OnlineDetail(
            api = api,
            url = url,
            name = name,
            kind = OnlineKind.MOVIE,
            type = "Movie",
            posterUrl = null,
            backgroundUrl = null,
            posterHeaders = emptyMap(),
            plot = null,
            year = year,
            tags = emptyList(),
            durationMin = 120,
            score = null,
            contentRating = null,
            playData = playData,
            episodes = emptyMap(),
            seasonNames = emptyMap(),
            recommendations = emptyList(),
        )

        fun link(
            name: String,
            url: String,
            source: String = "Host",
            quality: Int = 1080,
            referer: String? = null,
            headers: Map<String, String> = emptyMap(),
            providerApi: String? = null,
        ) = OnlineLink(
            name = name,
            source = source,
            url = url,
            referer = referer,
            quality = quality,
            isHls = false,
            isDash = false,
            headers = headers,
            providerApi = providerApi,
        )
    }

    private suspend fun awaitUntil(timeoutMs: Long = 5_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate()) {
            if (System.currentTimeMillis() >= deadline) throw AssertionError("Timed out waiting for condition")
            delay(15)
        }
    }

    @Test
    fun batchBehavior_firstPlayStartsThree_pauses_loadMoreRunsNextThree_andFinalBatchHandlesRemainder() = runBlocking {
        val providers = (1..8).map { FakeProvider("P$it") }
        val ops = FakeOps()
        val resolver = UniversalSourceResolver(
            batchSize = UniversalSourceResolver.DEFAULT_BATCH_SIZE,
            perProviderTimeoutMs = 3_000L,
            dispatcher = Dispatchers.Default,
            providerOps = ops,
        )
        val links = CopyOnWriteArrayList<OnlineLink>()
        val statuses = CopyOnWriteArrayList<UniversalSourceResolver.ResolverStatus>()

        val originDetail = movieDetail("P1")
        val identity = TitleIdentity.from(originDetail)
        val sid = resolver.startSession(
            identity = identity,
            eligibleProviders = providers,
            originDetail = originDetail,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    when (event) {
                        is UniversalSourceResolver.Event.LinkFound -> links.add(event.link)
                        is UniversalSourceResolver.Event.BatchUpdated -> statuses.add(event.batchState.status)
                        else -> Unit
                    }
                }
            },
        )

        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        assertEquals(3, links.size)
        assertEquals(listOf("P1", "P2", "P3"), links.mapNotNull { it.providerApi }.sorted())
        // Origin provider P1 used originData directly without re-searching; P2 and P3 searched once; P4..P8 did NOT start.
        assertEquals(0, ops.searchCalls["P1"]?.get() ?: 0)
        assertEquals(1, ops.searchCalls["P2"]?.get() ?: 0)
        assertEquals(1, ops.searchCalls["P3"]?.get() ?: 0)
        (4..8).forEach { idx -> assertEquals(0, ops.searchCalls["P$idx"]?.get() ?: 0) }
        assertEquals(5, resolver.batchState.value.pendingCount)
        assertTrue(UniversalSourceResolver.ResolverStatus.BATCH_COMPLETED in statuses)

        // Ensure waiting does NOT auto-start batch 2.
        delay(120)
        assertEquals(3, links.size)
        assertEquals(0, ops.searchCalls["P4"]?.get() ?: 0)

        // Load More starts Batch 2 (P4, P5, P6) — previous providers P1..P3 are not searched again.
        assertTrue(resolver.loadMore(sid))
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        assertEquals(6, links.size)
        assertEquals(2, resolver.batchState.value.pendingCount)
        assertEquals(0, ops.searchCalls["P1"]?.get() ?: 0)
        assertEquals(1, ops.searchCalls["P2"]?.get() ?: 0)
        assertEquals(1, ops.searchCalls["P3"]?.get() ?: 0)
        (4..6).forEach { idx -> assertEquals(1, ops.searchCalls["P$idx"]?.get() ?: 0) }
        assertEquals(0, ops.searchCalls["P7"]?.get() ?: 0)

        // Load More starts final batch (P7, P8 — fewer than 3).
        assertTrue(resolver.loadMore(sid))
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertEquals(8, links.size)
        assertEquals(0, resolver.batchState.value.pendingCount)
        assertFalse(resolver.batchState.value.canLoadMore)
        assertFalse(resolver.loadMore(sid))
    }

    @Test
    fun repeatedLoadMoreClicksWhileLoadingDoNotCreateDuplicateBatches() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val providers = (1..9).map { FakeProvider("P$it") }
        val ops = FakeOps(
            linksBehavior = { api, _, _ ->
                flow {
                    if (api.name == "P4") gate.await()
                    emit(LinkEvent.Link(link("${api.name}", "https://cdn.example/${api.name}.mp4", providerApi = api.name)))
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(perProviderTimeoutMs = 5_000L, dispatcher = Dispatchers.Default, providerOps = ops)
        val sid = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1")),
            eligibleProviders = providers,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) = Unit
            },
        )
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }

        assertTrue(resolver.loadMore(sid))
        // Rapid duplicate clicks while Batch 2 is still running must be ignored.
        assertFalse(resolver.loadMore(sid))
        assertFalse(resolver.loadMore(sid))
        assertEquals(2, resolver.batchState.value.batchNumber)
        assertEquals(0, ops.searchCalls["P7"]?.get() ?: 0)

        gate.complete(Unit)
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        assertEquals(3, resolver.batchState.value.pendingCount)
        assertEquals(0, ops.searchCalls["P7"]?.get() ?: 0)
    }

    @Test
    fun fastProviderLinksAppearWithoutWaitingForSlowerProviderInSameBatch() = runBlocking {
        val slowGate = CompletableDeferred<Unit>()
        val providers = listOf(FakeProvider("FastA"), FakeProvider("SlowB"), FakeProvider("FastC"))
        val ops = FakeOps(
            linksBehavior = { api, _, _ ->
                flow {
                    if (api.name == "SlowB") slowGate.await()
                    emit(LinkEvent.Link(link("${api.name} 1", "https://cdn.example/${api.name}/1.mp4", providerApi = api.name)))
                    if (api.name == "FastA") {
                        emit(LinkEvent.Link(link("${api.name} 2", "https://cdn.example/${api.name}/2.mp4", providerApi = api.name)))
                    }
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(perProviderTimeoutMs = 5_000L, dispatcher = Dispatchers.Default, providerOps = ops)
        val links = CopyOnWriteArrayList<OnlineLink>()
        resolver.startSession(
            identity = TitleIdentity.from(movieDetail("FastA")),
            eligibleProviders = providers,
            originData = "FastA:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) links.add(event.link)
                }
            },
        )

        // FastA (2 links) and FastC (1 link) must appear while SlowB is still blocked!
        awaitUntil { links.size == 3 }
        assertTrue(resolver.batchState.value.isLoading)
        assertEquals(UniversalSourceResolver.ProviderStatus.LOADING, resolver.batchState.value.providers["SlowB"]?.status)

        slowGate.complete(Unit)
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertEquals(4, links.size)
    }

    @Test
    fun oneProviderFailureAndTimeoutDoNotStopOrBlockOtherProviders() = runBlocking {
        val providers = listOf(FakeProvider("Boom"), FakeProvider("Hang"), FakeProvider("Good"), FakeProvider("Next"))
        val ops = FakeOps(
            searchBehavior = { api, q ->
                when (api.name) {
                    "Boom" -> error("HTTP 500")
                    "Hang" -> { delay(10_000); emptyList() }
                    else -> listOf(with(api) { newMovieSearchResponse(q, "https://${api.name}.example/m", TvType.Movie, fix = false) { year = 2024 } })
                }
            },
        )
        val resolver = UniversalSourceResolver(
            batchSize = 3,
            perProviderTimeoutMs = 250L,
            dispatcher = Dispatchers.Default,
            providerOps = ops,
        )
        val links = CopyOnWriteArrayList<OnlineLink>()
        resolver.startSession(
            identity = TitleIdentity.from(movieDetail("Other")),
            eligibleProviders = providers,
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) links.add(event.link)
                }
            },
        )

        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        assertEquals(1, links.size)
        assertEquals("Good", links.single().providerApi)
        assertEquals(UniversalSourceResolver.ProviderStatus.FAILED, resolver.batchState.value.providers["Boom"]?.status)
        assertEquals(UniversalSourceResolver.ProviderStatus.TIMED_OUT, resolver.batchState.value.providers["Hang"]?.status)
        assertEquals(UniversalSourceResolver.ProviderStatus.COMPLETED, resolver.batchState.value.providers["Good"]?.status)
    }

    @Test
    fun deduplicatesIdenticalLinksSafelyWithoutMergingDistinctUrlsWithSameLabel() = runBlocking {
        val providers = listOf(FakeProvider("P1"), FakeProvider("P2"))
        val ops = FakeOps(
            linksBehavior = { api, _, _ ->
                flow {
                    // Identical URL + headers from both P1 and P2 -> deduplicated to 1.
                    emit(LinkEvent.Link(link("1080p", "https://cdn.example/same.mp4", providerApi = api.name)))
                    // Same display name "1080p" but different URL -> MUST NOT be merged!
                    emit(LinkEvent.Link(link("1080p", "https://cdn.example/${api.name}/unique.mp4", providerApi = api.name)))
                    // Same URL as above but different Referer -> MUST NOT be merged!
                    if (api.name == "P2") {
                        emit(LinkEvent.Link(link("1080p", "https://cdn.example/same.mp4", referer = "https://p2.example/", providerApi = api.name)))
                    }
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(perProviderTimeoutMs = 3_000L, dispatcher = Dispatchers.Default, providerOps = ops)
        val links = CopyOnWriteArrayList<OnlineLink>()
        resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1")),
            eligibleProviders = providers,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) links.add(event.link)
                }
            },
        )
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertEquals(4, links.size)
    }

    @Test
    fun queueEligibilityFiltersDisabledUnloadedIncompatibleAndAdultProviders() {
        val origin = FakeProvider("Origin", setOf(TvType.Movie))
        val movieOk = FakeProvider("MovieOk", setOf(TvType.Movie))
        val disabled = FakeProvider("Disabled", setOf(TvType.Movie))
        val unloaded = FakeProvider("Unloaded", setOf(TvType.Movie))
        val animeOnly = FakeProvider("AnimeOnly", setOf(TvType.Anime))
        val adultSite = FakeProvider("AdultXXX", setOf(TvType.NSFW))
        val pinned = FakeProvider("Pinned", setOf(TvType.Movie, TvType.TvSeries))

        val installed = listOf(
            InstalledExtension("Origin", "Origin", 1, "r", "R", "o.cs3", "", ""),
            InstalledExtension("MovieOk", "MovieOk", 1, "r", "R", "m.cs3", "", "", enabled = true),
            InstalledExtension("Disabled", "Disabled", 1, "r", "R", "d.cs3", "", "", enabled = false),
            InstalledExtension("Unloaded", "Unloaded", 1, "r", "R", "u.cs3", "", "", enabled = true),
        )
        val runtime = mapOf(
            "r#Origin" to ExtensionManager.LoadInfo(loaded = true),
            "r#MovieOk" to ExtensionManager.LoadInfo(loaded = true),
            "r#Disabled" to ExtensionManager.LoadInfo(loaded = false),
            "r#Unloaded" to ExtensionManager.LoadInfo(loaded = false, error = "init failed"),
        )
        val identity = TitleIdentity.from(movieDetail("Origin"))
        val queue = UniversalSourceResolver.buildEligibleQueue(
            identity = identity,
            allProviders = listOf(movieOk, disabled, unloaded, animeOnly, adultSite, pinned, origin),
            installed = installed,
            runtime = runtime,
            adultOn = false,
            adultPrivate = false,
            contentMode = Profiles.ContentMode.STANDARD,
            pinnedNames = listOf("Pinned"),
            speedOrder = false,
        )
        // Origin first, then Pinned, then MovieOk. Disabled, Unloaded, AnimeOnly, and AdultXXX are excluded.
        assertEquals(listOf("Origin", "Pinned", "MovieOk"), queue.map { it.name })
    }

    @Test
    fun cancelAndNewSessionPreventStaleResultsFromAppearing() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val providers = listOf(FakeProvider("Slow"), FakeProvider("Fast"))
        val ops = FakeOps(
            linksBehavior = { api, data, _ ->
                flow {
                    if (api.name == "Slow") gate.await()
                    emit(LinkEvent.Link(link("$data", "https://cdn.example/$data.mp4", providerApi = api.name)))
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(perProviderTimeoutMs = 5_000L, dispatcher = Dispatchers.Default, providerOps = ops)
        val session1Links = Collections.synchronizedList(mutableListOf<OnlineLink>())
        val session2Links = Collections.synchronizedList(mutableListOf<OnlineLink>())

        val sid1 = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("Slow", name = "Old Movie")),
            eligibleProviders = listOf(providers[0]),
            originData = "old",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound && event.sessionId == 1L) {
                        session1Links.add(event.link)
                    }
                }
            },
        )

        val sid2 = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("Fast", name = "New Movie")),
            eligibleProviders = listOf(providers[1]),
            originData = "new",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) {
                        session2Links.add(event.link)
                    }
                }
            },
        )
        assertTrue(sid2 > sid1)
        gate.complete(Unit)
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertTrue(session1Links.isEmpty())
        assertEquals(listOf("new"), session2Links.map { it.name })
    }

    @Test
    fun loadAllStartsContinuousBatchLoading_maintainsBatchSizeThree_andStopsAtCompletion() = runBlocking {
        val providers = (1..8).map { FakeProvider("P$it") }
        val maxConcurrent = AtomicInteger(0)
        val currentConcurrent = AtomicInteger(0)
        val batchNumbersSeen = CopyOnWriteArrayList<Int>()
        val ops = FakeOps(
            linksBehavior = { api, _, _ ->
                flow {
                    val c = currentConcurrent.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, c) }
                    delay(20)
                    currentConcurrent.decrementAndGet()
                    emit(LinkEvent.Link(link(api.name, "https://cdn.example/${api.name}.mp4", providerApi = api.name)))
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(
            batchSize = 3,
            perProviderTimeoutMs = 5_000L,
            maxConcurrentProviders = 3,
            dispatcher = Dispatchers.Default,
            providerOps = ops,
        )
        val links = CopyOnWriteArrayList<OnlineLink>()
        val sid = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1")),
            eligibleProviders = providers,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    when (event) {
                        is UniversalSourceResolver.Event.LinkFound -> links.add(event.link)
                        is UniversalSourceResolver.Event.BatchUpdated -> {
                            val bs = event.batchState
                            if (bs.status == UniversalSourceResolver.ResolverStatus.LOADING_NEXT_BATCH ||
                                bs.status == UniversalSourceResolver.ResolverStatus.LOADING_BATCH
                            ) {
                                batchNumbersSeen.add(bs.batchNumber)
                            }
                        }
                        else -> Unit
                    }
                }
            },
        )
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        assertEquals(3, links.size)

        // Activate Load All: processes Batch 2 (3 providers) then Batch 3 (2 providers) sequentially.
        assertTrue(resolver.loadAll(sid))
        // Repeated Load All clicks while active do not start duplicate loops.
        assertFalse(resolver.loadAll(sid))
        assertFalse(resolver.loadMore(sid))

        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        val finalState = resolver.batchState.value
        assertEquals(8, links.size)
        assertEquals(0, finalState.pendingCount)
        assertFalse(finalState.autoLoadAll)
        assertFalse(finalState.stopRequested)
        assertFalse(finalState.canLoadMore)
        assertFalse(finalState.canLoadAll)
        assertTrue(maxConcurrent.get() <= 3)
        assertEquals(listOf(1, 2, 3), batchNumbersSeen.distinct())
    }

    @Test
    fun gracefulStopAllowsCurrentBatchToFinish_retainsLinks_preventsNextBatch_andAllowsResume() = runBlocking {
        val batch2Gate = CompletableDeferred<Unit>()
        val providers = (1..9).map { FakeProvider("P$it") }
        val ops = FakeOps(
            linksBehavior = { api, _, _ ->
                flow {
                    if (api.name == "P5") batch2Gate.await()
                    emit(LinkEvent.Link(link(api.name, "https://cdn.example/${api.name}.mp4", providerApi = api.name)))
                    emit(LinkEvent.Done(true))
                }
            },
        )
        val resolver = UniversalSourceResolver(
            batchSize = 3,
            perProviderTimeoutMs = 5_000L,
            dispatcher = Dispatchers.Default,
            providerOps = ops,
        )
        val links = CopyOnWriteArrayList<OnlineLink>()
        val sid = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1")),
            eligibleProviders = providers,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) links.add(event.link)
                }
            },
        )
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }

        // Start Load All -> Batch 2 begins and pauses on P5.
        assertTrue(resolver.loadAll(sid))
        awaitUntil {
            val bs = resolver.batchState.value
            bs.batchNumber == 2 && bs.isLoading && bs.autoLoadAll
        }

        // Request graceful stop while Batch 2 is running.
        assertTrue(resolver.stopLoading(sid))
        // Repeated stop clicks are harmless.
        assertFalse(resolver.stopLoading(sid))
        assertTrue(resolver.batchState.value.isStopping)
        assertFalse(resolver.batchState.value.canLoadMore)
        // Batch 3 must NOT have started.
        assertEquals(0, ops.searchCalls["P7"]?.get() ?: 0)

        // Allow P5 in Batch 2 to finish; its link must be retained, then resolver must pause before Batch 3!
        batch2Gate.complete(Unit)
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER }
        val paused = resolver.batchState.value
        assertEquals(6, links.size)
        assertTrue(links.any { it.providerApi == "P5" })
        assertFalse(paused.autoLoadAll)
        assertFalse(paused.stopRequested)
        assertFalse(paused.isStopping)
        assertTrue(paused.canLoadMore)
        assertTrue(paused.canLoadAll)
        assertEquals(3, paused.pendingCount)
        assertEquals(0, ops.searchCalls["P7"]?.get() ?: 0)

        // After graceful stop, user can resume with Load More OR Load All.
        assertTrue(resolver.loadAll(sid))
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertEquals(9, links.size)
    }

    @Test
    fun loadAllDuringManualBatchChainsAutomatically_andErrorsOrEmptyBatchesDoNotBreakIt() = runBlocking {
        val batch1Gate = CompletableDeferred<Unit>()
        val providers = listOf(
            FakeProvider("P1"),
            FakeProvider("P2"),
            FakeProvider("P3"),
            FakeProvider("Boom4"),
            FakeProvider("Hang5"),
            FakeProvider("Empty6"),
            FakeProvider("Good7"),
        )
        val ops = FakeOps(
            searchBehavior = { api, q ->
                when (api.name) {
                    "P2" -> {
                        batch1Gate.await()
                        listOf(with(api) { newMovieSearchResponse(q, "https://${api.name}.example/m", TvType.Movie, fix = false) { year = 2024 } })
                    }
                    "Boom4" -> error("HTTP 500")
                    "Hang5" -> {
                        delay(5_000)
                        emptyList()
                    }
                    "Empty6" -> emptyList()
                    else -> listOf(with(api) { newMovieSearchResponse(q, "https://${api.name}.example/m", TvType.Movie, fix = false) { year = 2024 } })
                }
            },
        )
        val resolver = UniversalSourceResolver(
            batchSize = 3,
            perProviderTimeoutMs = 200L,
            dispatcher = Dispatchers.Default,
            providerOps = ops,
        )
        val links = CopyOnWriteArrayList<OnlineLink>()
        val sid = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1")),
            eligibleProviders = providers,
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    if (event is UniversalSourceResolver.Event.LinkFound) links.add(event.link)
                }
            },
        )
        awaitUntil { resolver.batchState.value.isLoading }
        // Activate Load All while Batch 1 is still loading manually.
        assertTrue(resolver.loadAll(sid))
        assertTrue(resolver.batchState.value.autoLoadAll)
        batch1Gate.complete(Unit)

        // Batch 2 has Boom4 (error), Hang5 (timeout), Empty6 (empty) -> 0 links, yet Batch 3 (Good7) still runs!
        awaitUntil { resolver.batchState.value.status == UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED }
        assertTrue(links.any { it.providerApi == "Good7" })
        assertEquals(4, links.size)
        assertFalse(resolver.batchState.value.autoLoadAll)

        // New session must not inherit previous autoLoadAll state.
        val sid2 = resolver.startSession(
            identity = TitleIdentity.from(movieDetail("P1", name = "Next Film")),
            eligibleProviders = listOf(FakeProvider("P1"), FakeProvider("P3")),
            originData = "P1:play",
            listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) = Unit
            },
        )
        assertTrue(sid2 > sid)
        assertFalse(resolver.batchState.value.autoLoadAll)
        assertFalse(resolver.batchState.value.stopRequested)
    }
}
