package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.sources.model.CinovaEpisode
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaIdentity
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSeason
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Provider-agnostic media details target. Requires no TMDB ID or API key.
 * Also supports legacy `tmdb:...` Watchlist/Continue Watching records gracefully by
 * preserving their ID and searching enabled providers by title.
 */
data class MediaDetailsTarget(
    val stableMediaId: String,
    val mediaType: CinovaMediaType,
    val fallbackTitle: String = "",
    val fallbackPosterUrl: String? = null,
    val fallbackDescription: String = "",
    val year: Int? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val language: String? = null,
    val originalTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
    val primaryMedia: CinovaMedia? = null,
    val alternateSources: List<Pair<String, String>> = emptyList(),
)

data class NextEpisodePrompt(
    val seriesId: String,
    val seriesTitle: String,
    val nextSeason: Int,
    val nextEpisode: Int,
    val nextTitle: String,
)

data class SourceStreamGroup(
    val queryLabel: String,
    val isEpisode: Boolean,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
)

/**
 * Native source-driven Media Details controller.
 *
 * Uses metadata supplied directly by enabled providers, enriches details/seasons via
 * [CinovaSourceOrchestrator] when supported, and aggregates playable streams across all
 * enabled sources without depending on TMDB.
 */
@Stable
class DesktopMediaDetailsController(
    private val orchestratorProvider: () -> CinovaSourceOrchestrator,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val detailsCache = mutableMapOf<String, CinovaMedia>()
    private val seasonsCache = mutableMapOf<String, List<CinovaSeason>>()

    private var detailsJob: Job? = null
    private var streamsJob: Job? = null
    private var generation = 0L

    var target by mutableStateOf<MediaDetailsTarget?>(null)
        private set
    var resolvedMedia by mutableStateOf<CinovaMedia?>(null)
        private set
    var seasons by mutableStateOf<List<CinovaSeason>>(emptyList())
        private set
    var selectedSeasonNumber by mutableStateOf<Int?>(null)
        private set
    var episodes by mutableStateOf<List<CinovaEpisode>>(emptyList())
        private set

    var isLoadingDetails by mutableStateOf(false)
        private set
    var detailsError by mutableStateOf<String?>(null)
        private set

    var activeStreamGroup by mutableStateOf<SourceStreamGroup?>(null)
        private set
    var isSearchingStreams by mutableStateOf(false)
        private set
    var discoveredStreams by mutableStateOf<List<CinovaStream>>(emptyList())
        private set
    var streamErrors by mutableStateOf<List<CinovaSourceError>>(emptyList())
        private set
    var streamStatusMessage by mutableStateOf<String?>(null)
        private set

    var nextEpisodePrompt by mutableStateOf<NextEpisodePrompt?>(null)
        private set

    fun clearCaches() {
        cancelAllJobs()
        detailsCache.clear()
        seasonsCache.clear()
        resolvedMedia = null
        seasons = emptyList()
        episodes = emptyList()
        clearStreams()
    }

    fun open(newTarget: MediaDetailsTarget) {
        cancelAllJobs()
        val gen = ++generation
        target = newTarget
        resolvedMedia = detailsCache[newTarget.stableMediaId] ?: newTarget.primaryMedia
        seasons = seasonsCache[newTarget.stableMediaId].orEmpty()
        selectedSeasonNumber = seasons.firstOrNull { it.number > 0 }?.number ?: seasons.firstOrNull()?.number
        episodes = seasons.firstOrNull { it.number == selectedSeasonNumber }?.episodes.orEmpty()
        detailsError = null
        clearStreams()

        val media = newTarget.primaryMedia ?: return
        val orchestrator = orchestratorProvider()
        val isSeries = newTarget.mediaType == CinovaMediaType.SERIES || newTarget.mediaType == CinovaMediaType.ANIME

        val cachedDetails = detailsCache[newTarget.stableMediaId]
        val cachedSeasons = seasonsCache[newTarget.stableMediaId]
        if (cachedDetails != null && (!isSeries || cachedSeasons != null)) {
            return
        }

        isLoadingDetails = true
        detailsJob = scope.launch {
            val enriched = orchestrator.collectMediaDetails(media)
            if (gen != generation) return@launch
            detailsCache[newTarget.stableMediaId] = enriched
            resolvedMedia = enriched

            if (isSeries) {
                val loadedSeasons = orchestrator.collectSeasons(enriched)
                if (gen != generation) return@launch
                if (loadedSeasons.isNotEmpty()) {
                    seasonsCache[newTarget.stableMediaId] = loadedSeasons
                    seasons = loadedSeasons
                    val defaultSeason = loadedSeasons.firstOrNull { it.number > 0 }?.number
                        ?: loadedSeasons.first().number
                    selectedSeasonNumber = defaultSeason
                    episodes = loadedSeasons.firstOrNull { it.number == defaultSeason }?.episodes.orEmpty()
                }
            }
            isLoadingDetails = false
        }
    }

    fun selectSeason(seasonNumber: Int) {
        selectedSeasonNumber = seasonNumber
        episodes = seasons.firstOrNull { it.number == seasonNumber }?.episodes.orEmpty()
    }

    fun buildMovieQuery(): CinovaSearchQuery? {
        val tgt = target ?: return null
        val meta = resolvedMedia?.metadata
        val title = meta?.title?.ifBlank { tgt.fallbackTitle } ?: tgt.fallbackTitle
        if (title.isBlank()) return null
        val imdbId = listOfNotNull(tgt.primaryMedia?.id, tgt.stableMediaId)
            .firstOrNull { it.startsWith("tt") }
        return CinovaSearchQuery(
            text = title,
            mediaType = tgt.mediaType,
            language = meta?.language ?: tgt.language,
            imdbId = imdbId,
            year = meta?.year ?: tgt.year,
            originalTitle = meta?.originalTitle ?: tgt.originalTitle,
            alternativeTitles = meta?.alternativeTitles ?: tgt.alternativeTitles,
        )
    }

    fun buildEpisodeQuery(seasonNumber: Int, episodeNumber: Int, episodeTitle: String? = null): CinovaSearchQuery? {
        val tgt = target ?: return null
        val meta = resolvedMedia?.metadata
        val title = meta?.title?.ifBlank { tgt.fallbackTitle } ?: tgt.fallbackTitle
        if (title.isBlank()) return null
        val imdbId = listOfNotNull(tgt.primaryMedia?.id, tgt.stableMediaId)
            .firstOrNull { it.startsWith("tt") }
        return CinovaSearchQuery(
            text = title,
            mediaType = tgt.mediaType,
            language = meta?.language ?: tgt.language,
            imdbId = imdbId,
            year = meta?.year ?: tgt.year,
            season = seasonNumber,
            episode = episodeNumber,
            episodeTitle = episodeTitle,
            originalTitle = meta?.originalTitle ?: tgt.originalTitle,
            alternativeTitles = meta?.alternativeTitles ?: tgt.alternativeTitles,
        )
    }

    fun findMovieStreams() {
        val query = buildMovieQuery() ?: return
        startStreamDiscovery(
            query = query,
            group = SourceStreamGroup(queryLabel = query.text, isEpisode = false),
        )
    }

    fun findEpisodeStreams(episode: CinovaEpisode) {
        val query = buildEpisodeQuery(episode.seasonNumber, episode.number, episode.title) ?: return
        startStreamDiscovery(
            query = query,
            group = SourceStreamGroup(
                queryLabel = "${query.text} · S${episode.seasonNumber} E${episode.number}",
                isEpisode = true,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.number,
                episodeTitle = episode.title,
            ),
            episodeDirectId = episode.id.takeIf { it.isNotBlank() && it != target?.stableMediaId },
        )
    }

    fun retryStreams() {
        val grp = activeStreamGroup ?: return
        if (grp.isEpisode && grp.seasonNumber != null && grp.episodeNumber != null) {
            val q = buildEpisodeQuery(grp.seasonNumber, grp.episodeNumber, grp.episodeTitle) ?: return
            val ep = episodes.firstOrNull { it.seasonNumber == grp.seasonNumber && it.number == grp.episodeNumber }
            startStreamDiscovery(q, grp, episodeDirectId = ep?.id)
        } else {
            findMovieStreams()
        }
    }

    fun cancelStreams() {
        streamsJob?.cancel()
        isSearchingStreams = false
    }

    fun clearStreams() {
        streamsJob?.cancel()
        activeStreamGroup = null
        isSearchingStreams = false
        discoveredStreams = emptyList()
        streamErrors = emptyList()
        streamStatusMessage = null
    }

    private fun startStreamDiscovery(
        query: CinovaSearchQuery,
        group: SourceStreamGroup,
        episodeDirectId: String? = null,
    ) {
        streamsJob?.cancel()
        activeStreamGroup = group
        discoveredStreams = emptyList()
        streamErrors = emptyList()
        streamStatusMessage = null
        val orchestrator = orchestratorProvider()
        val activeCount = orchestrator.activeSources().count { it.capabilities.supportsSearch || it.capabilities.supportsStreams }
        if (activeCount == 0) {
            streamStatusMessage = "No active streaming sources registered. Enable ecosystems in Settings → Developer Options or add a source in Addons & Cast (Ctrl+9)."
            return
        }
        val gen = generation
        val tgt = target
        val media = resolvedMedia ?: tgt?.primaryMedia
        isSearchingStreams = true
        streamsJob = scope.launch {
            val seenStreamUrls = linkedSetOf<String>()
            val accumulated = mutableListOf<CinovaStream>()
            val errors = mutableListOf<CinovaSourceError>()

            // 1. Direct stream lookup using provider-native IDs (no TMDB required).
            val directIds = buildList {
                episodeDirectId?.takeIf { it.isNotBlank() }?.let(::add)
                media?.id?.takeIf { it.isNotBlank() }?.let(::add)
                tgt?.alternateSources?.forEach { (_, altUrl) ->
                    if (altUrl.isNotBlank()) add(altUrl)
                }
                tgt?.stableMediaId?.takeIf { it.startsWith("tt") }?.let(::add)
            }.distinct()

            for (directId in directIds) {
                val (directStreams, directErrs) = orchestrator.collectStreams(
                    id = directId,
                    type = query.mediaType ?: CinovaMediaType.MOVIE,
                    season = query.season,
                    episode = query.episode,
                )
                if (gen != generation) return@launch
                directStreams.forEach { s -> if (seenStreamUrls.add(s.url)) accumulated += s }
                errors += directErrs
                discoveredStreams = accumulated.toList()
                streamErrors = errors.toList()
            }

            // 2. Search-based discovery across all active search-capable providers.
            orchestrator.search(query).collect { event ->
                if (gen != generation) return@collect
                when (event) {
                    is OrchestratedSearchEvent.PartialResult -> {
                        event.result.error?.let { errors += it }
                        val firstMatch = event.result.items.firstOrNull()
                        if (firstMatch != null) {
                            val (found, errs) = orchestrator.collectStreams(
                                id = firstMatch.id,
                                type = query.mediaType ?: firstMatch.type,
                                season = query.season,
                                episode = query.episode,
                            )
                            if (gen != generation) return@collect
                            found.forEach { s -> if (seenStreamUrls.add(s.url)) accumulated += s }
                            errors += errs
                            discoveredStreams = accumulated.toList()
                            streamErrors = errors.toList()
                        }
                    }
                    is OrchestratedSearchEvent.Completed -> Unit
                }
            }

            if (gen == generation) {
                isSearchingStreams = false
                if (accumulated.isEmpty()) {
                    streamStatusMessage = if (errors.isNotEmpty()) {
                        "No streams returned. Some sources failed."
                    } else {
                        "No playable streams found for ${group.queryLabel}."
                    }
                }
            }
        }
    }

    fun onPlaybackEnded(metadata: PlaybackMetadata) {
        if (!metadata.isEpisode) return
        val parsed = parseEpisodeData(metadata.episodeData) ?: return
        val (seriesId, curSeason, curEp) = parsed
        val seriesSeasons = seasonsCache[seriesId].orEmpty()
        if (seriesSeasons.isEmpty()) return

        val currentSeasonObj = seriesSeasons.firstOrNull { it.number == curSeason }
        val nextInSame = currentSeasonObj?.episodes?.firstOrNull { it.number > curEp }
        val nextEp = nextInSame ?: seriesSeasons
            .sortedBy { it.number }
            .firstOrNull { it.number > curSeason }
            ?.episodes
            ?.minByOrNull { it.number }
            ?: return

        nextEpisodePrompt = NextEpisodePrompt(
            seriesId = seriesId,
            seriesTitle = metadata.title,
            nextSeason = nextEp.seasonNumber,
            nextEpisode = nextEp.number,
            nextTitle = nextEp.title,
        )
    }

    fun dismissNextEpisodePrompt() {
        nextEpisodePrompt = null
    }

    fun cancelAllJobs() {
        detailsJob?.cancel()
        streamsJob?.cancel()
        isLoadingDetails = false
        isSearchingStreams = false
    }

    companion object {
        private val EP_DATA_REGEX = Regex("""^(.+):s(\d+):e(\d+)$""")

        fun fromMedia(media: CinovaMedia): MediaDetailsTarget = MediaDetailsTarget(
            stableMediaId = CinovaMediaIdentity.stableId(media),
            mediaType = media.type,
            fallbackTitle = media.metadata.title,
            fallbackPosterUrl = media.metadata.posterUrl,
            fallbackDescription = media.metadata.description,
            year = media.metadata.year,
            rating = media.metadata.rating,
            genres = media.metadata.genres,
            language = media.metadata.language,
            originalTitle = media.metadata.originalTitle,
            alternativeTitles = media.metadata.alternativeTitles,
            primaryMedia = media,
            alternateSources = media.alternateSources,
        )

        fun parseTarget(item: DesktopMediaItem): MediaDetailsTarget {
            item.mediaRef?.let { return fromMedia(it) }
            val isSeries = item.category.equals("Series", ignoreCase = true) ||
                item.category.equals("Anime", ignoreCase = true) ||
                item.badge.equals("TV", ignoreCase = true) ||
                (item.badge.startsWith("S", ignoreCase = true) && item.badge.contains(" E", ignoreCase = true))
            val mediaType = when {
                item.category.equals("Anime", ignoreCase = true) -> CinovaMediaType.ANIME
                isSeries -> CinovaMediaType.SERIES
                else -> CinovaMediaType.MOVIE
            }
            val cleanId = item.id.trim().ifBlank {
                CinovaMediaIdentity.normalizeTitle(item.title).replace(' ', '-')
            }
            return MediaDetailsTarget(
                stableMediaId = cleanId,
                mediaType = mediaType,
                fallbackTitle = item.title,
                fallbackPosterUrl = item.posterUrl,
                fallbackDescription = item.description,
                year = item.year.takeIf { it > 0 },
                rating = item.rating.takeIf { it != "—" && it.isNotBlank() },
            )
        }

        fun parseEpisodeData(episodeData: String?): Triple<String, Int, Int>? {
            val m = EP_DATA_REGEX.matchEntire(episodeData?.trim().orEmpty()) ?: return null
            val seriesId = m.groupValues[1].takeIf { it.isNotBlank() } ?: return null
            val season = m.groupValues[2].toIntOrNull() ?: return null
            val ep = m.groupValues[3].toIntOrNull() ?: return null
            return Triple(seriesId, season, ep)
        }
    }
}
