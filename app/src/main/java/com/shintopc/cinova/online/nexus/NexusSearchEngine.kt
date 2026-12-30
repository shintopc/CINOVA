/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import android.content.Context
import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.online.ExtensionSpeed
import com.shintopc.cinova.online.OnlineBookmarks
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineHistory
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.PinnedExtensions
import com.shintopc.cinova.online.SearchDiagnostics
import com.shintopc.cinova.online.UnifiedSearchMemory
import com.shintopc.cinova.online.UnifiedTitleGroup
import com.shintopc.cinova.online.toItem
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * CINOVA NEXUS — Central SearchCoordinator.
 *
 * Orchestrates three progressive stages:
 *  - Stage A (Instant Local-First): SmartSearchCache + memory search cache + Bookmarks + History +
 *    previews + previous-query prefix narrowing (keeps useful results on screen instead of blanking).
 *  - Stage B (Prioritized Live Search): Schedules pinned & fast providers first via [ProviderScheduler]
 *    with fair slow/quarantined slot caps, per-host concurrency limits, and adaptive timeouts.
 *  - Stage C (Background Discovery): Progressively completes remaining providers and feeds every
 *    answer into [IncrementalSearchAggregator] (zero repeated full-list normalization/parsing).
 */
object NexusSearchEngine {
    const val SHORT_QUERY_DEBOUNCE_MS = 550L
    const val NORMAL_QUERY_DEBOUNCE_MS = 280L
    /** Max providers run automatically per wave so 500+ provider installs stay fast, cool, and low-memory. */
    const val DEFAULT_WAVE_LIMIT = 60
    /** Tail timeout cap for non-pinned providers on the automatic first wave (Retry keeps full 25 s). */
    const val WAVE1_NON_PINNED_MAX_TIMEOUT_MS = 6_000L
    private const val PUBLISH_GAP_MS = 180L

    enum class ProviderStatus { QUEUED, SEARCHING, DONE, FAILED }

    data class ProviderEntry(
        val name: String,
        val tier: ProviderScheduler.Tier,
        val status: ProviderStatus,
        val count: Int = 0,
        val error: String? = null,
        val fromCache: Boolean = false,
    )

    data class State(
        val query: String = "",
        val groups: List<UnifiedTitleGroup> = emptyList(),
        val providers: Map<String, ProviderEntry> = emptyMap(),
        val localCount: Int = 0,
        val searchingCount: Int = 0,
        val totalProviders: Int = 0,
        val remainingProviders: Int = 0,
        val isComplete: Boolean = true,
    )

    /** Pure Wave 1 tail-timeout cap: caps non-pinned Wave 1 non-retry calls at [WAVE1_NON_PINNED_MAX_TIMEOUT_MS]. */
    fun effectiveWaveTimeoutMs(
        baseTimeoutMs: Long,
        isFirstWave: Boolean,
        retry: Boolean,
        tier: ProviderScheduler.Tier,
    ): Long = if (!retry && isFirstWave && tier != ProviderScheduler.Tier.PINNED_HEALTHY) {
        minOf(baseTimeoutMs, WAVE1_NON_PINNED_MAX_TIMEOUT_MS)
    } else {
        baseTimeoutMs
    }

