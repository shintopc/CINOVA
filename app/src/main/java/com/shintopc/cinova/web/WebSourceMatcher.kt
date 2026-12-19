/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.online.LinkEvent
import com.shintopc.cinova.online.OnlineDetail
import com.shintopc.cinova.online.OnlineEpisode
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineKind
import com.shintopc.cinova.online.OnlineLink
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.OnlineSubtitle
import com.shintopc.cinova.online.SearchRanker
import com.shintopc.cinova.sources.hub.YumeiroCatalog
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * On-demand CINOVA extension source matcher for TMDB-discovered titles.
 * Searches enabled extensions only when the user requests streams for a title,
 * matches movie/TV/episode metadata, and streams deduplicated links progressively.
 */
object WebSourceMatcher {
    private const val MIN_MATCH_SCORE = 55
    private const val SEARCH_TIMEOUT_MS = 20_000L

    data class QuerySpec(
        val title: String,
        val originalTitle: String? = null,
        val year: Int? = null,
        val mediaType: String = "movie", // "movie" or "tv"
        val season: Int? = null,
        val episode: Int? = null,
    )

    data class MatchedLink(
        val api: String,
        val data: String,
        val link: OnlineLink,
    )

    data class SourceSnapshot(
        val links: List<MatchedLink>,
        val subtitles: List<OnlineSubtitle>,
        val searchedProviders: Int,
        val totalProviders: Int,
        val matchedProviders: List<String>,
        val done: Boolean,
    )

    fun scoreCandidate(spec: QuerySpec, item: OnlineItem): Int {
        val primaryScore = SearchRanker.score(spec.title, item.name)
        val altScore = spec.originalTitle?.takeIf { it.isNotBlank() && !it.equals(spec.title, ignoreCase = true) }
            ?.let { SearchRanker.score(it, item.name) } ?: 0
        var score = maxOf(primaryScore, altScore)
        if (score < MIN_MATCH_SCORE) return score

        val typeLower = item.type?.lowercase().orEmpty()
        if (spec.mediaType == "movie" && (typeLower.contains("series") || typeLower.contains("tv"))) {
            score -= 18
        } else if (spec.mediaType == "tv" && typeLower == "movie") {
            score -= 18
        }

        if (spec.year != null && item.name.contains(spec.year.toString())) {
            score += 10
        }
        return score
    }

    fun selectPlayData(detail: OnlineDetail, spec: QuerySpec): String? {
        if (spec.mediaType == "movie") {
            return detail.playData ?: detail.episodes.values.firstOrNull()?.firstOrNull()?.data
        }
        val targetSeason = spec.season ?: 1
        val targetEp = spec.episode ?: 1
        val allEpisodes = detail.episodes.values.flatten()
        if (allEpisodes.isEmpty()) return detail.playData

        val exact = allEpisodes.firstOrNull { ep ->
            (ep.season == null || ep.season == targetSeason) && ep.episode == targetEp
        }
        if (exact != null) return exact.data

        val bySeasonIndex = detail.episodes.values.firstOrNull()?.getOrNull(targetEp - 1)
        return bySeasonIndex?.data ?: allEpisodes.firstOrNull()?.data
    }

    fun discoverSources(
        spec: QuerySpec,
        apis: List<MainAPI>,
    ): Flow<SourceSnapshot> = channelFlow {
        val orderedApis = YumeiroCatalog.Ranking.order(apis)
        if (orderedApis.isEmpty()) {
            send(SourceSnapshot(emptyList(), emptyList(), 0, 0, emptyList(), done = true))
            return@channelFlow
        }

        val mutex = Mutex()
        val seenUrls = HashSet<String>()
        val collected = mutableListOf<MatchedLink>()
        val subs = mutableListOf<OnlineSubtitle>()
        val matchedProviders = mutableListOf<String>()
        var searchedCount = 0

        suspend fun emitSnapshot(done: Boolean) {
            val snap = mutex.withLock {
                val sorted = collected.sortedWith(
                    compareByDescending<MatchedLink> { it.link.quality }
                        .thenByDescending { it.link.isHls },
                )
                SourceSnapshot(
                    links = sorted,
                    subtitles = subs.toList(),
                    searchedProviders = searchedCount,
                    totalProviders = orderedApis.size,
                    matchedProviders = matchedProviders.toList(),
                    done = done,
                )
            }
            send(snap)
        }

        withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
            coroutineScope {
                val providerMap = orderedApis.associateBy { it.name }
                OnlineRepository.search(spec.title, orderedApis).collect { upd ->
                    mutex.withLock { searchedCount++ }
                    val api = providerMap[upd.api]
                    val best = if (api != null) {
                        upd.items
                            .map { it to scoreCandidate(spec, it) }
                            .filter { it.second >= MIN_MATCH_SCORE }
                            .maxByOrNull { it.second }
                            ?.first
                    } else null

                    if (api != null && best != null) {
                        launch {
                            val detail = runCatching { OnlineRepository.load(api, best.url) }.getOrNull()
                            val playData = detail?.let { selectPlayData(it, spec) }
                            if (playData == null) {
                                YumeiroCatalog.Ranking.miss(api.name)
                                emitSnapshot(done = false)
                                return@launch
                            }
                            var gotLink = false
                            withTimeoutOrNull(12_000L) {
                                OnlineRepository.links(api, playData).collect { ev ->
                                    when (ev) {
                                        is LinkEvent.Link -> {
                                            val added = mutex.withLock {
                                                if (seenUrls.add(ev.link.url)) {
                                                    collected.add(MatchedLink(api.name, playData, ev.link))
                                                    if (api.name !in matchedProviders) matchedProviders.add(api.name)
                                                    true
                                                } else false
                                            }
                                            if (added) {
                                                gotLink = true
                                                emitSnapshot(done = false)
                                            }
                                        }
                                        is LinkEvent.Subtitle -> {
                                            mutex.withLock { subs.add(ev.subtitle) }
                                        }
                                        is LinkEvent.Skipped, is LinkEvent.Done -> Unit
                                    }
                                }
                            }
                            if (gotLink) YumeiroCatalog.Ranking.hit(api.name) else YumeiroCatalog.Ranking.miss(api.name)
                        }
                    } else {
                        if (api != null) YumeiroCatalog.Ranking.miss(api.name)
                        emitSnapshot(done = false)
                    }
                }
            }
        }
        emitSnapshot(done = true)
    }
}
