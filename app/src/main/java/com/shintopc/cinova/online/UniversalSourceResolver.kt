/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Incremental, batch-based Universal Source Resolver for CINOVA.
 *
 * Processes eligible enabled & loaded providers in bounded batches (default size: 3),
 * publishes playable links as soon as each provider discovers them, pauses automatically
 * after each batch completes, and resumes with the next batch only when [loadMore] is requested.
 */
class UniversalSourceResolver(
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
    private val perProviderTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS,
    private val maxConcurrentProviders: Int = DEFAULT_CONCURRENCY,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val providerOps: ProviderOps = DefaultProviderOps,
) {
    enum class ResolverStatus {
        IDLE,
        PREPARING,
        LOADING_BATCH,
        BATCH_COMPLETED,
        PAUSED_WAITING_FOR_USER,
        LOADING_NEXT_BATCH,
        ALL_PROVIDERS_COMPLETED,
        CANCELLED,
        ERROR,
    }

    enum class ProviderStatus {
        PENDING,
        LOADING,
        COMPLETED,
        FAILED,
        TIMED_OUT,
        SKIPPED,
    }

    data class ProviderProgress(
        val api: String,
        val status: ProviderStatus,
        val linksFound: Int = 0,
        val error: String? = null,
    )

    data class BatchState(
        val sessionId: Long = 0L,
        val status: ResolverStatus = ResolverStatus.IDLE,
        val batchSize: Int = DEFAULT_BATCH_SIZE,
        val batchNumber: Int = 0,
        val totalProviders: Int = 0,
        val pendingCount: Int = 0,
        val completedCount: Int = 0,
        val currentBatchTotal: Int = 0,
        val currentBatchDone: Int = 0,
        val currentBatchLinksFound: Int = 0,
        val totalSourcesFound: Int = 0,
        val providers: Map<String, ProviderProgress> = emptyMap(),
        val errorMessage: String? = null,
        val autoLoadAll: Boolean = false,
        val stopRequested: Boolean = false,
    ) {
        val isLoading: Boolean
            get() = status == ResolverStatus.PREPARING ||
                status == ResolverStatus.LOADING_BATCH ||
                status == ResolverStatus.LOADING_NEXT_BATCH

        val isStopping: Boolean
            get() = autoLoadAll && stopRequested && isLoading

        val hasMoreProviders: Boolean
            get() = pendingCount > 0

        val canLoadMore: Boolean
            get() = status == ResolverStatus.PAUSED_WAITING_FOR_USER && pendingCount > 0 && !autoLoadAll

        val canLoadAll: Boolean
            get() = pendingCount > 0 && !autoLoadAll &&
                (status == ResolverStatus.PAUSED_WAITING_FOR_USER || isLoading)

        val isFinishedAll: Boolean
            get() = status == ResolverStatus.ALL_PROVIDERS_COMPLETED
    }

    sealed interface Event {
        val sessionId: Long

        data class LinkFound(
            override val sessionId: Long,
            val providerApi: String,
            val link: OnlineLink,
        ) : Event

        data class SubtitleFound(
            override val sessionId: Long,
            val providerApi: String,
            val subtitle: OnlineSubtitle,
        ) : Event

        data class SkippedSource(
            override val sessionId: Long,
            val providerApi: String,
            val reason: String,
            val url: String? = null,
        ) : Event

        data class BatchUpdated(
            override val sessionId: Long,
            val batchState: BatchState,
        ) : Event
    }

    interface ProviderOps {
        suspend fun search(api: MainAPI, query: String): List<SearchResponse>
        suspend fun load(api: MainAPI, url: String): OnlineDetail?
        fun links(
            api: MainAPI,
            data: String,
            isOrigin: Boolean,
            detail: OnlineDetail?,
            episode: OnlineEpisode?,
            context: Context?,
        ): Flow<LinkEvent>
    }

    object DefaultProviderOps : ProviderOps {
        override suspend fun search(api: MainAPI, query: String): List<SearchResponse> =
            OnlineRepository.searchRaw(api, query)

        override suspend fun load(api: MainAPI, url: String): OnlineDetail? =
            OnlineRepository.load(api, url)

        override fun links(
            api: MainAPI,
            data: String,
            isOrigin: Boolean,
            detail: OnlineDetail?,
            episode: OnlineEpisode?,
            context: Context?,
        ): Flow<LinkEvent> {
            val base = OnlineRepository.links(api, data)
            return if (isOrigin && context != null && detail != null) {
                StreamAddons.withAddons(context, detail, episode, base)
            } else {
                base
            }
        }
    }

    interface Listener {
        fun onEvent(event: Event)
    }

    private data class ActiveSession(
        val sessionId: Long,
        val identity: TitleIdentity,
        val originDetail: OnlineDetail?,
        val originEpisode: OnlineEpisode?,
        val originData: String?,
        val context: Context?,
        val adultOn: Boolean,
        val adultPrivate: Boolean,
        val contentMode: Profiles.ContentMode,
        val queue: List<MainAPI>,
        val listener: Listener,
        var nextIndex: Int = 0,
        var batchNumber: Int = 0,
        var currentBatchTotal: Int = 0,
        val currentBatchDone: AtomicInteger = AtomicInteger(0),
        val currentBatchLinks: AtomicInteger = AtomicInteger(0),
        val startedProviders: MutableSet<String> = Collections.synchronizedSet(HashSet()),
        val seenLinkKeys: MutableSet<String> = Collections.synchronizedSet(HashSet()),
        val seenSubtitleUrls: MutableSet<String> = Collections.synchronizedSet(HashSet()),
        val providerStates: ConcurrentHashMap<String, ProviderProgress> = ConcurrentHashMap(),
        var batchRunning: Boolean = false,
        var batchJob: Job? = null,
        var autoLoadAll: Boolean = false,
        var stopRequested: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val stateLock = Any()
    private val sessionSeq = AtomicLong(0L)
    private val _batchState = MutableStateFlow(BatchState(batchSize = batchSize.coerceAtLeast(1)))
    val batchState: StateFlow<BatchState> = _batchState.asStateFlow()

    @Volatile
    private var active: ActiveSession? = null

    private val effectiveBatchSize: Int = batchSize.coerceAtLeast(1)
    private val effectiveConcurrency: Int = maxConcurrentProviders.coerceIn(1, effectiveBatchSize)

    /**
     * Starts a brand-new resolution session for [identity] and immediately starts only the first batch.
     * Cancels any previous session cleanly so stale results can never leak into this session.
     */
    fun startSession(
        identity: TitleIdentity,
        eligibleProviders: List<MainAPI>,
        originDetail: OnlineDetail? = null,
        originEpisode: OnlineEpisode? = null,
        originData: String? = null,
        context: Context? = null,
        adultOn: Boolean = false,
        adultPrivate: Boolean = false,
        contentMode: Profiles.ContentMode = Profiles.ContentMode.STANDARD,
        listener: Listener,
    ): Long {
        val stableQueue = eligibleProviders.distinctBy { it.name }
        val sid = sessionSeq.incrementAndGet()
        val prev: ActiveSession?
        val session = ActiveSession(
            sessionId = sid,
            identity = identity,
            originDetail = originDetail,
            originEpisode = originEpisode,
            originData = originData,
            context = context?.applicationContext,
            adultOn = adultOn,
            adultPrivate = adultPrivate,
            contentMode = contentMode,
            queue = stableQueue,
            listener = listener,
        )
        stableQueue.forEach { p ->
            session.providerStates[p.name] = ProviderProgress(p.name, ProviderStatus.PENDING)
        }
        synchronized(stateLock) {
            prev = active
            active = session
            publishBatchStateLocked(
                session = session,
                status = if (stableQueue.isEmpty()) ResolverStatus.ALL_PROVIDERS_COMPLETED else ResolverStatus.PREPARING,
            )
            if (stableQueue.isNotEmpty()) {
                launchNextBatchLocked(session, firstBatch = true)
            }
        }
        prev?.batchJob?.cancel()
        return sid
    }

    /**
     * Starts the next batch of eligible providers when paused and providers remain.
     * Duplicate or concurrent calls while a batch is already loading are ignored.
     * Returns true if a new batch was started.
     */
    fun loadMore(sessionId: Long? = null): Boolean {
        synchronized(stateLock) {
            val s = active ?: return false
            if (sessionId != null && s.sessionId != sessionId) return false
            if (s.autoLoadAll || s.batchRunning) return false
            if (s.nextIndex >= s.queue.size) return false
            val curStatus = _batchState.value.status
            if (curStatus != ResolverStatus.PAUSED_WAITING_FOR_USER && curStatus != ResolverStatus.BATCH_COMPLETED) {
                return false
            }
            return launchNextBatchLocked(s, firstBatch = false)
        }
    }

    /**
     * Activates continuous batch loading for all remaining eligible providers in batches of [batchSize].
     * If a manual batch is already running, marks auto-loading active so the next batch chains when it finishes.
     * Repeated clicks while already active are ignored.
     */
    fun loadAll(sessionId: Long? = null): Boolean {
        synchronized(stateLock) {
            val s = active ?: return false
            if (sessionId != null && s.sessionId != sessionId) return false
            if (s.autoLoadAll) return false
            if (s.nextIndex >= s.queue.size) return false
            s.autoLoadAll = true
            s.stopRequested = false
            if (s.batchRunning) {
                publishBatchStateLocked(s, _batchState.value.status)
                return true
            }
            return launchNextBatchLocked(s, firstBatch = false)
        }
    }

    /**
     * Requests a graceful stop of [loadAll].
     * Never cancels the currently running batch; allows its providers to finish/timeout normally,
     * publishes any discovered sources, and pauses before starting any subsequent batch.
     * Repeated calls are harmless no-ops.
     */
    fun stopLoading(sessionId: Long? = null): Boolean {
        synchronized(stateLock) {
            val s = active ?: return false
            if (sessionId != null && s.sessionId != sessionId) return false
            if (!s.autoLoadAll || s.stopRequested) return false
            s.stopRequested = true
            if (s.batchRunning) {
                publishBatchStateLocked(s, _batchState.value.status)
            } else {
                s.autoLoadAll = false
                s.stopRequested = false
                val nextStatus = if (s.nextIndex < s.queue.size) {
                    ResolverStatus.PAUSED_WAITING_FOR_USER
                } else {
                    ResolverStatus.ALL_PROVIDERS_COMPLETED
                }
                publishBatchStateLocked(s, nextStatus)
            }
            return true
        }
    }

    /** Cancels the active discovery session (if [sessionId] is null or matches the current session). */
    fun cancel(sessionId: Long? = null) {
        val toCancel: Job?
        synchronized(stateLock) {
            val s = active ?: return
            if (sessionId != null && s.sessionId != sessionId) return
            toCancel = s.batchJob
            s.batchJob = null
            s.batchRunning = false
            active = null
            publishBatchStateLocked(s, ResolverStatus.CANCELLED)
        }
        toCancel?.cancel()
    }

    /** Marks the active session as failed due to an unrecoverable setup error. */
    internal fun fail(sessionId: Long, message: String) {
        val toCancel: Job?
        synchronized(stateLock) {
            val s = active ?: return
            if (s.sessionId != sessionId) return
            toCancel = s.batchJob
            s.batchJob = null
            s.batchRunning = false
            publishBatchStateLocked(s, ResolverStatus.ERROR, errorMessage = message)
        }
        toCancel?.cancel()
    }

    private fun launchNextBatchLocked(session: ActiveSession, firstBatch: Boolean): Boolean {
        val batch = ArrayList<MainAPI>(effectiveBatchSize)
        while (session.nextIndex < session.queue.size && batch.size < effectiveBatchSize) {
            val candidate = session.queue[session.nextIndex++]
            if (session.startedProviders.add(candidate.name)) {
                batch += candidate
            }
        }
        if (batch.isEmpty()) {
            session.batchRunning = false
            publishBatchStateLocked(session, ResolverStatus.ALL_PROVIDERS_COMPLETED)
            return false
        }

        session.batchRunning = true
        session.batchNumber += 1
        session.currentBatchTotal = batch.size
        session.currentBatchDone.set(0)
        session.currentBatchLinks.set(0)
        batch.forEach { p ->
            session.providerStates[p.name] = ProviderProgress(p.name, ProviderStatus.LOADING)
        }
        val loadingStatus = if (firstBatch) ResolverStatus.LOADING_BATCH else ResolverStatus.LOADING_NEXT_BATCH
        publishBatchStateLocked(session, loadingStatus)

        val sid = session.sessionId
        session.batchJob = scope.launch {
            runBatch(session, sid, batch)
        }
        return true
    }

    private suspend fun runBatch(session: ActiveSession, sid: Long, batch: List<MainAPI>) {
        val gate = Semaphore(effectiveConcurrency)
        try {
            coroutineScope {
                for (provider in batch) {
                    launch {
                        gate.withPermit {
                            if (isSessionActive(sid)) {
                                resolveSingleProvider(session, sid, provider)
                            }
                        }
                    }
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            logW("batch error", t)
        }

        synchronized(stateLock) {
            if (active?.sessionId != sid) return
            session.batchRunning = false
            session.batchJob = null
            val hasPending = session.nextIndex < session.queue.size
            if (!hasPending) {
                session.autoLoadAll = false
                session.stopRequested = false
                publishBatchStateLocked(session, ResolverStatus.ALL_PROVIDERS_COMPLETED)
            } else if (session.autoLoadAll && !session.stopRequested) {
                publishBatchStateLocked(session, ResolverStatus.BATCH_COMPLETED)
                launchNextBatchLocked(session, firstBatch = false)
            } else {
                session.autoLoadAll = false
                session.stopRequested = false
                publishBatchStateLocked(session, ResolverStatus.BATCH_COMPLETED)
                publishBatchStateLocked(session, ResolverStatus.PAUSED_WAITING_FOR_USER)
            }
        }
    }

    private suspend fun resolveSingleProvider(session: ActiveSession, sid: Long, provider: MainAPI) {
        val foundCount = AtomicInteger(0)
        var finalStatus = ProviderStatus.COMPLETED
        var finalError: String? = null
        try {
            withTimeout(perProviderTimeoutMs) {
                val originData = session.originData
                if (!originData.isNullOrBlank() && provider.name == session.identity.originApi) {
                    collectProviderLinks(
                        session = session,
                        sid = sid,
                        provider = provider,
                        playData = originData,
                        isOrigin = true,
                        foundCount = foundCount,
                    )
                } else {
                    resolveNonOriginProvider(session, sid, provider, foundCount)
                }
            }
        } catch (e: TimeoutCancellationException) {
            finalStatus = ProviderStatus.TIMED_OUT
            finalError = "Timed out"
            logW("provider ${provider.name} timed out after ${perProviderTimeoutMs}ms")
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            finalStatus = ProviderStatus.FAILED
            finalError = OnlineErrors.friendly(t)
            logW("provider ${provider.name} failed", t)
        } finally {
            if (isSessionActive(sid)) {
                session.providerStates[provider.name] = ProviderProgress(
                    api = provider.name,
                    status = finalStatus,
                    linksFound = foundCount.get(),
                    error = finalError,
                )
                session.currentBatchDone.incrementAndGet()
                synchronized(stateLock) {
                    if (active?.sessionId == sid) {
                        val curStatus = _batchState.value.status
                        publishBatchStateLocked(session, curStatus)
                    }
                }
            }
        }
    }

    private suspend fun resolveNonOriginProvider(
        session: ActiveSession,
        sid: Long,
        provider: MainAPI,
        foundCount: AtomicInteger,
    ) {
        val queries = UniversalTitleMatcher.searchQueries(session.identity)
        if (queries.isEmpty()) return

        var rankedCandidates: List<SearchResponse> = emptyList()
        var anySearchOk = false
        var lastError: Throwable? = null
        for (query in queries) {
            if (!isSessionActive(sid)) return
            val rawResults = try {
                providerOps.search(provider, query).also { anySearchOk = true }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                lastError = t
                continue
            }
            rankedCandidates = UniversalTitleMatcher.rankSearchCandidates(
                identity = session.identity,
                results = rawResults,
                providerApi = provider.name,
                adultOn = session.adultOn,
                adultPrivate = session.adultPrivate,
                contentMode = session.contentMode,
            )
            if (rankedCandidates.isNotEmpty()) break
        }
        if (!anySearchOk && lastError != null) throw lastError

        if (rankedCandidates.isEmpty()) return

        for (candidate in rankedCandidates.take(MAX_CANDIDATES_PER_PROVIDER)) {
            if (!isSessionActive(sid)) return
            val loaded = runCatching { providerOps.load(provider, candidate.url) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: continue

            if (!UniversalTitleMatcher.validateLoadedDetail(session.identity, loaded)) continue
            val playData = UniversalTitleMatcher.selectPlaybackData(session.identity, loaded) ?: continue

            collectProviderLinks(
                session = session,
                sid = sid,
                provider = provider,
                playData = playData,
                isOrigin = false,
                foundCount = foundCount,
            )
            // Stop after the first confirmed valid matching entry for this provider.
            return
        }
    }

    private suspend fun collectProviderLinks(
        session: ActiveSession,
        sid: Long,
        provider: MainAPI,
        playData: String,
        isOrigin: Boolean,
        foundCount: AtomicInteger,
    ) {
        val anyLinkEmitted = AtomicBoolean(false)
        providerOps.links(
            api = provider,
            data = playData,
            isOrigin = isOrigin,
            detail = if (isOrigin) session.originDetail else null,
            episode = if (isOrigin) session.originEpisode else null,
            context = if (isOrigin) session.context else null,
        ).collect { ev ->
            if (!isSessionActive(sid)) throw CancellationException("Stale resolver session")
            when (ev) {
                is LinkEvent.Link -> {
                    val attributed = if (ev.link.providerApi == null) ev.link.copy(providerApi = provider.name) else ev.link
                    val key = linkKey(attributed)
                    if (session.seenLinkKeys.add(key)) {
                        anyLinkEmitted.set(true)
                        foundCount.incrementAndGet()
                        session.currentBatchLinks.incrementAndGet()
                        session.listener.onEvent(Event.LinkFound(sid, provider.name, attributed))
                        synchronized(stateLock) {
                            if (active?.sessionId == sid) {
                                publishBatchStateLocked(session, _batchState.value.status)
                            }
                        }
                    }
                }
                is LinkEvent.Subtitle -> {
                    if (session.seenSubtitleUrls.add(ev.subtitle.url)) {
                        session.listener.onEvent(Event.SubtitleFound(sid, provider.name, ev.subtitle))
                    }
                }
                is LinkEvent.Skipped -> {
                    session.listener.onEvent(Event.SkippedSource(sid, provider.name, ev.reason, ev.url))
                }
                is LinkEvent.Done -> Unit
            }
        }
        if (!anyLinkEmitted.get()) {
            logD("provider ${provider.name} returned no playable links")
        }
    }

    private fun logW(msg: String, t: Throwable? = null) = runCatching {
        if (t != null) Log.w(TAG, msg, t) else Log.w(TAG, msg)
    }

    private fun logD(msg: String) = runCatching { Log.d(TAG, msg) }

    private fun isSessionActive(sid: Long): Boolean = active?.sessionId == sid

    private fun publishBatchStateLocked(
        session: ActiveSession,
        status: ResolverStatus,
        errorMessage: String? = null,
    ) {
        val total = session.queue.size
        val pending = (total - session.nextIndex).coerceAtLeast(0)
        val completed = session.providerStates.values.count {
            it.status != ProviderStatus.PENDING && it.status != ProviderStatus.LOADING
        }
        val state = BatchState(
            sessionId = session.sessionId,
            status = status,
            batchSize = effectiveBatchSize,
            batchNumber = session.batchNumber,
            totalProviders = total,
            pendingCount = pending,
            completedCount = completed,
            currentBatchTotal = session.currentBatchTotal,
            currentBatchDone = session.currentBatchDone.get().coerceAtMost(session.currentBatchTotal),
            currentBatchLinksFound = session.currentBatchLinks.get(),
            totalSourcesFound = session.seenLinkKeys.size,
            providers = session.providerStates.toMap(),
            errorMessage = errorMessage,
            autoLoadAll = session.autoLoadAll,
            stopRequested = session.stopRequested,
        )
        _batchState.value = state
        session.listener.onEvent(Event.BatchUpdated(session.sessionId, state))
    }

    companion object {
        private const val TAG = "UniversalResolver"
        const val DEFAULT_BATCH_SIZE = 3
        const val DEFAULT_CONCURRENCY = 3
        const val DEFAULT_PROVIDER_TIMEOUT_MS = 25_000L
        private const val MAX_CANDIDATES_PER_PROVIDER = 3

        /**
         * Safe deduplication key for playable links: preserves distinct links that share a display name
         * or quality label, while deduplicating genuinely identical stream URL + headers + referer.
         */
        fun linkKey(link: OnlineLink): String {
            val headerSig = if (link.headers.isEmpty()) "" else {
                link.headers.entries
                    .sortedBy { it.key.lowercase() }
                    .joinToString("&") { "${it.key.lowercase()}=${it.value}" }
            }
            val ref = link.referer?.trim().orEmpty()
            return "${link.url.trim()}|$ref|$headerSig"
        }

        /**
         * Builds the stable eligible provider queue for [identity]:
         * - Only enabled and loaded providers
         * - Allowed by adult-content rules
         * - Compatible with the requested media type
         * - Origin provider prioritized first, then pinned & fast providers
         */
        fun buildEligibleQueue(
            identity: TitleIdentity,
            allProviders: List<MainAPI>,
            installed: List<InstalledExtension>? = null,
            runtime: Map<String, ExtensionManager.LoadInfo>? = null,
            adultOn: Boolean = false,
            adultPrivate: Boolean = false,
            contentMode: Profiles.ContentMode = Profiles.ContentMode.STANDARD,
            pinnedNames: List<String> = emptyList(),
            speedOrder: Boolean = false,
            nowMs: Long = System.currentTimeMillis(),
        ): List<MainAPI> {
            val byName = installed?.associateBy { it.name }
            val eligible = allProviders
                .distinctBy { it.name }
                .filter { api ->
                    // Ensure installed CloudStream extensions are enabled & successfully loaded.
                    val ext = byName?.get(api.name)
                    if (ext != null) {
                        if (!ext.enabled) return@filter false
                        val info = runtime?.get(ext.key)
                        if (info != null && !info.loaded) return@filter false
                    }
                    // Adult content checks.
                    val isOrigin = api.name == identity.originApi
                    val types = runCatching { api.supportedTypes }.getOrDefault(emptySet())
                    val isApiAdultOnly = AdultContent.isAdultApi(api.name) ||
                        (types.isNotEmpty() && types.all { it == com.lagradost.cloudstream3.TvType.NSFW })
                    val allowedByMode = when (contentMode) {
                        Profiles.ContentMode.STRICT_BLOCK -> !isApiAdultOnly
                        Profiles.ContentMode.NSFW_ONLY -> isApiAdultOnly
                        Profiles.ContentMode.STANDARD -> adultOn || !isApiAdultOnly
                    }
                    if (!allowedByMode) return@filter false
                    if (!isOrigin && !identity.isAdult && contentMode != Profiles.ContentMode.NSFW_ONLY && isApiAdultOnly) {
                        return@filter false
                    }
                    // Media type compatibility.
                    UniversalTitleMatcher.isProviderCompatible(api, identity)
                }

            val pinRank = pinnedNames.withIndex().associate { it.value to it.index }
            val speedRanked = if (speedOrder && FeatureFlags.isOn(FeatureFlags.Flag.E4_SPEED_ORDER)) {
                ExtensionSpeed.order(eligible, { it.name }, identity.originApi, { ExtensionSpeed.stat("search|$it") }, nowMs)
            } else {
                eligible
            }

            return speedRanked.withIndex().sortedWith(
                compareBy<IndexedValue<MainAPI>>(
                    { if (it.value.name == identity.originApi) 0 else 1 },
                    { pinRank[it.value.name] ?: Int.MAX_VALUE },
                    { it.index },
                ),
            ).map { it.value }
        }
    }
}
