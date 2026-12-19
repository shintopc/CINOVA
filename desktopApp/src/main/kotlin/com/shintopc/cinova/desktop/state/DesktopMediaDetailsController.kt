package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.sources.discovery.NextEpisodeRef
import com.shintopc.cinova.sources.discovery.TmdbDesktopClient
import com.shintopc.cinova.sources.discovery.TmdbEpisodeDetail
import com.shintopc.cinova.sources.discovery.TmdbMovieDetails
import com.shintopc.cinova.sources.discovery.TmdbNextEpisodeHelper
import com.shintopc.cinova.sources.discovery.TmdbSeriesDetails
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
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

data class MediaDetailsTarget(
    val tmdbId: Int,
    val mediaType: CinovaMediaType,
    val fallbackTitle: String = "",
    val fallbackPosterUrl: String? = null,
) {
    val stableMediaId: String
        get() = "tmdb:${if (mediaType == CinovaMediaType.SERIES) "tv" else "movie"}:$tmdbId"
}

data class NextEpisodePrompt(
    val seriesId: Int,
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

@Stable
class DesktopMediaDetailsController(
    private val tmdbClientProvider: () -> TmdbDesktopClient,
    private val apiKeyProvider: () -> String,
    private val orchestratorProvider: () -> CinovaSourceOrchestrator,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val isTmdbEnabledProvider: () -> Boolean = { true },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val movieCache = mutableMapOf<Int, TmdbMovieDetails>()
    private val seriesCache = mutableMapOf<Int, TmdbSeriesDetails>()
    private val seasonCache = mutableMapOf<Pair<Int, Int>, List<TmdbEpisodeDetail>>()

    private var detailsJob: Job? = null
    private var seasonJob: Job? = null
    private var streamsJob: Job? = null
    private var generation = 0L

    var target by mutableStateOf<MediaDetailsTarget?>(null)
        private set
    var movieDetails by mutableStateOf<TmdbMovieDetails?>(null)
        private set
    var seriesDetails by mutableStateOf<TmdbSeriesDetails?>(null)
        private set
    var selectedSeasonNumber by mutableStateOf<Int?>(null)
        private set
    var episodes by mutableStateOf<List<TmdbEpisodeDetail>>(emptyList())
        private set

    var isLoadingDetails by mutableStateOf(false)
        private set
    var isLoadingSeason by mutableStateOf(false)
        private set
    var detailsError by mutableStateOf<String?>(null)
        private set
    var seasonError by mutableStateOf<String?>(null)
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
        movieCache.clear()
        seriesCache.clear()
        seasonCache.clear()
        movieDetails = null
        seriesDetails = null
        episodes = emptyList()
        clearStreams()
    }

    fun open(newTarget: MediaDetailsTarget) {
        cancelAllJobs()
        val gen = ++generation
        target = newTarget
        movieDetails = null
        seriesDetails = null
        selectedSeasonNumber = null
        episodes = emptyList()
        detailsError = null
        seasonError = null
        clearStreams()

        if (!isTmdbEnabledProvider()) {
            detailsError = "TMDB Discovery is disabled. Enable it in Settings → Developer Options."
            return
        }

        val key = apiKeyProvider()
        if (key.isBlank()) {
            detailsError = "Configure a TMDB API key in Settings → General to load full details."
            return
        }

        if (newTarget.mediaType == CinovaMediaType.SERIES) {
            seriesCache[newTarget.tmdbId]?.let { cached ->
                seriesDetails = cached
                val defaultSeason = cached.seasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                    ?: cached.seasons.firstOrNull()?.seasonNumber
                if (defaultSeason != null) selectSeason(defaultSeason)
                return
            }
            isLoadingDetails = true
            detailsJob = scope.launch {
                val res = tmdbClientProvider().seriesDetails(key, newTarget.tmdbId)
                if (gen != generation) return@launch
                res.onSuccess { details ->
                    seriesCache[newTarget.tmdbId] = details
                    seriesDetails = details
                    val defaultSeason = details.seasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                        ?: details.seasons.firstOrNull()?.seasonNumber
                    if (defaultSeason != null) selectSeason(defaultSeason)
                }.onFailure { err ->
                    detailsError = err.message ?: "Failed to load series details."
                }
                isLoadingDetails = false
            }
        } else {
            movieCache[newTarget.tmdbId]?.let { cached ->
                movieDetails = cached
                return
            }
            isLoadingDetails = true
            detailsJob = scope.launch {
                val res = tmdbClientProvider().movieDetails(key, newTarget.tmdbId)
                if (gen != generation) return@launch
                res.onSuccess { details ->
                    movieCache[newTarget.tmdbId] = details
                    movieDetails = details
                }.onFailure { err ->
                    detailsError = err.message ?: "Failed to load movie details."
                }
                isLoadingDetails = false
            }
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val currentSeries = target?.takeIf { it.mediaType == CinovaMediaType.SERIES } ?: return
        selectedSeasonNumber = seasonNumber
        seasonError = null
        seasonJob?.cancel()

        if (!isTmdbEnabledProvider()) {
            episodes = emptyList()
            seasonError = "TMDB Discovery is disabled. Enable it in Settings → Developer Options."
            return
        }

        val cacheKey = currentSeries.tmdbId to seasonNumber
        seasonCache[cacheKey]?.let { cached ->
            episodes = cached
            isLoadingSeason = false
            return
        }

        val key = apiKeyProvider()
        if (key.isBlank()) {
            seasonError = "TMDB API key is not configured."
            return
        }

        val gen = generation
        isLoadingSeason = true
        episodes = emptyList()
        seasonJob = scope.launch {
            val res = tmdbClientProvider().seasonEpisodes(key, currentSeries.tmdbId, seasonNumber)
            if (gen != generation || selectedSeasonNumber != seasonNumber) return@launch
            res.onSuccess { list ->
                seasonCache[cacheKey] = list
                episodes = list
            }.onFailure { err ->
                seasonError = err.message ?: "Failed to load season $seasonNumber episodes."
            }
            isLoadingSeason = false
        }
    }

    fun buildMovieQuery(): CinovaSearchQuery? {
        val movie = movieDetails
        val tgt = target ?: return null
        val title = movie?.title?.ifBlank { tgt.fallbackTitle } ?: tgt.fallbackTitle
        if (title.isBlank()) return null
        return CinovaSearchQuery(
            text = title,
            mediaType = CinovaMediaType.MOVIE,
            tmdbId = tgt.tmdbId,
            imdbId = movie?.imdbId,
            year = movie?.releaseDate?.take(4)?.toIntOrNull(),
        )
    }

    fun buildEpisodeQuery(seasonNumber: Int, episodeNumber: Int, episodeTitle: String? = null): CinovaSearchQuery? {
        val series = seriesDetails
        val tgt = target ?: return null
        val title = series?.title?.ifBlank { tgt.fallbackTitle } ?: tgt.fallbackTitle
        if (title.isBlank()) return null
        return CinovaSearchQuery(
            text = title,
            mediaType = CinovaMediaType.SERIES,
            tmdbId = tgt.tmdbId,
            imdbId = series?.imdbId,
            year = series?.firstAirDate?.take(4)?.toIntOrNull(),
            season = seasonNumber,
            episode = episodeNumber,
            episodeTitle = episodeTitle,
        )
    }

    fun findMovieStreams() {
        val query = buildMovieQuery() ?: return
        startStreamDiscovery(
            query = query,
            group = SourceStreamGroup(queryLabel = query.text, isEpisode = false),
        )
    }

    fun findEpisodeStreams(episode: TmdbEpisodeDetail) {
        val query = buildEpisodeQuery(episode.seasonNumber, episode.episodeNumber, episode.name) ?: return
        startStreamDiscovery(
            query = query,
            group = SourceStreamGroup(
                queryLabel = "${query.text} · S${episode.seasonNumber} E${episode.episodeNumber}",
                isEpisode = true,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                episodeTitle = episode.name,
            ),
        )
    }

    fun retryStreams() {
        val grp = activeStreamGroup ?: return
        if (grp.isEpisode && grp.seasonNumber != null && grp.episodeNumber != null) {
            val q = buildEpisodeQuery(grp.seasonNumber, grp.episodeNumber, grp.episodeTitle) ?: return
            startStreamDiscovery(q, grp)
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

    private fun startStreamDiscovery(query: CinovaSearchQuery, group: SourceStreamGroup) {
        streamsJob?.cancel()
        activeStreamGroup = group
        discoveredStreams = emptyList()
        streamErrors = emptyList()
        streamStatusMessage = null
        val orchestrator = orchestratorProvider()
        val activeCount = orchestrator.activeSources().count { it.capabilities.supportsSearch || it.capabilities.supportsStreams }
        if (activeCount == 0) {
            streamStatusMessage = "No active streaming sources registered. Add a Stremio addon or plugin in Addons & Cast (Ctrl+9)."
            return
        }
        val gen = generation
        isSearchingStreams = true
        streamsJob = scope.launch {
            val seenStreamUrls = linkedSetOf<String>()
            val accumulated = mutableListOf<CinovaStream>()
            val errors = mutableListOf<CinovaSourceError>()

            // 1. Direct ID lookup on stream-capable sources (e.g., Stremio imdb/tmdb IDs)
            val directId = query.imdbId ?: query.tmdbId?.let { "tmdb:$it" }
            if (!directId.isNullOrBlank()) {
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

            // 2. Search-based discovery across active providers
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
        val series = seriesCache[parsed.first] ?: return
        val seasonEps = seasonCache[parsed.first to parsed.second].orEmpty()
        val next: NextEpisodeRef = TmdbNextEpisodeHelper.findNextEpisode(
            seasons = series.seasons,
            currentSeason = parsed.second,
            currentEpisode = parsed.third,
            currentSeasonEpisodes = seasonEps,
        ) ?: return
        nextEpisodePrompt = NextEpisodePrompt(
            seriesId = series.id,
            seriesTitle = series.title,
            nextSeason = next.seasonNumber,
            nextEpisode = next.episodeNumber,
            nextTitle = next.title,
        )
    }

    fun dismissNextEpisodePrompt() {
        nextEpisodePrompt = null
    }

    fun cancelAllJobs() {
        detailsJob?.cancel()
        seasonJob?.cancel()
        streamsJob?.cancel()
        isLoadingDetails = false
        isLoadingSeason = false
        isSearchingStreams = false
    }

    companion object {
        private val TMDB_MOVIE_REGEX = Regex("""^tmdb:(?:movie:)?(\d+)$""")
        private val TMDB_TV_REGEX = Regex("""^tmdb:tv:(\d+)(?::s\d+:e\d+)?$""")
        private val EP_DATA_REGEX = Regex("""^tmdb:tv:(\d+):s(\d+):e(\d+)$""")

        fun parseTarget(item: DesktopMediaItem): MediaDetailsTarget? {
            val id = item.id.trim()
            TMDB_TV_REGEX.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()?.let { tmdbId ->
                return MediaDetailsTarget(tmdbId, CinovaMediaType.SERIES, item.title, item.posterUrl)
            }
            val isSeries = item.category.equals("Series", ignoreCase = true) ||
                item.badge.equals("TV", ignoreCase = true) ||
                item.badge.startsWith("S", ignoreCase = true) && item.badge.contains(" E", ignoreCase = true)
            TMDB_MOVIE_REGEX.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()?.let { tmdbId ->
                return MediaDetailsTarget(
                    tmdbId = tmdbId,
                    mediaType = if (isSeries) CinovaMediaType.SERIES else CinovaMediaType.MOVIE,
                    fallbackTitle = item.title,
                    fallbackPosterUrl = item.posterUrl,
                )
            }
            return null
        }

        fun parseEpisodeData(episodeData: String?): Triple<Int, Int, Int>? {
            val m = EP_DATA_REGEX.matchEntire(episodeData?.trim().orEmpty()) ?: return null
            val seriesId = m.groupValues[1].toIntOrNull() ?: return null
            val season = m.groupValues[2].toIntOrNull() ?: return null
            val ep = m.groupValues[3].toIntOrNull() ?: return null
            return Triple(seriesId, season, ep)
        }
    }
}
