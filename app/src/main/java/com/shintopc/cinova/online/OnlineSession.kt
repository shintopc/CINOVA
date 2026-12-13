/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import android.content.Context
import android.util.Log
import com.shintopc.cinova.data.model.VideoItem
import com.shintopc.cinova.stream.IncomingMedia
import com.shintopc.cinova.online.web.HeadlessCapture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What's playing from an extension: the title, its episode list (current Sub/Dub version), the
 * resolved links and which one is in use. Drives direct play (no "pick a source" step), the
 * in-player Episodes / Sources panels, next episode, automatic fallback to the next source when
 * one fails, and watch progress.
 */
object OnlineSession {
    private const val TAG = "OnlineSession"
    /**
     * After the first playable link arrives, wait this long for a better one in the same burst
     * before starting. Round 13: was 2 s; playback now starts almost the moment the user taps.
     */
    private const val GATHER_MS = 350L
    /** Sources are shown (and handed to the UI) ten at a time; "Load more" adds ten. */
    const val PAGE = 10
    /** Hard cap on waiting for any link. */
    private const val FIRST_LINK_TIMEOUT_MS = 80_000L

    enum class Phase { RESOLVING, PLAYING, FAILED }

    data class State(
        val api: String,
        val detail: OnlineDetail,
        val version: String,
        /** Every episode of [version] in order (all seasons); empty for movies / live. */
        val episodes: List<OnlineEpisode>,
        /** Index into [episodes]; -1 for movies / live. */
        val index: Int,
        val phase: Phase = Phase.RESOLVING,
        val links: List<OnlineLink> = emptyList(),
        val subtitles: List<OnlineSubtitle> = emptyList(),
        val linkIndex: Int = 0,
        val linksDone: Boolean = false,
        val skipped: Int = 0,
        val message: String? = null,
        val videoId: String? = null,
        /** Links that already failed in this session (skipped by automatic fallback). */
        val failed: Set<String> = emptySet(),
        /** Fresh `loadLinks` already done after every link was refused (tokens may have expired). */
        val refreshed: Boolean = false,
        /** Headless page capture already tried for this episode. */
        val captured: Boolean = false,
        /** Round 13: how many sources the lists show ([PAGE] at a time, "Load more" adds a page). */
        val visible: Int = PAGE,
        /** Incremental batch-based Universal Source Resolver state, when active for this session. */
        val batch: UniversalSourceResolver.BatchState? = null,
        /** True once the user manually selected a source; later arrivals never override it. */
        val manualSelection: Boolean = false,
    ) {
        /** Sources the lists show right now (the playing one always included). */
        val shownLinks: Int get() = maxOf(visible, linkIndex + 1).coerceAtMost(links.size)
        val hiddenLinks: Int get() = (links.size - shownLinks).coerceAtLeast(0)
        val episode: OnlineEpisode? get() = episodes.getOrNull(index)
        val data: String? get() = episode?.data ?: detail.playData
        val hasNext: Boolean get() = index >= 0 && index < episodes.lastIndex
        val hasPrevious: Boolean get() = index > 0
        val title: String get() = titleFor(detail, episode)
        val link: OnlineLink? get() = links.getOrNull(linkIndex)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /**
     * Round 13: source gathering, de-duplication and sorting run here, one event at a time, so
     * the main thread only receives finished state (it used to do all of it, a cause of ANRs).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val gather = Dispatchers.Default.limitedParallelism(1)
    private var lastFailoverAt = 0L
    private var failoverJob: kotlinx.coroutines.Job? = null
    private const val FAILOVER_GAP_MS = 900L
    private const val PUBLISH_GAP_MS = 700L
    private val _state = MutableStateFlow<State?>(null)
    /** BUG-1 (D4): the session that just closed, for the player's final position save. */
    @Volatile private var ended: State? = null
    val state: StateFlow<State?> = _state.asStateFlow()
    private var job: Job? = null
    private val resolver = UniversalSourceResolver()
    private val sessionSeq = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var pendingFailoverPosMs: Long? = null

    private val _opening = MutableStateFlow<OnlineItem?>(null)
    /** A tapped title whose details are loading (before playback or the episode list). */
    val opening: StateFlow<OnlineItem?> = _opening.asStateFlow()
    private val _handoff = MutableStateFlow(false)
    /** OWN-1: the title page is already pushed under the loading layer; Back belongs to the page. */
    val handoff: StateFlow<Boolean> = _handoff.asStateFlow()

    /**
     * Tap on a poster: movies and live streams start playing straight away; series (or anything
     * that can't play directly) go to [onShowTitle] — the episode list.
     */
    fun open(context: Context, item: OnlineItem, onShowTitle: (OnlineItem) -> Unit) {
        val app = context.applicationContext
        job?.cancel()
        // OWN-6: a source known to open a title page goes there at once; the page shows the card while the
        // details load (CloudStream / Hikari open the details shell first too).
        if (OpenFlow.pageFirst(com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.FAST_TITLE_OPEN), OpeningKinds.opensPage(app, item))) {
            _opening.value = null
            onShowTitle(item)
            job = scope.launch {
                val provider = kotlinx.coroutines.withContext(Dispatchers.Default) { ExtensionManager.provider(item.api) }
                val detail = provider?.let { p -> runCatching { OnlineRepository.load(p, item.url) }.getOrNull() }
                if (detail != null) OpeningKinds.learn(app, item, opensPage = !OpenFlow.direct(detail))
            }
            return
        }
        _opening.value = item
        job = scope.launch {
            val provider = kotlinx.coroutines.withContext(Dispatchers.Default) { ExtensionManager.provider(item.api) }
            val detail = provider?.let { p -> runCatching { OnlineRepository.load(p, item.url) }.onFailure { Log.w(TAG, "open ${item.name}", it) }.getOrNull() }
            if (_opening.value != item) return@launch
            val direct = detail != null && OpenFlow.direct(detail)
            if (!direct && com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.FAST_TITLE_OPEN)) {
                // OWN-1: the page slides in under the loading layer, which goes only after the slide. Before, the
                // layer vanished first, the feed flashed, then the page came in: it looked like a page closing.
                if (detail != null) OpeningKinds.learn(app, item, opensPage = true)
                onShowTitle(item)
                _handoff.value = true
                try { kotlinx.coroutines.delay(OpenFlow.HANDOFF_MS) } finally { _handoff.value = false }
                if (_opening.value == item) _opening.value = null
                return@launch
            }
            _opening.value = null
            // Round 13: remembered so the next tap on this source shows the right skeleton.
            if (detail != null) OpeningKinds.learn(app, item, opensPage = !direct)
            when {
                direct -> play(app, detail!!)
                else -> onShowTitle(item) // episodes to choose, or the title page explains the problem
            }
        }
    }

    /**
     * Round 13: the version that plays when the user didn't pick one, from Settings → Audio →
     * Quality and audio → Default audio (Sub unless the user chose Dub).
     */
    fun defaultVersion(versions: List<String>): String {
        val dub = com.shintopc.cinova.player.VideoPrefs.audio.value == com.shintopc.cinova.player.VideoPrefs.AudioDefault.DUB
        val want = if (dub) "dub" else "sub"
        return versions.firstOrNull { it.contains(want, ignoreCase = true) } ?: versions.firstOrNull().orEmpty()
    }

    private fun defaultAudioKey(): String =
        if (com.shintopc.cinova.player.VideoPrefs.audio.value == com.shintopc.cinova.player.VideoPrefs.AudioDefault.DUB) AudioLanguages.DUB_OTHER else AudioLanguages.ORIG

    fun cancelOpening() { _opening.value = null; _handoff.value = false; job?.cancel() }

    fun titleFor(d: OnlineDetail, e: OnlineEpisode?): String = buildString {
        append(d.name)
        if (e == null) return@buildString
        if (e.season != null) append(" · S").append(e.season)
        if (e.episode != null) append(if (e.season != null) "E" else " · E").append(e.episode)
        e.name?.takeIf { it.isNotBlank() && !it.equals("Episode ${e.episode}", true) }?.let { append(" · ").append(it) }
    }

    fun videoIdFor(api: String, data: String) = "online:" + "$api|$data".hashCode().toUInt().toString(16)

    fun isOnline(video: VideoItem?) = video != null && video.id.startsWith("online:") && _state.value?.videoId == video.id

    /** All episodes of [version] in watch order. */
    fun episodesOf(detail: OnlineDetail, version: String): List<OnlineEpisode> = labelledEpisodes(detail, version).map { it.first }

    private val watchOrder = compareBy<OnlineEpisode>({ it.season ?: 0 }, { it.episode ?: Int.MAX_VALUE })
    private fun inWatchOrder(list: List<OnlineEpisode>): List<OnlineEpisode> =
        list.sortedWith(watchOrder).let { sorted -> if (sorted.all { it.episode == null }) list else sorted }

    /** NBUG-5: language marker an extension appends to an episode name, e.g. "The Journey's End (Spanish)" → "Spanish". */
    internal fun languageTag(e: OnlineEpisode): String? =
        e.name?.let { EPISODE_LANGUAGE_TAG.find(it) }?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Episodes of [version] in watch order, each with the label of its language run (null when the list is
     * a single language — the usual case, unchanged).
     *
     * NBUG-5 (signal D): some extensions put several languages in one Sub/Dub list, one run per language
     * ("… (Spanish)" 1..12, then "… (Dub)" 1..12). Sorting the whole list by number interleaved the runs, so
     * "next" went from Dub 1 to Spanish 1 and the grid read 1, 1, 1, 2, 2, 2. When the list has repeated
     * numbers AND at least two different name tags, each run (tag + how many times that number was already
     * seen under the tag) is kept together and sorted on its own; the run named like the version comes
     * first, the rest keep the extension's order. Nothing is dropped or merged.
     */
    fun labelledEpisodes(detail: OnlineDetail, version: String): List<Pair<OnlineEpisode, String?>> {
        val raw = detail.episodes[version].orEmpty()
        val keys = raw.map { it.season to it.episode }
        val repeats = keys.size != keys.toSet().size
        val tags = if (repeats) raw.map(::languageTag) else emptyList()
        if (!repeats || tags.filterNotNull().distinct().size < 2) return inWatchOrder(raw).map { it to null }
        val seen = HashMap<Triple<String?, Int?, Int?>, Int>()
        val runs = LinkedHashMap<Pair<String?, Int>, MutableList<OnlineEpisode>>()
        raw.forEachIndexed { i, e ->
            val n = seen.merge(Triple(tags[i], e.season, e.episode), 1) { a, b -> a + b }!!
            runs.getOrPut(tags[i] to n) { ArrayList() }.add(e)
        }
        val order = runs.keys.sortedBy { (tag, n) -> if (n == 1 && tag != null && tag.equals(version, ignoreCase = true)) 0 else 1 } // stable
        return order.flatMap { key ->
            val label = key.first?.let { if (key.second == 1) it else "$it ${key.second}" }
            inWatchOrder(runs.getValue(key)).map { it to label }
        }
    }

    /** Number of different episodes (season + number) in [list]; the header count when runs repeat numbers. */
    fun distinctEpisodeCount(list: List<OnlineEpisode>): Int =
        if (list.any { it.episode == null }) list.size else list.distinctBy { it.season to it.episode }.size

    /**
     * Resolves and plays [episodeIndex] of [version] (or the movie when there are no episodes).
     * [resumeMs] null → resume from watch history.
     */
    fun play(context: Context, detail: OnlineDetail, version: String = defaultVersion(detail.versions), episodeIndex: Int = -1, resumeMs: Long? = null) {
        val app = context.applicationContext
        OnlineHistory.ensureLoaded(app)
        val episodes = episodesOf(detail, version)
        val index = if (detail.playData != null && episodes.isEmpty()) -1 else episodeIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))
        val s = State(detail.api, detail, version, episodes, if (episodes.isEmpty()) -1 else index)
        if (s.data == null) {
            _state.value = s.copy(phase = Phase.FAILED, message = detail.unsupportedReason ?: "There's nothing to play for this title.")
            return
        }
        _state.value = s
        com.shintopc.cinova.player.StartTimeline.begin("${detail.api}: ${detail.name}")
        com.shintopc.cinova.data.PlayCounts.record(
            app, com.shintopc.cinova.data.PlayCounts.Kind.ONLINE, "${detail.api}|${detail.url}", detail.name, detail.api,
            detail.posterUrl, detail.posterHeaders, api = detail.api, url = detail.url,
            adult = AdultContent.isAdult(detail.api, detail.type), // NBUG-11 (ADR-023)
        )
        resolve(app, resumeMs)
    }

    private fun resolve(context: Context, resumeMs: Long?) {
        job?.cancel()
        failoverJob?.cancel(); failoverJob = null
        resolver.cancel()
        val sid = sessionSeq.incrementAndGet()
        pendingFailoverPosMs = null
        val app = context.applicationContext
        val start = _state.value ?: return
        val data = start.data ?: return

        val useLegacySingleProvider = start.detail.kind == OnlineKind.LIVE ||
            data.contains("catalog:") ||
            start.refreshed
        if (useLegacySingleProvider) {
            resolveSingleProvider(app, start, data, resumeMs, sid)
            return
        }

        job = scope.launch(gather) {
            AudioLanguages.init(app)
            val extSnapshot = ExtensionManager.state.value
            val allProviders = ExtensionManager.providers()
            val originProvider = ExtensionManager.provider(start.api)
            val adultOn = OnlineSettings.adult.value
            val adultPrivate = OnlineSettings.adultPrivate.value
            val contentMode = com.shintopc.cinova.profiles.Profiles.currentContentMode()
            val pins = runCatching { PinnedExtensions.init(app); PinnedExtensions.pins.value }.getOrDefault(emptyList())
            val identity = TitleIdentity.from(start.detail, start.version, start.episode)
            val queue = runCatching {
                val baseQueue = UniversalSourceResolver.buildEligibleQueue(
                    identity = identity,
                    allProviders = allProviders,
                    installed = extSnapshot.installed,
                    runtime = extSnapshot.runtime,
                    adultOn = adultOn,
                    adultPrivate = adultPrivate,
                    contentMode = contentMode,
                    pinnedNames = pins,
                    speedOrder = true,
                )
                if (originProvider != null && baseQueue.none { it.name == originProvider.name }) {
                    listOf(originProvider) + baseQueue
                } else {
                    baseQueue
                }
            }.getOrElse { emptyList() }

            // Fallback: if universal resolver queue couldn't initialize, preserve existing single-provider path.
            if (queue.isEmpty()) {
                if (originProvider == null) {
                    if (sessionSeq.get() == sid) {
                        _state.update { it?.copy(phase = Phase.FAILED, message = "The extension “${start.api}” isn't installed or is turned off.") }
                    }
                    return@launch
                }
                resolveSingleProvider(app, start, data, resumeMs, sid)
                return@launch
            }

            if (sessionSeq.get() != sid || _state.value?.data != data) return@launch
            com.shintopc.cinova.player.StartTimeline.mark("provider")

            var started = false
            val links = ArrayList<OnlineLink>()
            val seenLinkKeys = HashSet<String>()
            val subs = LinkedHashMap<String, OnlineSubtitle>()
            var skipped = 0
            var lastPublish = 0L
            var pendingPublish = false

            fun publishState(done: Boolean, batch: UniversalSourceResolver.BatchState? = null, error: String? = null) {
                val curState = _state.value ?: return
                if (sessionSeq.get() != sid || curState.data != data) return
                val snapshotLinks = links.toList()
                val snapshotSubs = subs.values.toList()
                lastPublish = System.currentTimeMillis()
                pendingPublish = false
                _state.update { cur ->
                    if (cur == null || sessionSeq.get() != sid || cur.data != data) return@update cur
                    val keepUrl = cur.link?.url
                    val keepIdx = if (keepUrl != null) {
                        snapshotLinks.indexOfFirst { it.url == keepUrl }.takeIf { it >= 0 } ?: cur.linkIndex
                    } else cur.linkIndex
                    cur.copy(
                        links = snapshotLinks,
                        subtitles = snapshotSubs,
                        linkIndex = keepIdx,
                        linksDone = done,
                        skipped = skipped,
                        visible = maxOf(cur.visible, snapshotLinks.size),
                        batch = batch ?: cur.batch,
                        message = error ?: cur.message,
                    )
                }
            }

            suspend fun triggerPlayback(index: Int, playResumeMs: Long?) {
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    val cur = _state.value
                    if (sessionSeq.get() == sid && cur?.data == data) {
                        playCurrent(app, index, playResumeMs)
                    }
                }
            }

            val ticker = launch {
                while (true) {
                    kotlinx.coroutines.delay(com.shintopc.cinova.player.HeatGuard.interval(250))
                    if (sessionSeq.get() != sid) break
                    if (pendingPublish && started) publishState(done = _state.value?.linksDone == true)
                }
            }

            val listener = object : UniversalSourceResolver.Listener {
                override fun onEvent(event: UniversalSourceResolver.Event) {
                    scope.launch(gather) {
                        if (sessionSeq.get() != sid) return@launch
                        val curState = _state.value ?: return@launch
                        if (curState.data != data) return@launch

                        when (event) {
                            is UniversalSourceResolver.Event.LinkFound -> {
                                val key = UniversalSourceResolver.linkKey(event.link)
                                if (!seenLinkKeys.add(key)) return@launch
                                links.add(event.link)

                                if (!started) {
                                    // Before initial playback begins, prefer the best playable candidate
                                    // among links arrived so far, and auto-play the first valid non-audio source immediately.
                                    val sortedInitial = OnlineRepository.sortLinks(
                                        links,
                                        AudioLanguages.preferred.value ?: defaultAudioKey(),
                                        curState.version,
                                        com.shintopc.cinova.player.VideoPrefs.quality.value.height,
                                    )
                                    links.clear()
                                    links.addAll(sortedInitial)
                                    val firstPlayableIdx = links.indexOfFirst { !it.audioOnly }
                                    if (firstPlayableIdx >= 0 && !curState.manualSelection) {
                                        started = true
                                        com.shintopc.cinova.player.StartTimeline.mark("first link", links[firstPlayableIdx].name)
                                        publishState(done = false)
                                        triggerPlayback(firstPlayableIdx, resumeMs)
                                    } else {
                                        publishState(done = false)
                                    }
                                } else {
                                    // Playback already active (or user manually picked a source):
                                    // append new sources incrementally without interrupting or reordering existing ones.
                                    val waitPos = pendingFailoverPosMs
                                    if (waitPos != null && event.link.url !in curState.failed) {
                                        pendingFailoverPosMs = null
                                        val nextIdx = links.lastIndex
                                        publishState(done = false)
                                        triggerPlayback(nextIdx, waitPos)
                                    } else {
                                        val now = System.currentTimeMillis()
                                        if (links.size <= 12 || now - lastPublish >= PUBLISH_GAP_MS) {
                                            publishState(done = false)
                                        } else {
                                            pendingPublish = true
                                        }
                                    }
                                }
                            }
                            is UniversalSourceResolver.Event.SubtitleFound -> {
                                subs.putIfAbsent(event.subtitle.url, event.subtitle)
                                if (started) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastPublish >= PUBLISH_GAP_MS) publishState(done = false)
                                    else pendingPublish = true
                                }
                            }
                            is UniversalSourceResolver.Event.SkippedSource -> {
                                skipped++
                            }
                            is UniversalSourceResolver.Event.BatchUpdated -> {
                                val bs = event.batchState
                                if (bs.isLoading) {
                                    if (curState.phase == Phase.FAILED) {
                                        _state.update { cur ->
                                            if (cur != null && sessionSeq.get() == sid && cur.data == data) {
                                                cur.copy(phase = Phase.RESOLVING, message = null, batch = bs, linksDone = false)
                                            } else cur
                                        }
                                    } else {
                                        publishState(done = false, batch = bs)
                                    }
                                } else {
                                    if (!started && links.isNotEmpty() && !curState.manualSelection) {
                                        // Batch finished with audio-only links; start on the first link.
                                        started = true
                                        publishState(done = true, batch = bs)
                                        triggerPlayback(0, resumeMs)
                                    } else if (!started && links.isEmpty()) {
                                        val msg = if (bs.hasMoreProviders) {
                                            "No additional sources found in this batch."
                                        } else {
                                            "No playable sources were found."
                                        }
                                        _state.update { cur ->
                                            if (cur != null && sessionSeq.get() == sid && cur.data == data) {
                                                cur.copy(
                                                    phase = Phase.FAILED,
                                                    linksDone = true,
                                                    skipped = skipped,
                                                    batch = bs,
                                                    message = msg,
                                                )
                                            } else cur
                                        }
                                    } else {
                                        publishState(done = true, batch = bs)
                                        val waitPos = pendingFailoverPosMs
                                        if (waitPos != null) {
                                            pendingFailoverPosMs = null
                                            kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                                                if (sessionSeq.get() == sid) failoverAfterBatchEmpty(app, waitPos)
                                            }
                                        }
                                    }
                                    if (!bs.hasMoreProviders) ticker.cancel()
                                }
                            }
                        }
                    }
                }
            }

            resolver.startSession(
                identity = identity,
                eligibleProviders = queue,
                originDetail = start.detail,
                originEpisode = start.episode,
                originData = data,
                context = app,
                adultOn = adultOn,
                adultPrivate = adultPrivate,
                contentMode = contentMode,
                listener = listener,
            )
        }
    }

    /** Preserved single-provider resolution path for Live streams, catalog sweeps, and refresh fallback. */
    private fun resolveSingleProvider(context: Context, start: State, data: String, resumeMs: Long?, sid: Long) {
        job = scope.launch(gather) {
            AudioLanguages.init(context)
            val provider = ExtensionManager.provider(start.api)
            if (provider == null) {
                if (sessionSeq.get() == sid) {
                    _state.update { it?.copy(phase = Phase.FAILED, message = "The extension “${start.api}” isn't installed or is turned off.") }
                }
                return@launch
            }
            com.shintopc.cinova.player.StartTimeline.mark("provider")
            var started = false
            var firstAt = 0L
            val links = LinkedHashMap<String, OnlineLink>()
            val subs = LinkedHashMap<String, OnlineSubtitle>()
            var skipped = 0
            var lastPublish = 0L
            var pendingPublish = false
            fun publish(done: Boolean, error: String? = null) {
                if (sessionSeq.get() != sid) return
                val t = System.currentTimeMillis()
                if (!done && t - lastPublish < PUBLISH_GAP_MS) { pendingPublish = true; return }
                lastPublish = t; pendingPublish = false
                val sorted = OnlineRepository.sortLinks(links.values.toList(), AudioLanguages.preferred.value ?: defaultAudioKey(), _state.value?.version.orEmpty(), com.shintopc.cinova.player.VideoPrefs.quality.value.height)
                val subList = subs.values.toList()
                _state.update { cur ->
                    if (cur == null || sessionSeq.get() != sid || cur.data != data) return@update cur
                    val keep = cur.link?.url
                    val idx = keep?.let { u -> sorted.indexOfFirst { it.url == u } }?.takeIf { it >= 0 } ?: cur.linkIndex
                    cur.copy(links = sorted, subtitles = subList, linkIndex = idx, linksDone = done, skipped = skipped,
                        message = if (done && sorted.isEmpty()) error ?: "No playable sources were found." else cur.message)
                }
            }
            suspend fun startIfReady(force: Boolean) {
                if (started || links.isEmpty() || sessionSeq.get() != sid) return
                val playable = links.values.any { !it.audioOnly }
                if (!force && (!playable || System.currentTimeMillis() - firstAt < GATHER_MS)) return
                started = true
                lastPublish = 0L
                publish(false)
                kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                    if (sessionSeq.get() == sid && _state.value?.data == data) playCurrent(context, 0, resumeMs)
                }
            }
            val ticker = launch { while (true) { delay(com.shintopc.cinova.player.HeatGuard.interval(300)); startIfReady(false); if (pendingPublish && started) publish(false) } }
            val ok = withTimeoutOrNull(FIRST_LINK_TIMEOUT_MS + 60_000L) {
                StreamAddons.withAddons(context, start.detail, start.episode, OnlineRepository.links(provider, data)).transformWhile { ev ->
                    emit(ev)
                    !GatherCap.enough(started, links.values.count { !it.audioOnly }, subs.size, System.currentTimeMillis() - firstAt)
                }.collect { ev ->
                    when (ev) {
                        is LinkEvent.Link -> {
                            if (links.isEmpty()) { firstAt = System.currentTimeMillis(); com.shintopc.cinova.player.StartTimeline.mark("first link", ev.link.name) }
                            links.putIfAbsent(ev.link.url, ev.link)
                            if (started) publish(false) else startIfReady(false)
                        }
                        is LinkEvent.Subtitle -> { subs.putIfAbsent(ev.subtitle.url, ev.subtitle); if (started) publish(false) }
                        is LinkEvent.Skipped -> skipped++
                        is LinkEvent.Done -> { publish(true, ev.error); startIfReady(true) }
                    }
                }
                true
            }
            ticker.cancel()
            if (ok == true && _state.value?.let { it.data == data && !it.linksDone } == true) publish(true)
            if (ok == null) publish(true, "The source took too long to answer.")
            startIfReady(true)
            if (!started && sessionSeq.get() == sid) _state.update { it?.copy(phase = Phase.FAILED, message = it.message ?: "No playable sources were found.") }
        }
    }

    /** "Load more" in the source lists: requests the next batch of providers, or reveals locally paged links. */
    fun loadMore() {
        val s = _state.value ?: return
        val bs = s.batch
        if (bs != null) {
            if (bs.canLoadMore) resolver.loadMore(bs.sessionId)
            return
        }
        _state.update { it?.copy(visible = (it.shownLinks + PAGE).coerceAtMost(it.links.size.coerceAtLeast(PAGE))) }
    }

    /** "Load all" in the source lists: continuously resolves remaining batches of 3 until done or stopped. */
    fun loadAll() {
        val s = _state.value ?: return
        val bs = s.batch ?: return
        if (bs.canLoadAll) {
            resolver.loadAll(bs.sessionId)
        }
    }

    /** "Stop loading" in the source lists: gracefully finishes the current batch and pauses before the next. */
    fun stopLoading() {
        val s = _state.value ?: return
        val bs = s.batch ?: return
        if (bs.autoLoadAll && !bs.stopRequested) {
            resolver.stopLoading(bs.sessionId)
        }
    }

    private fun playCurrent(context: Context, linkIndex: Int, resumeMs: Long?, idSuffix: String = "") {
        val s = _state.value ?: return
        val link = s.links.getOrNull(linkIndex) ?: return
        val data = s.data ?: return
        // NBUG-12 NB12-4: after the fresh loadLinks the same link must really play again. With the same
        // id IncomingMedia publishes an equal item, its StateFlow drops it, the player never reloads
        // and the session sat on the old error forever (the last resort was never reached).
        val id = videoIdFor(s.api, data) + ":" + link.url.hashCode().toUInt().toString(16) + (if (s.refreshed) "r" else "") + idSuffix
        val resume = resumeMs ?: OnlineHistory.progressOf(s.api, data)?.takeIf { !it.finished }?.positionMs ?: 0L
        _state.update { cur -> (cur ?: s).copy(phase = Phase.PLAYING, linkIndex = linkIndex, videoId = id, message = null, visible = maxOf(s.visible, linkIndex + 1)) }
        com.shintopc.cinova.player.StartTimeline.mark("player start", link.qualityLabel)
        Log.i(TAG, "play ${s.title} via ${link.name} (${link.qualityLabel}, ${link.formatLabel}) ${link.url.take(120)}")
        val provider = ExtensionManager.provider(link.providerApi ?: s.api)
        OnlinePlayback.registerInterceptors(provider, link)
        val request = OnlinePlayback.request(s.title, link, s.subtitles, s.detail.posterUrl)
        // ANIME-3: a source that links a YouTube watch page (Yumeiro Anime's official channels) plays
        // through the app's own YouTube streams, as the YouTube tab does; the stream resolver only
        // hands YouTube links to the YouTube app, so the episode never played in Yumeiro.
        val ytId = if (OnlinePlayback.isYouTubePage(link.url)) com.shintopc.cinova.youtube.YouTube.idFrom(link.url) else null
        if (ytId != null) { playYouTube(context, ytId, request, id, resume, s.detail.api); return }
        val site = runCatching { provider?.mainUrl }.getOrNull()
        AccessLadder.reset(request.url); AccessLadder.hint(request.url, site)
        IncomingMedia.open(context, request, id = id, positionMs = resume, folder = s.detail.api)
    }

    private var ytJob: Job? = null

    private fun playYouTube(context: Context, ytId: String, base: com.shintopc.cinova.stream.StreamRequest, id: String, resume: Long, folder: String) {
        ytJob?.cancel()
        val app = context.applicationContext
        ytJob = scope.launch {
            runCatching { com.shintopc.cinova.youtube.YouTubeStreams.videoRequest(app, ytId) }
                .onSuccess { yt ->
                    if (_state.value?.videoId != id) return@onSuccess // another episode or source was picked meanwhile
                    Log.i(TAG, "youtube $ytId -> ${yt.format}")
                    // Group YouTube: YouTubePlayback's refresher renews an expired or refused link (403).
                    IncomingMedia.open(app, yt.copy(title = base.title, logoUrl = base.logoUrl ?: yt.logoUrl,
                        subtitles = base.subtitles + yt.subtitles), id = id, positionMs = resume, folder = folder)
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException) return@onFailure
                    Log.w(TAG, "youtube $ytId failed: ${e.javaClass.simpleName}: ${e.message}")
                    if (_state.value?.videoId != id) return@onFailure
                    _state.update { it?.copy(phase = Phase.FAILED, message = com.shintopc.cinova.youtube.YtAccount.refusalMessage(e) ?: "YouTube couldn't play this episode: ${OnlineErrors.friendly(e)}") }
                }
        }
    }

    /** Switches to another link of the same episode, keeping the position. */
    /** Adds a subtitle found by search and reloads the current source at [positionMs]. */
    fun addSubtitle(context: Context, subtitle: OnlineSubtitle, positionMs: Long) {
        val s = _state.value ?: return
        val updated = (listOf(subtitle) + s.subtitles).distinctBy { it.url }
        _state.value = s.copy(subtitles = updated)
        if (s.link != null) playCurrent(context.applicationContext, s.linkIndex, positionMs, idSuffix = ":sub${updated.size}")
    }

    fun switchSource(context: Context, linkIndex: Int, positionMs: Long) {
        val s = _state.value ?: return
        if (linkIndex !in s.links.indices) return
        // R15: a manual pick wins. A failover that was still waiting for its gap used to fire after
        // the pick and replace it; and the picked link gets a fresh chance (it may have failed before),
        // so when it is dead the normal rotation moves on from it again.
        failoverJob?.cancel(); failoverJob = null
        pendingFailoverPosMs = null
        val picked = s.links[linkIndex].url
        _state.update { cur ->
            cur?.copy(
                failed = if (picked in cur.failed) cur.failed - picked else cur.failed,
                manualSelection = true,
            )
        }
        playCurrent(context.applicationContext, linkIndex, positionMs)
    }

    /**
     * Device tests only: adds [link] (for example a dead one) to the current episode's sources and
     * returns its index, so a test can pick it by hand through [switchSource].
     */
    @androidx.annotation.VisibleForTesting
    internal fun addLinkForTest(link: OnlineLink): Int {
        var index = -1
        _state.update { cur -> cur?.let { index = it.links.size; it.copy(links = it.links + link) } }
        return index
    }

    /**
     * The current link failed: tries the next one automatically. Returns false when there's
     * nothing left to try (the player then shows its error).
     */
    fun failover(context: Context, positionMs: Long, fromVideoId: String? = null): Boolean {
        val s = _state.value ?: return false
        // Single owner: only the player that is playing the current link may fail it over. A late
        // error from a player that was already replaced (or a second error for the same link while
        // a refresh / page capture runs) must not skip a link or tear the new one down.
        if (fromVideoId != null && s.videoId != null && fromVideoId != s.videoId) return true
        if (s.phase == Phase.RESOLVING) return true
        val app = context.applicationContext
        val failed = s.failed + (s.link?.url ?: "")
        val next = s.links.indices.firstOrNull { it != s.linkIndex && s.links[it].url !in failed }
        if (next != null) {
            _state.update { cur -> (cur ?: s).copy(failed = failed) }
            Log.w(TAG, "failover → ${s.links[next].name}")
            // Dead links can fail within milliseconds of each other; tearing players down and up
            // that fast starved the main thread (ANR / force close). Space failovers out.
            val now = System.currentTimeMillis()
            val wait = (lastFailoverAt + FAILOVER_GAP_MS - now).coerceIn(0L, FAILOVER_GAP_MS)
            lastFailoverAt = now + wait
            failoverJob?.cancel()
            val nextUrl = s.links[next].url
            val go = { val cur = _state.value; val i = cur?.links?.indexOfFirst { it.url == nextUrl } ?: -1; if (cur?.data == s.data && i >= 0) playCurrent(app, i, positionMs) }
            if (wait == 0L) go()
            else failoverJob = scope.launch { delay(wait); go() }
            return true
        }
        if (s.batch?.isLoading == true) {
            pendingFailoverPosMs = positionMs
            _state.update { cur -> (cur ?: s).copy(failed = failed, message = "Trying next source…") }
            return true
        }
        _state.update { cur -> (cur ?: s).copy(failed = failed) }
        return failoverAfterBatchEmpty(app, positionMs)
    }

    private fun failoverAfterBatchEmpty(app: Context, positionMs: Long): Boolean {
        val s = _state.value ?: return false
        val failed = s.failed
        if (s.batch?.hasMoreProviders == true) {
            _state.value = s.copy(
                phase = Phase.FAILED,
                message = "Current sources refused playback. Load more sources or try again.",
            )
            return true
        }
        // Every link refused. Signed links expire / bind to the extraction session, so extract
        // a fresh set once before giving up (CloudStream users do this by hand with "reload").
        if (!s.refreshed && s.linksDone) {
            Log.w(TAG, "all links failed → fresh loadLinks")
            _state.value = s.copy(phase = Phase.RESOLVING, links = emptyList(), linkIndex = 0, linksDone = false,
                message = "Refreshing sources…", failed = emptySet(), refreshed = true, batch = null, manualSelection = false)
            resolve(app, positionMs)
            return true
        }
        // Last resort: play what the site's own page plays. First the stream its HTML publishes
        // (NBUG-12: KVS player config, <video>, JSON-LD; one request through the app's DNS), then the
        // page in a headless WebView (cookies, UA and referer of a real browser).
        val page = pageFor(s)
        if (!s.captured && page != null) {
            Log.w(TAG, "fresh links failed too → source page $page")
            _state.value = s.copy(phase = Phase.RESOLVING, message = "Opening the source page…", failed = failed, captured = true)
            job?.cancel()
            job = scope.launch {
                val site = runCatching { ExtensionManager.provider(s.api)?.mainUrl }.getOrNull()
                val fromHtml = fromPageHtml(app, page, s.title, site)
                Log.w(TAG, if (fromHtml != null) "source page HTML gave a stream" else "source page HTML gave nothing → headless capture")
                val req = fromHtml ?: HeadlessCapture.capture(app, page, s.title, referer = site)
                val cur = _state.value ?: return@launch
                if (cur.data != s.data) return@launch
                if (req == null) {
                    _state.value = cur.copy(phase = Phase.FAILED, message = "Every source refused playback, even from the site's own page.")
                    com.shintopc.cinova.ui.components.AppMessages.error(app, "Every source refused playback (HTTP 403), even from the site's own page. Try another episode or update the extension.")
                    return@launch
                }
                val id = videoIdFor(cur.api, cur.data ?: "") + ":web"
                _state.value = cur.copy(phase = Phase.PLAYING, videoId = id, message = null)
                IncomingMedia.open(app, req, id = id, positionMs = positionMs, folder = cur.detail.api)
            }
            return true
        }
        _state.value = s.copy(failed = failed)
        return false
    }

    /**
     * NBUG-12: the stream [page]'s HTML publishes for its own player, checked reachable by
     * [com.shintopc.cinova.stream.StreamResolver] (it probes each candidate), or null.
     */
    private suspend fun fromPageHtml(app: Context, page: String, title: String, site: String?): com.shintopc.cinova.stream.StreamRequest? = runCatching {
        val referer = site?.takeIf { it.isNotBlank() }?.let { if (it.endsWith("/")) it else "$it/" }
        val r = com.shintopc.cinova.stream.StreamResolver.resolve(app,
            com.shintopc.cinova.stream.StreamRequest(url = page, title = title, referer = referer, userAgent = com.lagradost.cloudstream3.USER_AGENT))
        (r as? com.shintopc.cinova.stream.Resolution.Playable)?.request?.takeIf { it.url != page }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; Log.w(TAG, "source page HTML", it) }.getOrNull()

    /** The web page that plays this episode (NBUG-12: never a refused stream file), see [CapturePage]. */
    private fun pageFor(s: State): String? =
        CapturePage.pick(s.links.map { it.referer }, s.links.map { it.url }, s.data, s.detail.url)

    fun playEpisode(context: Context, index: Int) {
        val s = _state.value ?: return
        if (index !in s.episodes.indices) return
        _state.value = s.copy(index = index, videoId = null, phase = Phase.RESOLVING, links = emptyList(), subtitles = emptyList(), linkIndex = 0, linksDone = false, skipped = 0, message = null, failed = emptySet(), visible = PAGE,
            // NBUG-12 NB12-5: each episode gets its own refresh and page step.
            refreshed = false, captured = false, batch = null, manualSelection = false)
        resolve(context.applicationContext, null)
    }

    fun next(context: Context) { _state.value?.let { if (it.hasNext) playEpisode(context, it.index + 1) } }
    fun previous(context: Context) { _state.value?.let { if (it.hasPrevious) playEpisode(context, it.index - 1) } }

    /** Switches Sub ↔ Dub, staying on the same episode number when it exists. */
    /** True when [version] (e.g. "Dub") has the episode that is playing right now. */
    fun hasEpisodeIn(version: String): Boolean {
        val s = _state.value ?: return false
        return EpisodeMatcher.match(s.episode, episodesOf(s.detail, version)) >= 0
    }

    fun switchVersion(context: Context, version: String) {
        val s = _state.value ?: return
        if (version == s.version || version !in s.detail.versions) return
        val eps = episodesOf(s.detail, version)
        val cur = s.episode
        val idx = EpisodeMatcher.match(cur, eps)
        if (idx < 0) {
            // The other version doesn't have this episode: keep playing instead of jumping to a
            // different episode that happens to sit at the same list position.
            val what = cur?.episode?.let { "episode $it" } ?: "this episode"
            com.shintopc.cinova.ui.components.AppMessages.show(context, "${version.ifBlank { "That version" }} isn't available for $what yet. Still playing ${s.version.ifBlank { "the current version" }}.", com.shintopc.cinova.ui.components.AppMessages.Kind.WARNING)
            return
        }
        _state.value = s.copy(version = version, episodes = eps, index = idx, videoId = null, phase = Phase.RESOLVING, links = emptyList(), subtitles = emptyList(), linkIndex = 0, linksDone = false, message = null, failed = emptySet(), visible = PAGE,
            refreshed = false, captured = false, batch = null, manualSelection = false) // NBUG-12 NB12-5
        resolve(context.applicationContext, null)
    }

    fun retry(context: Context) {
        val s = _state.value ?: return
        _state.value = s.copy(phase = Phase.RESOLVING, links = emptyList(), linkIndex = 0, linksDone = false, message = null, failed = emptySet(), visible = PAGE,
            refreshed = false, captured = false, batch = null, manualSelection = false) // NBUG-12 NB12-5
        resolve(context.applicationContext, null)
    }

    /** Progress callback from the player. */
    fun onProgress(context: Context, videoId: String, positionMs: Long, durationMs: Long) {
        // BUG-1 (D4): Close runs end() before the player's last save; that save still belongs here.
        val s = _state.value?.takeIf { it.videoId == videoId } ?: ended?.takeIf { it.videoId == videoId } ?: return
        OnlineHistory.record(context.applicationContext, s.detail, s.version, s.episode, positionMs, durationMs)
        com.shintopc.cinova.online.anime.AnimeSync.onProgress(context, s.detail, s.episode, s.index, positionMs, durationMs)
    }

    /** Placeholder for the player's "Up next" card. */
    fun nextItem(): VideoItem? {
        val s = _state.value ?: return null
        if (!s.hasNext) return null
        val e = s.episodes[s.index + 1]
        return VideoItem(id = "online-next:" + e.data.hashCode(), title = titleFor(s.detail, e), durationMs = 0L, uri = "", thumbnailUri = e.posterUrl ?: s.detail.posterUrl, resolution = "", folderName = s.detail.api)
    }

    /** The player closed, or the user cancelled resolving. */
    fun end() {
        sessionSeq.incrementAndGet()
        resolver.cancel()
        pendingFailoverPosMs = null
        ytJob?.cancel(); ytJob = null
        job?.cancel(); job = null; failoverJob?.cancel(); failoverJob = null
        ended = _state.value?.takeIf { it.videoId != null }
        _state.value = null
    }

    /** Cancels resolving but keeps the session if something is already playing. */
    fun cancelResolving() {
        val s = _state.value ?: return
        if (s.phase != Phase.PLAYING) end()
    }
}

/** Round 2 (heat): when collecting more backup links stops being worth it. */
internal object GatherCap {
    /** Subtitles often arrive late, so without any we keep listening for [SUB_WAIT_MS]. */
    const val SUB_WAIT_MS = 20_000L
    fun enough(started: Boolean, playable: Int, subtitles: Int, sinceFirstMs: Long, cap: Int = com.shintopc.cinova.player.HeatGuard.linkCap()): Boolean =
        started && playable >= cap && (subtitles > 0 || sinceFirstMs >= SUB_WAIT_MS)
}

/** NBUG-5: trailing "(Spanish)"-style language marker; top level so RegexWarmup can load it off main (OnlineSessionKt). */
private val EPISODE_LANGUAGE_TAG = Regex("""\((\p{L}[\p{L} .\-]{1,23})\)\s*$""")
