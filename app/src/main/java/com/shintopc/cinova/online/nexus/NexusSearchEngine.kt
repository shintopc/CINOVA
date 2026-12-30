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
import kotlinx.coroutines.CoroutineStart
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

    enum class ProviderStatus { QUEUED, SEARCHING, DONE, STALE, FAILED }

    enum class SessionStatus { IDLE, ACTIVE, COMPLETED, CANCELLED }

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
        val isCancelled: Boolean = false,
        val canLoadMore: Boolean = false,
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

    /** Pure retry-isolation helper: only treats the query matching [retryQuery] as a retry. */
    fun shouldRetryQuery(retryQuery: String?, currentQuery: String): Boolean =
        !retryQuery.isNullOrBlank() && retryQuery == currentQuery

    /** Pure stale-cache status resolution after a refresh attempt completes or fails. */
    fun resolveProviderOutcome(
        errorMsg: String?,
        liveCount: Int,
        staleCount: Int,
        fromFreshCache: Boolean,
    ): Triple<ProviderStatus, Int, Boolean> = when {
        errorMsg == null -> Triple(ProviderStatus.DONE, liveCount, fromFreshCache)
        staleCount > 0 -> Triple(ProviderStatus.STALE, staleCount, true)
        else -> Triple(ProviderStatus.FAILED, 0, false)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val aggregator = IncrementalSearchAggregator()
    private val querySeq = AtomicLong(0L)
    private val controlLock = Any()
    private var activeJob: Job? = null
    private var sessionStatus: SessionStatus = SessionStatus.IDLE
    private var sessionQuery: String = ""

    // Internal test seams (all null in production; never change production behavior).
    @Volatile internal var scopeOverride: CoroutineScope? = null
    @Volatile internal var initOverride: (suspend () -> Unit)? = null
    @Volatile internal var searchProviderOverride: (suspend (MainAPI, String, Long) -> List<OnlineItem>)? = null
    @Volatile internal var flushOverride: (suspend () -> Unit)? = null
    @Volatile internal var beforeFinalizeHook: (suspend (qid: Long, waveGen: Long) -> Unit)? = null
    @Volatile internal var beforeLaunchRegisterHook: ((qid: Long) -> Unit)? = null

    private fun engineScope(): CoroutineScope = scopeOverride ?: scope

    private data class WaveContext(
        val qid: Long,
        val analyticsId: Long,
        val query: String,
        val adultOn: Boolean,
        val adultPrivate: Boolean,
        val contentMode: Profiles.ContentMode,
        val retry: Boolean,
        val scheduledAll: List<ProviderScheduler.ScheduledProvider>,
        var nextWaveOffset: Int = 0,
        var waveRunning: Boolean = false,
        var waveGen: Long = 0L,
        var localCount: Int = 0,
    )

    @Volatile private var activeWaveCtx: WaveContext? = null

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Reports the lifecycle status of the current engine session relative to [rawQuery]. */
    fun sessionStatusFor(rawQuery: String): SessionStatus {
        val q = SmartSearchCache.normalizeQuery(rawQuery)
        if (q.isEmpty()) return SessionStatus.IDLE
        return synchronized(controlLock) {
            val s = _state.value
            if (sessionStatus == SessionStatus.CANCELLED) {
                return@synchronized if (sessionQuery == q) SessionStatus.CANCELLED else SessionStatus.IDLE
            }
            if (s.query != q || sessionQuery != q) return@synchronized SessionStatus.IDLE
            when (sessionStatus) {
                SessionStatus.CANCELLED -> SessionStatus.CANCELLED
                SessionStatus.ACTIVE -> if (!s.isCancelled && (activeWaveCtx?.query == q || s.searchingCount > 0 || !s.isComplete)) {
                    SessionStatus.ACTIVE
                } else {
                    SessionStatus.IDLE
                }
                SessionStatus.COMPLETED -> if (!s.isCancelled && (s.providers.isNotEmpty() || s.groups.isNotEmpty())) {
                    SessionStatus.COMPLETED
                } else {
                    SessionStatus.IDLE
                }
                SessionStatus.IDLE -> SessionStatus.IDLE
            }
        }
    }

    /** True only when the engine holds a valid active or completed (non-cancelled) session for [rawQuery]. */
    fun hasSessionFor(rawQuery: String): Boolean {
        val st = sessionStatusFor(rawQuery)
        return st == SessionStatus.ACTIVE || st == SessionStatus.COMPLETED
    }

    /** True when a valid non-cancelled wave context has remaining providers and no wave is currently active. */
    fun canSearchMoreProviders(): Boolean = synchronized(controlLock) {
        val w = activeWaveCtx ?: return@synchronized false
        sessionStatus != SessionStatus.CANCELLED &&
            w.qid == querySeq.get() &&
            !w.waveRunning &&
            w.nextWaveOffset < w.scheduledAll.size
    }

    /**
     * Atomically reserves and launches the next wave of [DEFAULT_WAVE_LIMIT] remaining providers.
     * Serialized under a single [controlLock] block with [CoroutineStart.LAZY] so rapid double-taps
     * can never launch overlapping waves, skip providers, or race with cancellation.
     */
    fun searchMoreProviders(): Boolean = synchronized(controlLock) {
        val w = activeWaveCtx ?: return@synchronized false
        if (sessionStatus == SessionStatus.CANCELLED) return@synchronized false
        if (w.qid != querySeq.get()) return@synchronized false
        if (w.waveRunning) return@synchronized false
        if (w.nextWaveOffset >= w.scheduledAll.size) return@synchronized false
        val start = w.nextWaveOffset
        val end = (start + DEFAULT_WAVE_LIMIT).coerceAtMost(w.scheduledAll.size)
        if (start >= end) return@synchronized false
        w.nextWaveOffset = end
        w.waveRunning = true
        val waveGen = ++w.waveGen
        sessionStatus = SessionStatus.ACTIVE
        val job = engineScope().launch(start = CoroutineStart.LAZY) {
            runWave(w, waveGen = waveGen, isFirstWave = false, startOffset = start, endOffset = end)
        }
        activeJob = job
        job.start()
        true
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
        val app = context.applicationContext
        searchInternal(
            rawQuery = rawQuery,
            apis = apis,
            adultOn = adultOn,
            adultPrivate = adultPrivate,
            contentMode = contentMode,
            retry = retry,
            initBlock = {
                ProviderPerformanceTracker.init(app)
                PinnedExtensions.init(app)
            },
        )
    }

    internal fun searchInternal(
        rawQuery: String,
        apis: List<MainAPI>,
        adultOn: Boolean,
        adultPrivate: Boolean,
        contentMode: Profiles.ContentMode,
        retry: Boolean = false,
        initBlock: suspend () -> Unit = {},
    ) {
        val q = SmartSearchCache.normalizeQuery(rawQuery)
        synchronized(controlLock) {
            val qid = querySeq.incrementAndGet()
            aggregator.advanceQid(qid)
            activeJob?.cancel()
            activeJob = null
            activeWaveCtx = null
            val prevState = _state.value

            if (q.isEmpty()) {
                sessionStatus = SessionStatus.IDLE
                sessionQuery = ""
                aggregator.resetForQid(qid, "")
                _state.value = State()
                return
            }

            sessionStatus = SessionStatus.ACTIVE
            sessionQuery = q

            // Preserve previous groups for instant prefix narrowing ("bat" -> "batman"), never on Retry.
            val previousPrefixGroups = if (!retry && prevState.query.isNotEmpty() && q != prevState.query && q.startsWith(prevState.query)) {
                prevState.groups.filter { it.primary.name.contains(q, ignoreCase = true) }
            } else {
                emptyList()
            }

            beforeLaunchRegisterHook?.invoke(qid)
            val job = engineScope().launch(start = CoroutineStart.LAZY) {
                (initOverride ?: initBlock).invoke()
                if (querySeq.get() != qid) return@launch
                val analyticsId = SearchAnalytics.beginQuery()
                val pins = PinnedExtensions.pins.value
                val order = apis.map { it.name }

                if (!aggregator.resetForQid(qid, q, sourceOrder = order, pinnedNames = pins)) return@launch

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

                val firstWaveCount = minOf(apis.size, DEFAULT_WAVE_LIMIT)
                val remainingCount = (apis.size - firstWaveCount).coerceAtLeast(0)
                var localCount = 0
                if (localByApi.isNotEmpty()) {
                    var publishedLocal = false
                    for ((apiName, items) in localByApi) {
                        val (groups, stats) = aggregator.ingestProviderForQid(apiName, items, qid) ?: return@launch
                        SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                        localCount += items.size
                        if (groups.isNotEmpty() && querySeq.get() == qid) {
                            SearchAnalytics.markFirstLocal(analyticsId)
                            SearchAnalytics.markFirstGrouped(analyticsId)
                            UnifiedSearchMemory.put(groups)
                            _state.value = State(
                                query = q,
                                groups = groups,
                                providers = emptyMap(),
                                localCount = localCount,
                                searchingCount = firstWaveCount,
                                totalProviders = firstWaveCount,
                                remainingProviders = remainingCount,
                                isComplete = false,
                                isCancelled = false,
                                canLoadMore = false,
                            )
                            publishedLocal = true
                        }
                    }
                    if (!publishedLocal && querySeq.get() == qid) {
                        _state.value = State(
                            query = q,
                            groups = emptyList(),
                            providers = emptyMap(),
                            localCount = localCount,
                            searchingCount = firstWaveCount,
                            totalProviders = firstWaveCount,
                            remainingProviders = remainingCount,
                            isComplete = false,
                            isCancelled = false,
                            canLoadMore = false,
                        )
                    }
                } else {
                    // Explicitly clear any previous query's localCount and groups when Stage A is empty.
                    if (querySeq.get() == qid) {
                        _state.value = State(
                            query = q,
                            groups = emptyList(),
                            providers = emptyMap(),
                            localCount = 0,
                            searchingCount = firstWaveCount,
                            totalProviders = firstWaveCount,
                            remainingProviders = remainingCount,
                            isComplete = false,
                            isCancelled = false,
                            canLoadMore = false,
                        )
                    }
                }

                if (querySeq.get() != qid) return@launch

                if (apis.isEmpty() || q.length < 2) {
                    SearchAnalytics.markQueryComplete(analyticsId)
                    synchronized(controlLock) {
                        if (querySeq.get() != qid) return@launch
                        sessionStatus = SessionStatus.COMPLETED
                        _state.value = _state.value.copy(
                            query = q,
                            localCount = localCount,
                            searchingCount = 0,
                            totalProviders = apis.size,
                            remainingProviders = 0,
                            isComplete = true,
                            isCancelled = false,
                            canLoadMore = false,
                        )
                    }
                    return@launch
                }

                // ── Stage B & C: Scheduler-Prioritized Wave Search (capped at DEFAULT_WAVE_LIMIT) ────
                val scheduledAll = ProviderScheduler.schedule(apis, pins)
                val endOffset = minOf(DEFAULT_WAVE_LIMIT, scheduledAll.size)
                val wCtx = WaveContext(
                    qid = qid,
                    analyticsId = analyticsId,
                    query = q,
                    adultOn = adultOn,
                    adultPrivate = adultPrivate,
                    contentMode = contentMode,
                    retry = retry,
                    scheduledAll = scheduledAll,
                    nextWaveOffset = endOffset,
                    waveRunning = true,
                    waveGen = 1L,
                    localCount = localCount,
                )
                val shouldRun = synchronized(controlLock) {
                    if (querySeq.get() != qid || sessionStatus == SessionStatus.CANCELLED) false else {
                        activeWaveCtx = wCtx
                        true
                    }
                }
                if (!shouldRun) return@launch
                runWave(wCtx, waveGen = 1L, isFirstWave = true, startOffset = 0, endOffset = endOffset)
            }
            activeJob = job
            job.start()
        }
    }

    private suspend fun runWave(
        w: WaveContext,
        waveGen: Long,
        isFirstWave: Boolean,
        startOffset: Int,
        endOffset: Int,
    ) {
        val qid = w.qid
        val analyticsId = w.analyticsId
        val q = w.query
        fun isCurrentWave(): Boolean = synchronized(controlLock) {
            querySeq.get() == qid &&
                activeWaveCtx === w &&
                w.waveGen == waveGen &&
                sessionStatus != SessionStatus.CANCELLED
        }

        if (startOffset >= endOffset || !isCurrentWave()) {
            synchronized(controlLock) {
                if (w.waveGen == waveGen) w.waveRunning = false
            }
            return
        }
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
        val localCount = w.localCount

        fun publishNow(complete: Boolean = false) {
            if (!isCurrentWave()) return
            val groups = aggregator.snapshotForQid(qid) ?: return
            if (groups.isNotEmpty()) SearchAnalytics.markFirstGrouped(analyticsId)
            UnifiedSearchMemory.put(groups)
            lastPublishMs = System.currentTimeMillis()
            dirtyPublish = false
            val canMore = complete && remainingAfterWave > 0 && isCurrentWave()
            _state.value = State(
                query = q,
                groups = groups,
                providers = LinkedHashMap(providerStates),
                localCount = localCount,
                searchingCount = (waveProviders.size - doneInWave).coerceAtLeast(0),
                totalProviders = endOffset,
                remainingProviders = remainingAfterWave,
                isComplete = complete,
                isCancelled = false,
                canLoadMore = canMore,
            )
        }

        publishNow(complete = false)
        SearchAnalytics.updateProgress(analyticsId, completed = baseCompleted, total = endOffset)

        val ticker = engineScope().launch {
            while (isCurrentWave()) {
                kotlinx.coroutines.delay(PUBLISH_GAP_MS)
                mutex.withLock {
                    if (dirtyPublish && isCurrentWave()) publishNow(complete = false)
                }
            }
        }

        try {
            try {
                kotlinx.coroutines.coroutineScope {
                    while (isCurrentWave()) {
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
                            var staleCount = 0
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
                                            staleCount = filteredStale.size
                                            val stats = aggregator.ingestProviderDeferredForQid(api.name, filteredStale, qid)
                                            if (stats != null) {
                                                SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                                                mutex.withLock { if (isCurrentWave()) dirtyPublish = true }
                                            }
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

                                if (shouldFetchLive && isCurrentWave()) {
                                    val baseTimeoutMs = ProviderPerformanceTracker.get(api.name)
                                        ?.effectiveTimeoutMs(w.retry)
                                        ?: ProviderPerformanceTracker.MAX_ADAPTIVE_TIMEOUT_MS
                                    val timeoutMs = effectiveWaveTimeoutMs(
                                        baseTimeoutMs = baseTimeoutMs,
                                        isFirstWave = isFirstWave,
                                        retry = w.retry,
                                        tier = nextSp.tier,
                                    )
                                    val override = searchProviderOverride
                                    resultItems = if (override != null) {
                                        override(api, q, timeoutMs)
                                    } else {
                                        OnlineRepository.searchItemsDirect(api, q, timeoutMs)
                                    }
                                    if (isCurrentWave()) {
                                        SmartSearchCache.put(api.name, q, resultItems)
                                    }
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
                                if (isCurrentWave()) {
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

                                    // P1-4: On successful live refresh, always replace/remove stale entries (even if empty).
                                    if (errorMsg == null && (filtered.isNotEmpty() || staleCount > 0)) {
                                        if (filtered.isEmpty()) {
                                            aggregator.removeProviderForQid(api.name, qid)
                                        } else {
                                            val stats = aggregator.ingestProviderDeferredForQid(api.name, filtered, qid)
                                            if (stats != null) {
                                                SearchAnalytics.recordAggregation(stats.groupingMs, stats.rankingMs, stats.parsedNew, stats.reusedCached, if (stats.skippedUnchanged) 1 else 0)
                                            }
                                        }
                                    }

                                    SearchAnalytics.markProviderFinished(analyticsId, api.name, durMs, fromCache = fromCache, hasItems = filtered.isNotEmpty())
                                    val (entryStatus, entryCount, entryFromCache) = resolveProviderOutcome(
                                        errorMsg = errorMsg,
                                        liveCount = filtered.size,
                                        staleCount = staleCount,
                                        fromFreshCache = fromCache,
                                    )

                                    withContext(kotlinx.coroutines.NonCancellable) {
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
                                                status = entryStatus,
                                                count = entryCount,
                                                error = errorMsg,
                                                fromCache = entryFromCache,
                                            )
                                            if (isCurrentWave()) {
                                                val isWaveDone = doneInWave >= waveProviders.size
                                                val shouldPublishNow = isWaveDone ||
                                                    (!publishedFirstLive && (filtered.isNotEmpty() || staleCount > 0)) ||
                                                    (System.currentTimeMillis() - lastPublishMs >= PUBLISH_GAP_MS)
                                                if (shouldPublishNow) {
                                                    if (filtered.isNotEmpty() || staleCount > 0) publishedFirstLive = true
                                                    // Keep isComplete = false until finalization flush completes.
                                                    publishNow(complete = false)
                                                } else {
                                                    dirtyPublish = true
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    withContext(kotlinx.coroutines.NonCancellable) {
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
                }
            } finally {
                ticker.cancel()
            }

            // P1-1: Wave remains logically active (w.waveRunning == true) through final analytics, flush, and terminal publish.
            if (isCurrentWave()) {
                beforeFinalizeHook?.invoke(qid, waveGen)
            }
            if (isCurrentWave()) {
                if (remainingAfterWave == 0) {
                    SearchAnalytics.markQueryComplete(analyticsId)
                }
                withContext(Dispatchers.IO) {
                    val f = flushOverride
                    if (f != null) f() else {
                        ProviderPerformanceTracker.flushNow()
                        ExtensionSpeed.flushNow()
                    }
                }
                mutex.withLock {
                    if (isCurrentWave()) {
                        synchronized(controlLock) {
                            if (querySeq.get() == qid && activeWaveCtx === w && w.waveGen == waveGen && sessionStatus != SessionStatus.CANCELLED) {
                                sessionStatus = SessionStatus.COMPLETED
                                publishNow(complete = true)
                            }
                        }
                    }
                }
            }
        } finally {
            ticker.cancel()
            synchronized(controlLock) {
                if (w.waveGen == waveGen) w.waveRunning = false
            }
        }
    }

    /** Cancels any active search, invalidates session reuse, and flushes dirty performance stats off the main thread. */
    fun cancel() {
        synchronized(controlLock) {
            val nextQid = querySeq.incrementAndGet()
            aggregator.advanceQid(nextQid)
            activeJob?.cancel()
            activeJob = null
            activeWaveCtx = null
            val cur = _state.value
            if (cur.query.isNotEmpty() || sessionStatus == SessionStatus.ACTIVE) {
                sessionStatus = SessionStatus.CANCELLED
                // Preserve groups for visual continuity without lying about active work or offering dead Search Next.
                _state.value = cur.copy(
                    searchingCount = 0,
                    remainingProviders = 0,
                    isComplete = false,
                    isCancelled = true,
                    canLoadMore = false,
                )
            } else {
                sessionStatus = SessionStatus.IDLE
            }
        }
        engineScope().launch(Dispatchers.IO) {
            val f = flushOverride
            if (f != null) f() else {
                ProviderPerformanceTracker.flushNow()
                ExtensionSpeed.flushNow()
            }
        }
    }

    /** Invalidates caches for a disabled or removed provider. */
    fun onProviderDisabled(apiName: String) {
        SmartSearchCache.invalidateProvider(apiName)
        val updated = aggregator.removeProvider(apiName)
        synchronized(controlLock) {
            if (sessionStatus != SessionStatus.IDLE) {
                _state.value = _state.value.copy(groups = updated)
            }
        }
    }

    internal fun resetForTest() {
        synchronized(controlLock) {
            val nextQid = querySeq.incrementAndGet()
            activeJob?.cancel()
            activeJob = null
            activeWaveCtx = null
            sessionStatus = SessionStatus.IDLE
            sessionQuery = ""
            aggregator.resetForQid(nextQid, "")
            _state.value = State()
            scopeOverride = null
            initOverride = null
            searchProviderOverride = null
            flushOverride = null
            beforeFinalizeHook = null
            beforeLaunchRegisterHook = null
        }
    }
}
