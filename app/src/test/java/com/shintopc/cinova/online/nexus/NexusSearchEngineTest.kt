/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.online.ExternalIds
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.SearchRanker
import com.shintopc.cinova.online.UnifiedSearchGrouper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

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
        ProviderPerformanceTracker.resetForTest()
        SmartSearchCache.clear()
        SearchAnalytics.reset()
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
        assertTrue(m!!.isQuarantined(t0 + 5_000L))
        assertEquals(ProviderPerformanceTracker.MIN_ADAPTIVE_TIMEOUT_MS, m!!.effectiveTimeoutMs(retry = false, nowMs = t0 + 5_000L))
        assertEquals(ProviderPerformanceTracker.MAX_ADAPTIVE_TIMEOUT_MS, m!!.effectiveTimeoutMs(retry = true, nowMs = t0 + 5_000L))
        // Cooldown expires -> no longer quarantined.
        assertFalse(m!!.isQuarantined(t0 + ProviderPerformanceTracker.QUARANTINE_COOLDOWN_MS + 10_000L))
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
