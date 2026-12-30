/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.ExternalIds
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.SearchRanker
import com.shintopc.cinova.online.UnifiedSearchGrouper
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.ui.navigation.Screen
import com.shintopc.cinova.ui.screens.online.shouldCancelNexusSessionOnDispose
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class NexusSearchEngineTest {

    private fun fakeApi(name: String, url: String = "https://$name.example") = object : MainAPI() {
        override var name = name
        override var mainUrl = url
    }

    private fun item(
        name: String,
        api: String,
        url: String = "https://$api.example/${name.hashCode()}",
        type: String? = "Movie",
        year: Int? = null,
    ) = OnlineItem(name = name, url = url, api = api, posterUrl = null, type = type, year = year)

    @Before
    fun setUp() {
        NexusSearchEngine.resetForTest()
        ProviderPerformanceTracker.resetForTest()
        SmartSearchCache.clear()
        SearchAnalytics.reset()
    }

    @After
    fun tearDown() {
        NexusSearchEngine.resetForTest()
    }

    @Test
    fun schedulerOrdersAllFiveTiersAndEnforcesFairnessAndHostCap() {
        val now = 1_000_000L
        val apis = listOf(
            fakeApi("Quarantined", "https://q.example"),
            fakeApi("Slow", "https://s.example"),
            fakeApi("Unknown", "https://u.example"),
            fakeApi("Healthy", "https://h.example"),
            fakeApi("Fast", "https://f.example"),
            fakeApi("Pinned", "https://p.example"),
        )
        val metrics = mapOf(
            "Fast" to ProviderPerformanceTracker.Metrics(avgMs = 800, recentSamples = listOf(700, 900), successes = 10, failures = 0, lastSuccessAtMs = now),
            "Healthy" to ProviderPerformanceTracker.Metrics(avgMs = 4000, recentSamples = listOf(3800, 4200), successes = 8, failures = 1, lastSuccessAtMs = now),
            "Slow" to ProviderPerformanceTracker.Metrics(avgMs = 9500, recentSamples = listOf(9500), successes = 3, failures = 1, lastSuccessAtMs = now),
            "Quarantined" to ProviderPerformanceTracker.Metrics(avgMs = 15000, consecutiveFails = 4, failures = 4, timeouts = 3, lastFailAtMs = now),
        )

        val scheduled = ProviderScheduler.schedule(apis, pinnedNames = listOf("Pinned"), metricsLookup = { metrics[it] }, nowMs = now)
        assertEquals(
            listOf("Pinned", "Fast", "Healthy", "Unknown", "Slow", "Quarantined"),
            scheduled.map { it.api.name },
        )
        assertEquals(ProviderScheduler.Tier.PINNED_HEALTHY, scheduled[0].tier)
        assertEquals(ProviderScheduler.Tier.FAST_RELIABLE, scheduled[1].tier)
        assertEquals(ProviderScheduler.Tier.HEALTHY, scheduled[2].tier)
        assertEquals(ProviderScheduler.Tier.UNKNOWN, scheduled[3].tier)
        assertEquals(ProviderScheduler.Tier.SLOW_OR_QUARANTINED, scheduled[4].tier)
        assertEquals(ProviderScheduler.Tier.SLOW_OR_QUARANTINED, scheduled[5].tier)

        // Slow-slot fairness cap: while fast providers remain, maxSlowSlots prevents slow starvation.
        val budget = ProviderScheduler.ConcurrencyBudget(totalSlots = 6, maxSlowSlots = 1, maxPerHost = 2)
        val slowThenFast = listOf(scheduled[4], scheduled[1])
        assertEquals(1, ProviderScheduler.pickNextIndex(slowThenFast, runningSlow = 1, runningByHost = emptyMap(), budget = budget))
        // Once only slow/quarantined remain, they DO get scheduled (never permanently excluded).
        assertEquals(0, ProviderScheduler.pickNextIndex(listOf(scheduled[5]), runningSlow = 0, runningByHost = emptyMap(), budget = budget))

        // Per-host cap blocks 3rd concurrent request to same host.
        val sameHost = listOf(ProviderScheduler.ScheduledProvider(fakeApi("Mirror1", "https://cdn.example"), ProviderScheduler.Tier.FAST_RELIABLE, "cdn.example", 1.0))
        assertEquals(-1, ProviderScheduler.pickNextIndex(sameHost, runningSlow = 0, runningByHost = mapOf("cdn.example" to 2), budget = budget))
    }

    @Test
    fun performanceTrackerQuarantinesAndRecoversAfterCooldownOrSuccess() {
        val t0 = 100_000L
        var m: ProviderPerformanceTracker.Metrics? = null
        repeat(3) { i ->
            m = ProviderPerformanceTracker.next(m, 9_000L, ok = false, timedOut = true, resultCount = 0, nowMs = t0 + i * 1000L)
        }
        val metricsObj = requireNotNull(m)
        assertTrue(metricsObj.isQuarantined(t0 + 5_000L))
        assertEquals(ProviderPerformanceTracker.MIN_ADAPTIVE_TIMEOUT_MS, metricsObj.effectiveTimeoutMs(retry = false, nowMs = t0 + 5_000L))
        assertEquals(ProviderPerformanceTracker.MAX_ADAPTIVE_TIMEOUT_MS, metricsObj.effectiveTimeoutMs(retry = true, nowMs = t0 + 5_000L))
        // Cooldown expires -> no longer quarantined.
        assertFalse(metricsObj.isQuarantined(t0 + ProviderPerformanceTracker.QUARANTINE_COOLDOWN_MS + 10_000L))
        // One success also clears quarantine immediately.
        val recovered = ProviderPerformanceTracker.next(m, 1_200L, ok = true, timedOut = false, resultCount = 5, nowMs = t0 + 10_000L)
        assertFalse(recovered.isQuarantined(t0 + 10_000L))
        assertEquals(0, recovered.consecutiveFails)
    }

    @Test
    fun smartSearchCacheHandlesFreshStaleMissAndProviderInvalidation() {
        val now = 1_000_000L
        val d = listOf(item("Dune", "ProvA", year = 2021))
        SmartSearchCache.put("ProvA", "  DUNE  ", d, nowMs = now, freshTtlMs = 10_000L, staleTtlMs = 30_000L)

        assertEquals(SmartSearchCache.Status.FRESH, SmartSearchCache.lookup("ProvA", "dune", nowMs = now + 5_000L).status)
        assertEquals(SmartSearchCache.Status.STALE, SmartSearchCache.lookup("ProvA", "dune", nowMs = now + 20_000L).status)
        assertEquals(SmartSearchCache.Status.MISS, SmartSearchCache.lookup("ProvA", "dune", nowMs = now + 40_000L).status)

        // Prefix local search.
        SmartSearchCache.put("ProvA", "batman", listOf(item("The Batman", "ProvA", year = 2022)), nowMs = now)
        assertEquals(1, SmartSearchCache.searchLocal("bat", nowMs = now + 1000L).size)

        // Invalidating a provider clears only that provider's entries.
        SmartSearchCache.put("ProvB", "batman", listOf(item("The Batman", "ProvB", year = 2022)), nowMs = now)
        SmartSearchCache.invalidateProvider("ProvA")
        assertEquals(SmartSearchCache.Status.MISS, SmartSearchCache.lookup("ProvA", "batman", nowMs = now + 1000L).status)
        assertEquals(SmartSearchCache.Status.FRESH, SmartSearchCache.lookup("ProvB", "batman", nowMs = now + 1000L).status)
    }

    @Test
    fun incrementalAggregatorReusesParsedMetadataSkipsUnchangedAndSplitsRemakes() {
        val agg = IncrementalSearchAggregator(speedStats = { null })
        agg.reset("lion king", sourceOrder = listOf("A", "B", "C"))

        val pA = listOf(item("The Lion King", "A", year = 1994))
        val (g1, s1) = agg.ingestProvider("A", pA)
        assertEquals(1, g1.size)
        assertEquals(1, s1.parsedNew)
        assertFalse(s1.skippedUnchanged)

        // Re-ingesting identical payload skips work completely.
        val (_, sDup) = agg.ingestProvider("A", pA)
        assertTrue(sDup.skippedUnchanged)
        assertEquals(0, sDup.parsedNew)

        // Yearless item from B merges initially (only 1 known year).
        val (g2, _) = agg.ingestProvider("B", listOf(item("The Lion King", "B", year = null)))
        assertEquals(1, g2.size)
        assertEquals(2, g2[0].sourceCount)

        // Remake from C (2019) triggers targeted bucket split into 3 separate cards!
        val (g3, _) = agg.ingestProvider("C", listOf(item("The Lion King", "C", year = 2019)))
        assertEquals(3, g3.size)

        // Removing provider C collapses remake ambiguity back cleanly.
        val g4 = agg.removeProvider("C")
        assertEquals(1, g4.size)
        assertEquals(2, g4[0].sourceCount)

        // External ID conflict stays separate.
        val i1 = item("Avatar", "A", url = "https://a/1", year = 2009)
        val i2 = item("Avatar", "B", url = "https://b/1", year = 2009)
        agg.reset(
            "avatar",
            externalIdsByKey = mapOf(
                i1.key to ExternalIds(imdbId = "tt0499549"),
                i2.key to ExternalIds(imdbId = "tt9999999"),
            ),
        )
        agg.ingestProvider("A", listOf(i1))
        val (gExt, _) = agg.ingestProvider("B", listOf(i2))
        assertEquals(2, gExt.size)
        assertEquals(2, gExt.map { it.groupId }.toSet().size)

        // Same-provider duplicate title+year must always produce unique groupIds (prevents LazyGrid crash).
        agg.reset("cosmic samson")
        val (gSame, _) = agg.ingestProvider(
            "ProvA",
            listOf(
                item("Cosmic Samson", "ProvA", url = "https://a.example/cosmic-1", year = 2026),
                item("Cosmic Samson", "ProvA", url = "https://a.example/cosmic-2", year = 2026),
            ),
        )
        assertEquals(2, gSame.size)
        assertEquals(2, gSame.map { it.groupId }.toSet().size)
    }

    @Test
    fun adaptiveDebounceValuesAreSensible() {
        assertEquals(0L, NexusSearchEngine.adaptiveDebounceMs("a", explicitSubmit = true))
        assertEquals(-1L, NexusSearchEngine.adaptiveDebounceMs("a", explicitSubmit = false))
        assertEquals(NexusSearchEngine.SHORT_QUERY_DEBOUNCE_MS, NexusSearchEngine.adaptiveDebounceMs("ba", explicitSubmit = false))
        assertEquals(NexusSearchEngine.NORMAL_QUERY_DEBOUNCE_MS, NexusSearchEngine.adaptiveDebounceMs("batman", explicitSubmit = false))
    }

    @Test
    fun wave1TailCapAppliesOnlyToNonPinnedNonRetryFirstWave() {
        val max = ProviderPerformanceTracker.MAX_ADAPTIVE_TIMEOUT_MS
        val cap = NexusSearchEngine.WAVE1_NON_PINNED_MAX_TIMEOUT_MS
        assertEquals(cap, NexusSearchEngine.effectiveWaveTimeoutMs(max, isFirstWave = true, retry = false, tier = ProviderScheduler.Tier.HEALTHY))
        assertEquals(cap, NexusSearchEngine.effectiveWaveTimeoutMs(max, isFirstWave = true, retry = false, tier = ProviderScheduler.Tier.UNKNOWN))
        assertEquals(max, NexusSearchEngine.effectiveWaveTimeoutMs(max, isFirstWave = true, retry = false, tier = ProviderScheduler.Tier.PINNED_HEALTHY))
        assertEquals(max, NexusSearchEngine.effectiveWaveTimeoutMs(max, isFirstWave = true, retry = true, tier = ProviderScheduler.Tier.HEALTHY))
        assertEquals(max, NexusSearchEngine.effectiveWaveTimeoutMs(max, isFirstWave = false, retry = false, tier = ProviderScheduler.Tier.HEALTHY))
        assertEquals(5_000L, NexusSearchEngine.effectiveWaveTimeoutMs(5_000L, isFirstWave = true, retry = false, tier = ProviderScheduler.Tier.FAST_RELIABLE))
    }

    @Test
    fun analyticsTracksLifecycleAndCacheRatio() {
        val qid = SearchAnalytics.beginQuery(nowNs = 1_000_000_000L)
        SearchAnalytics.markFirstLocal(qid, nowNs = 1_005_000_000L)
        SearchAnalytics.markProviderFinished(qid, "Fast", 120L, fromCache = false, hasItems = true, nowNs = 1_120_000_000L)
        SearchAnalytics.markFirstGrouped(qid, nowNs = 1_125_000_000L)
        SearchAnalytics.markQueryComplete(qid, nowNs = 1_800_000_000L)
        SearchAnalytics.recordCacheHit(stale = false)
        SearchAnalytics.recordCacheMiss()
        SearchAnalytics.recordDetailsLoad(85L, cacheHit = true)
        SearchAnalytics.recordFallbackDuration(420L)

        val snap = SearchAnalytics.snapshot.value
        assertEquals(5L, snap.queryToFirstLocalMs)
        assertEquals(120L, snap.queryToFirstLiveMs)
        assertEquals(125L, snap.queryToFirstGroupedMs)
        assertEquals(800L, snap.totalCompletionMs)
        assertEquals(0.5, snap.cacheHitRatio, 0.001)
        assertEquals(85L, snap.detailsLoadMs)
        assertEquals(true, snap.detailsCacheHit)
        assertEquals(420L, snap.lastFallbackDurationMs)
    }

    @Test
    fun retryIsolationOnlyMatchesSameQuery() {
        assertTrue(NexusSearchEngine.shouldRetryQuery("dune", "dune"))
        assertFalse(NexusSearchEngine.shouldRetryQuery("dune", "inception"))
        assertFalse(NexusSearchEngine.shouldRetryQuery(null, "dune"))
        assertFalse(NexusSearchEngine.shouldRetryQuery("", ""))
    }

    @Test
    fun staleCacheOutcomePreservedOnRefreshFailureAndReplacedOnSuccess() {
        // Stale cache + failed live refresh -> STALE with preserved stale count.
        val failedWithStale = NexusSearchEngine.resolveProviderOutcome(
            errorMsg = "Timed out",
            liveCount = 0,
            staleCount = 5,
            fromFreshCache = false,
        )
        assertEquals(Triple(NexusSearchEngine.ProviderStatus.STALE, 5, true), failedWithStale)

        // Stale cache + successful live refresh -> DONE with fresh live count.
        val refreshed = NexusSearchEngine.resolveProviderOutcome(
            errorMsg = null,
            liveCount = 8,
            staleCount = 5,
            fromFreshCache = false,
        )
        assertEquals(Triple(NexusSearchEngine.ProviderStatus.DONE, 8, false), refreshed)

        // No cache + failed live refresh -> FAILED with 0 count.
        val failedNoCache = NexusSearchEngine.resolveProviderOutcome(
            errorMsg = "HTTP 500",
            liveCount = 0,
            staleCount = 0,
            fromFreshCache = false,
        )
        assertEquals(Triple(NexusSearchEngine.ProviderStatus.FAILED, 0, false), failedNoCache)

        // Fresh cache hit -> DONE with fromCache = true.
        val fresh = NexusSearchEngine.resolveProviderOutcome(
            errorMsg = null,
            liveCount = 3,
            staleCount = 0,
            fromFreshCache = true,
        )
        assertEquals(Triple(NexusSearchEngine.ProviderStatus.DONE, 3, true), fresh)
    }

    @Test
    fun boundedLruCacheEvictsLeastRecentlyUsedAndSurvivesConcurrency() {
        val cache = com.shintopc.cinova.online.OnlineRepository.BoundedLruCache<String, Int>(maxEntries = 3)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("c", 3)
        // Touch "a" so "b" becomes least recently used.
        assertEquals(1, cache.get("a"))
        cache.put("d", 4)

        assertEquals(3, cache.size())
        assertEquals(1, cache.get("a"))
        assertEquals(null, cache.get("b"))
        assertEquals(3, cache.get("c"))
        assertEquals(4, cache.get("d"))

        // Concurrent reads & writes must not throw or exceed capacity.
        val bigCache = com.shintopc.cinova.online.OnlineRepository.BoundedLruCache<String, Int>(maxEntries = 64)
        val threads = (0 until 8).map { t ->
            Thread {
                for (i in 0 until 200) {
                    bigCache.put("t$t-$i", i)
                    bigCache.get("t$t-${(i - 5).coerceAtLeast(0)}")
                }
            }.also { it.start() }
        }
        threads.forEach { it.join() }
        assertTrue(bigCache.size() <= 64)
    }

    @Test
    fun searchMoreProvidersReturnsFalseWhenNoSessionAndCancelClearsSession() {
        NexusSearchEngine.cancel()
        assertFalse(NexusSearchEngine.searchMoreProviders())
        assertFalse(NexusSearchEngine.hasSessionFor("dune"))
        assertFalse(NexusSearchEngine.hasSessionFor(""))
        assertEquals(NexusSearchEngine.SessionStatus.IDLE, NexusSearchEngine.sessionStatusFor("dune"))
    }

    @Test
    fun wave1RemainsActiveDuringFinalizationAndWave2RunsExactlyOnce() = runBlocking {
        val apis = (1..65).map { fakeApi("P$it", "https://p$it.example") }
        val wave1FinalizeReached = CompletableDeferred<Unit>()
        val allowWave1Finalize = CompletableDeferred<Unit>()
        val wave1FlushDone = CompletableDeferred<Unit>()

        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            listOf(item("Movie ${api.name}", api.name, year = 2024))
        }
        NexusSearchEngine.beforeFinalizeHook = { _, waveGen ->
            if (waveGen == 1L) {
                wave1FinalizeReached.complete(Unit)
                allowWave1Finalize.await()
            }
        }
        NexusSearchEngine.flushOverride = {
            if (!wave1FlushDone.isCompleted) wave1FlushDone.complete(Unit)
        }

        NexusSearchEngine.searchInternal(
            rawQuery = "movie",
            apis = apis,
            adultOn = false,
            adultPrivate = false,
            contentMode = Profiles.ContentMode.STANDARD,
        )

        withTimeout(5_000L) { wave1FinalizeReached.await() }
        // P1-1: While Wave 1 is finalizing, it must remain active and block Wave 2.
        assertFalse(NexusSearchEngine.state.value.isComplete)
        assertFalse(NexusSearchEngine.canSearchMoreProviders())
        assertFalse(NexusSearchEngine.searchMoreProviders())

        allowWave1Finalize.complete(Unit)
        val afterWave1 = withTimeout(5_000L) {
            NexusSearchEngine.state.first { it.query == "movie" && it.isComplete && it.totalProviders == 60 }
        }
        assertTrue(afterWave1.canLoadMore)
        assertEquals(5, afterWave1.remainingProviders)
        assertEquals(0, afterWave1.searchingCount)
        assertNull(SearchAnalytics.snapshot.value.totalCompletionMs)

        // Rapid concurrent double-tap on Search Next must launch Wave 2 exactly once.
        val ready = CountDownLatch(2)
        val go = CountDownLatch(1)
        val launched = AtomicInteger(0)
        val racers = (0 until 2).map {
            Thread {
                ready.countDown()
                go.await()
                if (NexusSearchEngine.searchMoreProviders()) launched.incrementAndGet()
            }.also { it.start() }
        }
        ready.await()
        go.countDown()
        racers.forEach { it.join() }
        assertEquals(1, launched.get())

        val afterWave2 = withTimeout(5_000L) {
            NexusSearchEngine.state.first { it.query == "movie" && it.isComplete && it.totalProviders == 65 }
        }
        assertFalse(afterWave2.canLoadMore)
        assertEquals(0, afterWave2.remainingProviders)
        assertEquals(65, afterWave2.providers.size)
        assertNotNull(SearchAnalytics.snapshot.value.totalCompletionMs)
    }

    @Test
    fun wave1CancellationDuringFinalizationDoesNotPublishComplete() = runBlocking {
        val apis = listOf(fakeApi("P1", "https://p1.example"))
        val finalizeReached = CompletableDeferred<Unit>()
        val releaseFinalize = CompletableDeferred<Unit>()
        val finalizeExited = CompletableDeferred<Unit>()

        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            listOf(item("Dune", api.name, year = 2021))
        }
        NexusSearchEngine.beforeFinalizeHook = { _, _ ->
            finalizeReached.complete(Unit)
            try {
                releaseFinalize.await()
            } finally {
                finalizeExited.complete(Unit)
            }
        }
        NexusSearchEngine.flushOverride = {}

        NexusSearchEngine.searchInternal(
            rawQuery = "dune",
            apis = apis,
            adultOn = false,
            adultPrivate = false,
            contentMode = Profiles.ContentMode.STANDARD,
        )
        withTimeout(5_000L) { finalizeReached.await() }
        NexusSearchEngine.cancel()
        releaseFinalize.complete(Unit)
        withTimeout(5_000L) { finalizeExited.await() }

        val cur = NexusSearchEngine.state.value
        assertTrue(cur.isCancelled)
        assertFalse(cur.isComplete)
        assertFalse(cur.canLoadMore)
        assertEquals(0, cur.searchingCount)
        assertEquals(NexusSearchEngine.SessionStatus.CANCELLED, NexusSearchEngine.sessionStatusFor("dune"))
        assertFalse(NexusSearchEngine.hasSessionFor("dune"))
    }

    @Test
    fun sessionStatusDistinguishesActiveCompletedCancelledAndAllowsRestart() = runBlocking {
        val apis = (1..65).map { fakeApi("S$it", "https://s$it.example") }
        val gate = CompletableDeferred<Unit>()
        val firstStarted = CompletableDeferred<Unit>()

        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.flushOverride = {}
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            firstStarted.complete(Unit)
            gate.await()
            listOf(item("Dune", api.name, year = 2021))
        }

        NexusSearchEngine.searchInternal("dune", apis, false, false, Profiles.ContentMode.STANDARD)
        withTimeout(5_000L) { firstStarted.await() }
        assertEquals(NexusSearchEngine.SessionStatus.ACTIVE, NexusSearchEngine.sessionStatusFor("dune"))
        assertTrue(NexusSearchEngine.hasSessionFor("dune"))

        // Cancel while active -> CANCELLED, not reusable, no stuck spinner or dead Search Next.
        NexusSearchEngine.cancel()
        gate.complete(Unit)
        assertEquals(NexusSearchEngine.SessionStatus.CANCELLED, NexusSearchEngine.sessionStatusFor("dune"))
        assertFalse(NexusSearchEngine.hasSessionFor("dune"))
        assertEquals(0, NexusSearchEngine.state.value.searchingCount)
        assertEquals(0, NexusSearchEngine.state.value.remainingProviders)
        assertFalse(NexusSearchEngine.state.value.canLoadMore)
        assertFalse(NexusSearchEngine.searchMoreProviders())

        // Restarting the same query succeeds cleanly.
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            listOf(item("Dune", api.name, year = 2021))
        }
        NexusSearchEngine.searchInternal("dune", apis, false, false, Profiles.ContentMode.STANDARD)
        val completed = withTimeout(5_000L) {
            NexusSearchEngine.state.first { it.query == "dune" && it.isComplete && it.totalProviders == 60 }
        }
        assertEquals(NexusSearchEngine.SessionStatus.COMPLETED, NexusSearchEngine.sessionStatusFor("dune"))
        assertTrue(NexusSearchEngine.hasSessionFor("dune"))
        assertTrue(completed.canLoadMore)
        assertTrue(completed.groups.isNotEmpty())

        // Cancelling AFTER completion preserves displayed groups but marks session non-reusable and disables Search Next.
        NexusSearchEngine.cancel()
        assertEquals(NexusSearchEngine.SessionStatus.CANCELLED, NexusSearchEngine.sessionStatusFor("dune"))
        assertFalse(NexusSearchEngine.hasSessionFor("dune"))
        assertFalse(NexusSearchEngine.state.value.canLoadMore)
        assertFalse(NexusSearchEngine.searchMoreProviders())
        assertTrue(NexusSearchEngine.state.value.groups.isNotEmpty())
    }

    @Test
    fun staleQueryDelayedInitCannotResetOrCorruptNewerQuery() = runBlocking {
        val alphaEntered = CompletableDeferred<Unit>()
        val releaseAlpha = CompletableDeferred<Unit>()
        val alphaExited = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)

        NexusSearchEngine.flushOverride = {}
        NexusSearchEngine.initOverride = {
            if (calls.incrementAndGet() == 1) {
                alphaEntered.complete(Unit)
                try {
                    releaseAlpha.await()
                } finally {
                    alphaExited.complete(Unit)
                }
            }
        }
        NexusSearchEngine.searchProviderOverride = { api, q, _ ->
            listOf(item(if (q == "alpha") "Alpha Movie" else "Beta Movie", api.name, year = 2025))
        }

        val apis = listOf(fakeApi("Prov1", "https://prov1.example"))
        NexusSearchEngine.searchInternal("alpha", apis, false, false, Profiles.ContentMode.STANDARD)
        withTimeout(5_000L) { alphaEntered.await() }

        NexusSearchEngine.searchInternal("beta", apis, false, false, Profiles.ContentMode.STANDARD)
        val betaDone = withTimeout(5_000L) {
            NexusSearchEngine.state.first { it.query == "beta" && it.isComplete }
        }
        assertEquals("Beta Movie", betaDone.groups.single().primary.name)

        // Release stale Query A and wait until it exits; Query B's state must remain intact.
        releaseAlpha.complete(Unit)
        withTimeout(5_000L) { alphaExited.await() }
        assertEquals("beta", NexusSearchEngine.state.value.query)
        assertEquals("Beta Movie", NexusSearchEngine.state.value.groups.single().primary.name)
    }

    @Test
    fun aggregatorRejectsStaleQueryResetIngestRemoveAndSnapshot() {
        val agg = IncrementalSearchAggregator(speedStats = { null })
        assertTrue(agg.resetForQid(2L, "beta", sourceOrder = listOf("ProvB")))
        assertNotNull(agg.ingestProviderForQid("ProvB", listOf(item("Beta Movie", "ProvB", year = 2025)), qid = 2L))

        // Older qid=1 operations must all be rejected without mutating qid=2.
        assertFalse(agg.resetForQid(1L, "alpha", sourceOrder = listOf("ProvA")))
        assertNull(agg.ingestProviderForQid("ProvA", listOf(item("Alpha Movie", "ProvA", year = 2020)), qid = 1L))
        assertNull(agg.ingestProviderDeferredForQid("ProvA", listOf(item("Alpha Movie", "ProvA", year = 2020)), qid = 1L))
        assertNull(agg.removeProviderForQid("ProvB", qid = 1L))
        assertNull(agg.snapshotForQid(1L))

        val snap = agg.snapshotForQid(2L)
        assertNotNull(snap)
        assertEquals(listOf("Beta Movie"), snap!!.map { it.primary.name })
    }

    @Test
    fun cancellationDuringInitPreventsStaleStateAndEmptyLocalStageResetsCount() = runBlocking {
        val apis = listOf(fakeApi("P1", "https://p1.example"))
        // Seed local cache so Query 1 has non-empty localCount.
        SmartSearchCache.put("P1", "dune", listOf(item("Dune", "P1", year = 2021)))
        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.flushOverride = {}
        NexusSearchEngine.searchProviderOverride = { _, q, _ ->
            if (q == "dune") listOf(item("Dune", "P1", year = 2021)) else emptyList()
        }

        NexusSearchEngine.searchInternal("dune", apis, false, false, Profiles.ContentMode.STANDARD)
        val q1 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "dune" && it.isComplete } }
        assertTrue(q1.localCount > 0)

        // B4: Next query with zero local results must reset localCount=0 and groups empty.
        NexusSearchEngine.searchInternal("zzzzqqqq", apis, false, false, Profiles.ContentMode.STANDARD)
        val q2 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "zzzzqqqq" && it.isComplete } }
        assertEquals(0, q2.localCount)
        assertTrue(q2.groups.isEmpty())

        // Cancel immediately from init hook before aggregator.resetForQid runs.
        val cancelDone = CompletableDeferred<Unit>()
        NexusSearchEngine.initOverride = {
            NexusSearchEngine.cancel()
            cancelDone.complete(Unit)
        }
        NexusSearchEngine.searchInternal("omega", apis, false, false, Profiles.ContentMode.STANDARD)
        withTimeout(5_000L) { cancelDone.await() }
        assertEquals(NexusSearchEngine.SessionStatus.CANCELLED, NexusSearchEngine.sessionStatusFor("omega"))
        assertTrue(NexusSearchEngine.state.value.isCancelled)
        assertTrue(NexusSearchEngine.state.value.groups.isEmpty())
    }

    @Test
    fun staleCacheRefreshHandlesNonEmptyEmptyFailureNoCacheAndSharedTitle() = runBlocking {
        val oldNow = System.currentTimeMillis() - SmartSearchCache.DEFAULT_FRESH_TTL_MS - 5_000L
        val apiA = fakeApi("ProvA", "https://a.example")
        val apiB = fakeApi("ProvB", "https://b.example")
        val staleFive = (1..5).map { item("Stale $it", "ProvA", url = "https://a.example/s$it", year = 2020) }

        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.flushOverride = {}

        // 1) Stale 5 -> successful live 10 replaces stale entries.
        SmartSearchCache.put("ProvA", "stale", staleFive, nowMs = oldNow)
        NexusSearchEngine.searchProviderOverride = { _, _, _ ->
            (1..10).map { item("Fresh $it", "ProvA", url = "https://a.example/f$it", year = 2024) }
        }
        NexusSearchEngine.searchInternal("stale", listOf(apiA), false, false, Profiles.ContentMode.STANDARD)
        val s1 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "stale" && it.isComplete } }
        assertEquals(NexusSearchEngine.ProviderStatus.DONE, s1.providers["ProvA"]?.status)
        assertEquals(10, s1.providers["ProvA"]?.count)
        assertEquals(false, s1.providers["ProvA"]?.fromCache)
        assertEquals(10, s1.groups.size)
        assertTrue(s1.groups.all { it.primary.name.startsWith("Fresh ") })

        // 2) Stale 5 -> successful live 0 removes stale entries (DONE, 0 items in grid).
        SmartSearchCache.put("ProvA", "stale2", staleFive, nowMs = oldNow)
        NexusSearchEngine.searchProviderOverride = { _, _, _ -> emptyList() }
        NexusSearchEngine.searchInternal("stale2", listOf(apiA), false, false, Profiles.ContentMode.STANDARD)
        val s2 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "stale2" && it.isComplete } }
        assertEquals(NexusSearchEngine.ProviderStatus.DONE, s2.providers["ProvA"]?.status)
        assertEquals(0, s2.providers["ProvA"]?.count)
        assertEquals(false, s2.providers["ProvA"]?.fromCache)
        assertTrue(s2.groups.isEmpty())

        // 3) Stale 5 -> failed live refresh preserves STALE status & 5 items.
        SmartSearchCache.put("ProvA", "stale3", staleFive, nowMs = oldNow)
        NexusSearchEngine.searchProviderOverride = { _, _, _ -> throw IOException("Network down") }
        NexusSearchEngine.searchInternal("stale3", listOf(apiA), false, false, Profiles.ContentMode.STANDARD)
        val s3 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "stale3" && it.isComplete } }
        assertEquals(NexusSearchEngine.ProviderStatus.STALE, s3.providers["ProvA"]?.status)
        assertEquals(5, s3.providers["ProvA"]?.count)
        assertEquals(true, s3.providers["ProvA"]?.fromCache)
        assertEquals(5, s3.groups.size)

        // 4) No cache -> failed live refresh reports FAILED (0).
        NexusSearchEngine.searchInternal("nocache", listOf(apiA), false, false, Profiles.ContentMode.STANDARD)
        val s4 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "nocache" && it.isComplete } }
        assertEquals(NexusSearchEngine.ProviderStatus.FAILED, s4.providers["ProvA"]?.status)
        assertEquals(0, s4.providers["ProvA"]?.count)
        assertTrue(s4.groups.isEmpty())

        // 5) Shared movie across two providers: ProvA stale -> empty must NOT remove ProvB's variant.
        SmartSearchCache.put("ProvA", "dune", listOf(item("Dune", "ProvA", url = "https://a.example/dune", year = 2021)), nowMs = oldNow)
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            if (api.name == "ProvA") emptyList()
            else listOf(item("Dune", "ProvB", url = "https://b.example/dune", year = 2021))
        }
        NexusSearchEngine.searchInternal("dune", listOf(apiA, apiB), false, false, Profiles.ContentMode.STANDARD)
        val s5 = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "dune" && it.isComplete && it.providers.size == 2 } }
        assertEquals(NexusSearchEngine.ProviderStatus.DONE, s5.providers["ProvA"]?.status)
        assertEquals(0, s5.providers["ProvA"]?.count)
        assertEquals(NexusSearchEngine.ProviderStatus.DONE, s5.providers["ProvB"]?.status)
        assertEquals(1, s5.providers["ProvB"]?.count)
        assertEquals(1, s5.groups.size)
        assertEquals(listOf("ProvB"), s5.groups.single().variants.map { it.api })
    }

    @Test
    fun duplicateProviderNamesInvalidateOnlyTargetedRuntimeProvider() = runBlocking {
        val api1 = fakeApi("Foo", "https://repoa.example").apply { sourcePlugin = "/plugins/a.cs3" }
        val api2 = fakeApi("Foo", "https://repob.example").apply { sourcePlugin = "/plugins/b.cs3" }
        val all = listOf(api1, api2)
        val ranks = mapOf(api1 to 1L, api2 to 2L)
        val labels = mapOf(api1 to "RepoA", api2 to "RepoB")
        ExtensionManager.uniqueNames(all, { it.name }, { ranks[it] ?: 99L }, { labels[it] })
            .forEach { (api, newName) -> api.name = newName }

        assertEquals("Foo", api1.name)
        assertEquals("Foo · RepoB", api2.name)

        NexusSearchEngine.initOverride = {}
        NexusSearchEngine.flushOverride = {}
        NexusSearchEngine.searchProviderOverride = { api, _, _ ->
            listOf(item("Shared Film", api.name, url = "${api.mainUrl}/film", year = 2023))
        }
        NexusSearchEngine.searchInternal("shared", all, false, false, Profiles.ContentMode.STANDARD)
        val loaded = withTimeout(5_000L) { NexusSearchEngine.state.first { it.query == "shared" && it.isComplete } }
        assertEquals(2, loaded.groups.single().sourceCount)

        // Disabling second renamed provider resolves exact runtime name "Foo · RepoB".
        val resolvedSecond = ExtensionManager.resolveRuntimeProviderNames("/plugins/b.cs3", "Foo", all)
        assertEquals(listOf("Foo · RepoB"), resolvedSecond)
        resolvedSecond.forEach { NexusSearchEngine.onProviderDisabled(it) }

        assertEquals(SmartSearchCache.Status.MISS, SmartSearchCache.lookup("Foo · RepoB", "shared").status)
        assertEquals(SmartSearchCache.Status.FRESH, SmartSearchCache.lookup("Foo", "shared").status)
        assertEquals(listOf("Foo"), NexusSearchEngine.state.value.groups.single().variants.map { it.api })

        // Disabling first provider resolves exact runtime name "Foo".
        val resolvedFirst = ExtensionManager.resolveRuntimeProviderNames("/plugins/a.cs3", "Foo", all)
        assertEquals(listOf("Foo"), resolvedFirst)
        resolvedFirst.forEach { NexusSearchEngine.onProviderDisabled(it) }
        assertEquals(SmartSearchCache.Status.MISS, SmartSearchCache.lookup("Foo", "shared").status)
        assertTrue(NexusSearchEngine.state.value.groups.isEmpty())
    }

    @Test
    fun disposeCancellationDecisionPreservesOnlyRotationAndVerifiedDetailRoute() {
        val detail = Screen.OnlineTitle.route
        val search = Screen.OnlineSearch.route
        val home = Screen.Home.route
        val extensions = Screen.Extensions.route

        // Normal Details push -> preserve session.
        assertFalse(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = false, currentDestinationRoute = detail))
        // Direct-play movie or NAV_GUARD rejection keeps route on Search -> cancel when genuinely leaving later.
        assertTrue(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = false, currentDestinationRoute = search))
        // Returning from Details and pressing Back to Home -> cancel.
        assertTrue(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = false, currentDestinationRoute = home))
        // Navigating to Extensions -> cancel.
        assertTrue(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = false, currentDestinationRoute = extensions))
        // Unknown/null route -> cancel safely.
        assertTrue(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = false, currentDestinationRoute = null))
        // Configuration change (rotation) while Search is active -> preserve.
        assertFalse(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = true, currentDestinationRoute = search))
        assertFalse(shouldCancelNexusSessionOnDispose(nexusOn = true, isChangingConfigurations = true, currentDestinationRoute = null))
        // NEXUS disabled -> never calls NEXUS cancel.
        assertFalse(shouldCancelNexusSessionOnDispose(nexusOn = false, isChangingConfigurations = false, currentDestinationRoute = home))
    }

    @Test
    fun benchmarkStreaming10_20_40ProvidersIncrementalVsFullRegroup() {
        for (providerCount in listOf(10, 20, 40)) {
            val perProvider = (0 until providerCount).map { p ->
                val api = "P$p"
                api to (0 until 20).map { t ->
                    val globalTitle = (p * 5 + t) % 80
                    item(
                        name = "Title $globalTitle (${2000 + (globalTitle % 24)}) [1080p]",
                        api = api,
                        url = "https://$api.example/item/$globalTitle",
                        type = if (globalTitle % 3 == 0) "TV series" else "Movie",
                        year = 2000 + (globalTitle % 24),
                    )
                }
            }

            // Full UnifiedSearchGrouper re-run on EVERY arriving provider (previous architecture).
            val accumulated = HashMap<String, List<OnlineItem>>()
            val order = perProvider.map { it.first }
            val tFullStart = System.nanoTime()
            for ((api, items) in perProvider) {
                accumulated[api] = items
                val ranked = SearchRanker.rank("title", accumulated, order)
                UnifiedSearchGrouper.group(ranked, sourceOrder = order, speedStats = { null })
            }
            val fullMs = (System.nanoTime() - tFullStart) / 1_000_000.0

            // IncrementalSearchAggregator ingesting ONLY each newly arrived provider (deferred sort + periodic snapshot).
            val agg = IncrementalSearchAggregator(speedStats = { null })
            agg.reset("title", sourceOrder = order)
            val tIncStart = System.nanoTime()
            for ((idx, pair) in perProvider.withIndex()) {
                agg.ingestProviderDeferred(pair.first, pair.second)
                if (idx == 0 || idx % 5 == 0 || idx == perProvider.lastIndex) {
                    agg.snapshot()
                }
            }
            val incMs = (System.nanoTime() - tIncStart) / 1_000_000.0

            println(
                "NEXUS_BENCH providers=$providerCount totalItems=${providerCount * 20} | " +
                    "FullRegroup=${"%.2f".format(fullMs)}ms | Incremental=${"%.2f".format(incMs)}ms | " +
                    "Speedup=${"%.2f".format(fullMs / incMs.coerceAtLeast(0.01))}x",
            )
            assertTrue("Incremental should finish cleanly", agg.snapshot().isNotEmpty())
        }
    }
}