    /** Pure adaptive debounce helper (0 ms on explicit IME submit; avoids spamming short prefixes). */
    fun adaptiveDebounceMs(rawQuery: String, explicitSubmit: Boolean): Long {
        if (explicitSubmit) return 0L
        val len = SmartSearchCache.normalizeQuery(rawQuery).length
        return when {
            len < 2 -> -1L // local-only; do not hit providers
            len <= 3 -> SHORT_QUERY_DEBOUNCE_MS
            else -> NORMAL_QUERY_DEBOUNCE_MS
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val aggregator = IncrementalSearchAggregator()
    private val querySeq = AtomicLong(0L)
    private var activeJob: Job? = null

    private data class WaveContext(
        val qid: Long,
        val analyticsId: Long,
        val query: String,
        val app: Context,
        val adultOn: Boolean,
        val adultPrivate: Boolean,
        val contentMode: Profiles.ContentMode,
        val retry: Boolean,
        val scheduledAll: List<ProviderScheduler.ScheduledProvider>,
        var nextWaveOffset: Int = 0,
    )

    @Volatile private var activeWaveCtx: WaveContext? = null

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Launches the next wave of [DEFAULT_WAVE_LIMIT] remaining providers without clearing current results. */
    fun searchMoreProviders() {
        val w = activeWaveCtx ?: return
        if (w.qid != querySeq.get()) return
        if (w.nextWaveOffset >= w.scheduledAll.size) return
        if (activeJob?.isActive == true) return
        activeJob = scope.launch { runWave(w, isFirstWave = false) }
    }

    /** Starts a new NEXUS search session, cancelling any obsolete in-flight session cleanly. */
    fun search(
        context: Context,
        rawQuery: String,
        apis: List<MainAPI>,
        adultOn: Boolean,
        adultPrivate: Boolean,
        contentMode: Profiles.ContentMode,
        retry: Boolean = false,
    ) {
        val q = SmartSearchCache.normalizeQuery(rawQuery)
        val app = context.applicationContext
        val qid = querySeq.incrementAndGet()
        activeJob?.cancel()

        if (q.isEmpty()) {
            aggregator.reset("")
            _state.value = State()
            return
        }

        // Preserve previous groups for instant prefix narrowing ("bat" -> "batman") before resetting.
        val prevState = _state.value
        val previousPrefixGroups = if (prevState.query.isNotEmpty() && q.startsWith(prevState.query)) {
            prevState.groups.filter { it.primary.name.contains(q, ignoreCase = true) }
        } else {
            emptyList()
        }

        activeJob = scope.launch {
            ProviderPerformanceTracker.init(app)
            PinnedExtensions.init(app)
            val analyticsId = SearchAnalytics.beginQuery()
            val pins = PinnedExtensions.pins.value
            val order = apis.map { it.name }

            aggregator.reset(q, sourceOrder = order, pinnedNames = pins)

            // ── Stage A: Instant Local-First Results (zero disk I/O) ─────────────────────────────
            val localByApi = HashMap<String, MutableList<OnlineItem>>()
            fun addLocal(item: OnlineItem) {
                if (!AdultContent.allowItem(item.api, item.name, item.type, feed = false, adultOn = adultOn, adultPrivate = adultPrivate, mode = contentMode)) return
                localByApi.getOrPut(item.api) { ArrayList(2) }.add(item)
            }
            SmartSearchCache.searchLocal(q, limit = 80).forEach(::addLocal)
            OnlineBookmarks.items.value
                .filter { it.name.contains(q, ignoreCase = true) }
                .take(15)
                .forEach { addLocal(it.toItem()) }
            OnlineHistory.entries.value
                .filter { it.name.contains(q, ignoreCase = true) }
                .take(15)
                .forEach { addLocal(it.toItem()) }
            OnlineRepository.previews.values
                .filter { it.name.contains(q, ignoreCase = true) }
                .take(40)
                .forEach(::addLocal)
            for (g in previousPrefixGroups) {
                for (v in g.variants) addLocal(v)
            }
            for (api in apis) {
                OnlineRepository.cachedSearchMemoryOnly(api, q)?.forEach(::addLocal)
            }

            if (querySeq.get() != qid) return@launch

            var localCount = 0
            if (localByApi.isNotEmpty()) {
                for ((apiName, items) in localByApi) {
                    val (groups, stats) = aggregator.ingestProvider(apiName, items)
                    SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                    localCount += items.size
                    if (groups.isNotEmpty()) {
                        SearchAnalytics.markFirstLocal(analyticsId)
                        SearchAnalytics.markFirstGrouped(analyticsId)
                        UnifiedSearchMemory.put(groups)
                        _state.value = State(
                            query = q,
                            groups = groups,
                            providers = emptyMap(),
                            localCount = localCount,
                            searchingCount = apis.size,
                            totalProviders = apis.size,
                            isComplete = false,
                        )
                    }
                }
            }

            if (apis.isEmpty() || q.length < 2) {
                SearchAnalytics.markQueryComplete(analyticsId)
                _state.value = _state.value.copy(searchingCount = 0, totalProviders = apis.size, isComplete = true)
                return@launch
            }

            // ── Stage B & C: Scheduler-Prioritized Wave Search (capped at DEFAULT_WAVE_LIMIT) ────
            val scheduledAll = ProviderScheduler.schedule(apis, pins)
            val wCtx = WaveContext(
                qid = qid,
                analyticsId = analyticsId,
                query = q,
                app = app,
                adultOn = adultOn,
                adultPrivate = adultPrivate,
                contentMode = contentMode,
                retry = retry,
                scheduledAll = scheduledAll,
                nextWaveOffset = 0,
            )
            activeWaveCtx = wCtx
            runWave(wCtx, isFirstWave = true)
        }
    }

    private suspend fun runWave(w: WaveContext, isFirstWave: Boolean) {
        val qid = w.qid
        val analyticsId = w.analyticsId
        val q = w.query
        val startOffset = w.nextWaveOffset
        val endOffset = (startOffset + DEFAULT_WAVE_LIMIT).coerceAtMost(w.scheduledAll.size)
        if (startOffset >= endOffset) return
        w.nextWaveOffset = endOffset
        val waveProviders = w.scheduledAll.subList(startOffset, endOffset)
        val remainingAfterWave = (w.scheduledAll.size - endOffset).coerceAtLeast(0)

        val mutex = Mutex()
        val pending = waveProviders.toMutableList()
        val runningByHost = HashMap<String, Int>()
        var runningTotal = 0
        var runningSlow = 0
        var doneInWave = 0
        val baseCompleted = startOffset
        val providerStates = LinkedHashMap<String, ProviderEntry>(if (isFirstWave) waveProviders.size else _state.value.providers.size + waveProviders.size)
        if (!isFirstWave) providerStates.putAll(_state.value.providers)
        waveProviders.forEach { sp ->
            providerStates[sp.api.name] = ProviderEntry(sp.api.name, sp.tier, ProviderStatus.QUEUED)
        }

        var lastPublishMs = 0L
        var publishedFirstLive = !isFirstWave
        var dirtyPublish = false
        val localCount = _state.value.localCount

        fun publishNow(complete: Boolean = false) {
            val groups = aggregator.snapshot()
            if (groups.isNotEmpty()) SearchAnalytics.markFirstGrouped(analyticsId)
            UnifiedSearchMemory.put(groups)
            lastPublishMs = System.currentTimeMillis()
            dirtyPublish = false
            _state.value = State(
                query = q,
                groups = groups,
                providers = LinkedHashMap(providerStates),
                localCount = localCount,
                searchingCount = (waveProviders.size - doneInWave).coerceAtLeast(0),
                totalProviders = endOffset,
                remainingProviders = remainingAfterWave,
                isComplete = complete,
            )
        }

        publishNow(complete = false)
        SearchAnalytics.updateProgress(analyticsId, completed = baseCompleted, total = endOffset)

        val ticker = scope.launch {
            while (querySeq.get() == qid) {
                kotlinx.coroutines.delay(PUBLISH_GAP_MS)
                mutex.withLock {
                    if (dirtyPublish && querySeq.get() == qid) publishNow(complete = false)
                }
            }
        }

        try {
            kotlinx.coroutines.coroutineScope {
                while (querySeq.get() == qid) {
                    val nextSp: ProviderScheduler.ScheduledProvider? = mutex.withLock {
                        val budget = ProviderScheduler.budget()
                        if (runningTotal >= budget.totalSlots) return@withLock null
                        val idx = ProviderScheduler.pickNextIndex(pending, runningSlow, runningByHost, budget)
                        if (idx < 0) return@withLock null
                        val picked = pending.removeAt(idx)
                        runningTotal++
                        if (picked.tier == ProviderScheduler.Tier.SLOW_OR_QUARANTINED) runningSlow++
                        runningByHost[picked.host] = (runningByHost[picked.host] ?: 0) + 1
                        providerStates[picked.api.name] = ProviderEntry(picked.api.name, picked.tier, ProviderStatus.SEARCHING)
                        picked
                    }

                    if (nextSp == null) {
                        val finished = mutex.withLock { pending.isEmpty() && runningTotal == 0 }
                        if (finished) break
                        kotlinx.coroutines.delay(25L)
                        continue
                    }

                    launch(Dispatchers.IO) {
                        val api = nextSp.api
                        val startMs = System.currentTimeMillis()
                        var fromCache = false
                        var resultItems: List<OnlineItem> = emptyList()
                        var errorMsg: String? = null
                        var timedOut = false
                        var shouldFetchLive = true

                        try {
                            if (!w.retry) {
                                val cached = SmartSearchCache.lookup(api.name, q)
                                when (cached.status) {
                                    SmartSearchCache.Status.FRESH -> {
                                        SearchAnalytics.recordCacheHit(stale = false)
                                        resultItems = cached.items
                                        fromCache = true
                                        shouldFetchLive = false
                                    }
                                    SmartSearchCache.Status.STALE -> {
                                        SearchAnalytics.recordCacheHit(stale = true)
                                        val filteredStale = cached.items.filter {
                                            AdultContent.allowItem(api.name, it.name, it.type, feed = false, adultOn = w.adultOn, adultPrivate = w.adultPrivate, mode = w.contentMode)
                                        }
                                        val stats = aggregator.ingestProviderDeferred(api.name, filteredStale)
                                        SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                                        mutex.withLock { if (querySeq.get() == qid) dirtyPublish = true }
                                    }
                                    SmartSearchCache.Status.MISS -> {
                                        val shared = OnlineRepository.cachedSearch(api, q)
                                        if (shared != null) {
                                            SmartSearchCache.put(api.name, q, shared)
                                            SearchAnalytics.recordCacheHit(stale = false)
                                            resultItems = shared
                                            fromCache = true
                                            shouldFetchLive = false
                                        } else {
                                            SearchAnalytics.recordCacheMiss()
                                        }
                                    }
                                }
                            } else {
                                SearchAnalytics.recordCacheMiss()
                            }

                            if (shouldFetchLive && querySeq.get() == qid) {
                                val baseTimeoutMs = ProviderPerformanceTracker.get(api.name)
                                    ?.effectiveTimeoutMs(w.retry)
                                    ?: ProviderPerformanceTracker.MAX_ADAPTIVE_TIMEOUT_MS
                                val timeoutMs = effectiveWaveTimeoutMs(
                                    baseTimeoutMs = baseTimeoutMs,
                                    isFirstWave = isFirstWave,
                                    retry = w.retry,
                                    tier = nextSp.tier,
                                )
                                resultItems = OnlineRepository.searchItemsDirect(api, q, timeoutMs)
                                SmartSearchCache.put(api.name, q, resultItems)
                            }
                        } catch (c: CancellationException) {
                            if (c is TimeoutCancellationException) {
                                timedOut = true
                                errorMsg = "Timed out"
                            } else {
                                throw c
                            }
                        } catch (t: Throwable) {
                            errorMsg = OnlineErrors.friendly(t)
                        } finally {
                            val durMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                            if (querySeq.get() == qid) {
                                val filtered = resultItems.filter {
                                    AdultContent.allowItem(api.name, it.name, it.type, feed = false, adultOn = w.adultOn, adultPrivate = w.adultPrivate, mode = w.contentMode)
                                }
                                if (!fromCache) {
                                    val ok = errorMsg == null
                                    ProviderPerformanceTracker.record(api.name, durMs, ok = ok, timedOut = timedOut, resultCount = filtered.size)
                                    ExtensionSpeed.record("search|${api.name}", durMs, ok = ok)
                                    SearchDiagnostics.record(api, startMs, resultCount = filtered.size, timedOut = timedOut, error = errorMsg, cacheHit = false)
                                } else {
                                    SearchDiagnostics.record(api, startMs, resultCount = filtered.size, cacheHit = true)
                                }

                                if (errorMsg == null && filtered.isNotEmpty()) {
                                    val stats = aggregator.ingestProviderDeferred(api.name, filtered)
                                    SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                                }

                                SearchAnalytics.markProviderFinished(analyticsId, api.name, durMs, fromCache = fromCache, hasItems = filtered.isNotEmpty())

                                mutex.withLock {
                                    runningTotal = (runningTotal - 1).coerceAtLeast(0)
                                    if (nextSp.tier == ProviderScheduler.Tier.SLOW_OR_QUARANTINED) {
                                        runningSlow = (runningSlow - 1).coerceAtLeast(0)
                                    }
                                    val hCount = (runningByHost[nextSp.host] ?: 1) - 1
                                    if (hCount <= 0) runningByHost.remove(nextSp.host) else runningByHost[nextSp.host] = hCount
                                    doneInWave++
                                    SearchAnalytics.updateProgress(analyticsId, completed = baseCompleted + doneInWave, total = endOffset)
                                    providerStates[api.name] = ProviderEntry(
                                        name = api.name,
                                        tier = nextSp.tier,
                                        status = if (errorMsg == null) ProviderStatus.DONE else ProviderStatus.FAILED,
                                        count = filtered.size,
                                        error = errorMsg,
                                        fromCache = fromCache,
                                    )
                                    if (querySeq.get() == qid) {
                                        val isWaveDone = doneInWave >= waveProviders.size
                                        val shouldPublishNow = isWaveDone ||
                                            (!publishedFirstLive && filtered.isNotEmpty()) ||
                                            (System.currentTimeMillis() - lastPublishMs >= PUBLISH_GAP_MS)
                                        if (shouldPublishNow) {
                                            if (filtered.isNotEmpty()) publishedFirstLive = true
                                            publishNow(complete = isWaveDone)
                                        } else {
                                            dirtyPublish = true
                                        }
                                    }
                                }
                            } else {
                                mutex.withLock {
                                    runningTotal = (runningTotal - 1).coerceAtLeast(0)
                                    if (nextSp.tier == ProviderScheduler.Tier.SLOW_OR_QUARANTINED) {
                                        runningSlow = (runningSlow - 1).coerceAtLeast(0)
                                    }
                                    val hCount = (runningByHost[nextSp.host] ?: 1) - 1
                                    if (hCount <= 0) runningByHost.remove(nextSp.host) else runningByHost[nextSp.host] = hCount
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            ticker.cancel()
        }

        if (querySeq.get() == qid) {
            SearchAnalytics.markQueryComplete(analyticsId)
            withContext(Dispatchers.IO) {
                ProviderPerformanceTracker.flushNow()
                ExtensionSpeed.flushNow()
            }
            mutex.withLock {
                publishNow(complete = true)
            }
        }
    }

    /** Cancels any active search and flushes dirty performance stats off the main thread. */
    fun cancel() {
        querySeq.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        scope.launch(Dispatchers.IO) {
            ProviderPerformanceTracker.flushNow()
            ExtensionSpeed.flushNow()
        }
    }

    /** Invalidates caches for a disabled or removed provider. */
    fun onProviderDisabled(apiName: String) {
        SmartSearchCache.invalidateProvider(apiName)
        val updated = aggregator.removeProvider(apiName)
        _state.value = _state.value.copy(groups = updated)
    }
}
