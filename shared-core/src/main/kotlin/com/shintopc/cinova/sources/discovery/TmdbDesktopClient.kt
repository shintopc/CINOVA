package com.shintopc.cinova.sources.discovery

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.NetworkResult
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class TmdbCastMember(
    val name: String,
    val character: String = "",
    val profileUrl: String? = null,
)

data class TmdbSeasonSummary(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val posterUrl: String? = null,
    val airDate: String = "",
    val overview: String = "",
)

data class TmdbEpisodeDetail(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String = "",
    val airDate: String = "",
    val runtimeMinutes: Int? = null,
    val stillUrl: String? = null,
    val rating: String? = null,
)

data class TmdbMovieDetails(
    val id: Int,
    val imdbId: String? = null,
    val title: String,
    val originalTitle: String = "",
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val releaseDate: String = "",
    val runtimeMinutes: Int? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val originalLanguage: String = "",
    val certification: String? = null,
    val productionCompanies: List<String> = emptyList(),
    val cast: List<TmdbCastMember> = emptyList(),
    val similar: List<CinovaMedia> = emptyList(),
    val recommendations: List<CinovaMedia> = emptyList(),
)

data class TmdbSeriesDetails(
    val id: Int,
    val imdbId: String? = null,
    val title: String,
    val originalTitle: String = "",
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val firstAirDate: String = "",
    val lastAirDate: String = "",
    val numberOfSeasons: Int = 0,
    val numberOfEpisodes: Int = 0,
    val status: String = "",
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val originalLanguage: String = "",
    val seasons: List<TmdbSeasonSummary> = emptyList(),
    val cast: List<TmdbCastMember> = emptyList(),
    val similar: List<CinovaMedia> = emptyList(),
    val recommendations: List<CinovaMedia> = emptyList(),
)

data class NextEpisodeRef(
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String = "Episode $episodeNumber",
)

object TmdbNextEpisodeHelper {
    /**
     * Resolves the next episode after `(currentSeason, currentEpisode)`.
     * Returns the next episode in the same season if present; otherwise episode 1 of the next
     * regular season (skipping season 0 specials); otherwise `null` at the series finale.
     */
    fun findNextEpisode(
        seasons: List<TmdbSeasonSummary>,
        currentSeason: Int,
        currentEpisode: Int,
        currentSeasonEpisodes: List<TmdbEpisodeDetail> = emptyList(),
    ): NextEpisodeRef? {
        if (currentSeason < 0 || currentEpisode <= 0) return null
        val sortedCurrent = currentSeasonEpisodes
            .filter { it.seasonNumber == currentSeason && it.episodeNumber > currentEpisode }
            .sortedBy { it.episodeNumber }
        if (sortedCurrent.isNotEmpty()) {
            val next = sortedCurrent.first()
            return NextEpisodeRef(next.seasonNumber, next.episodeNumber, next.name.ifBlank { "Episode ${next.episodeNumber}" })
        }
        val currentSummary = seasons.firstOrNull { it.seasonNumber == currentSeason }
        if (currentSeasonEpisodes.isEmpty() && currentSummary != null && currentEpisode < currentSummary.episodeCount) {
            return NextEpisodeRef(currentSeason, currentEpisode + 1, "Episode ${currentEpisode + 1}")
        }
        val nextSeason = seasons
            .filter { it.seasonNumber > currentSeason && it.seasonNumber > 0 && it.episodeCount > 0 }
            .minByOrNull { it.seasonNumber }
            ?: return null
        return NextEpisodeRef(nextSeason.seasonNumber, 1, "Episode 1")
    }
}

/**
 * Pure-JVM TMDB v3 discovery client. Never embeds an API key; callers must supply a user-configured
 * key or environment variable. Never includes the API key in error messages.
 */
class TmdbDesktopClient(
    private val httpClient: HttpClientProvider,
    private val baseUrl: String = "https://api.themoviedb.org/3",
    private val imageBase: String = "https://image.tmdb.org/t/p/w500",
    private val backdropBase: String = "https://image.tmdb.org/t/p/w1280",
) {
    suspend fun validateKey(apiKey: String): Result<Unit> =
        fetchJson(apiKey, "/configuration").map { Unit }

    suspend fun trending(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/trending/all/week", fallbackType = null)

    suspend fun trendingMovies(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/trending/movie/week", fallbackType = CinovaMediaType.MOVIE)

    suspend fun trendingSeries(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/trending/tv/week", fallbackType = CinovaMediaType.SERIES)

    suspend fun popularMovies(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/movie/popular", fallbackType = CinovaMediaType.MOVIE)

    suspend fun latestMovies(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/movie/now_playing", fallbackType = CinovaMediaType.MOVIE)

    suspend fun upcomingMovies(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/movie/upcoming", fallbackType = CinovaMediaType.MOVIE)

    suspend fun topRatedMovies(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/movie/top_rated", fallbackType = CinovaMediaType.MOVIE)

    suspend fun popularSeries(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/tv/popular", fallbackType = CinovaMediaType.SERIES)

    suspend fun topRatedSeries(apiKey: String): Result<List<CinovaMedia>> =
        fetchList(apiKey, "/tv/top_rated", fallbackType = CinovaMediaType.SERIES)

    suspend fun movieDetails(apiKey: String, movieId: Int): Result<TmdbMovieDetails> =
        fetchJson(apiKey, "/movie/$movieId", "append_to_response=external_ids,credits,similar,recommendations,release_dates")
            .map { o -> parseMovieDetails(o, movieId) }

    suspend fun seriesDetails(apiKey: String, seriesId: Int): Result<TmdbSeriesDetails> =
        fetchJson(apiKey, "/tv/$seriesId", "append_to_response=external_ids,credits,similar,recommendations")
            .map { o -> parseSeriesDetails(o, seriesId) }

    suspend fun seasonEpisodes(apiKey: String, seriesId: Int, seasonNumber: Int): Result<List<TmdbEpisodeDetail>> =
        fetchJson(apiKey, "/tv/$seriesId/season/$seasonNumber")
            .map { o -> parseEpisodes(o.optJSONArray("episodes") ?: JSONArray(), seasonNumber) }

    private suspend fun fetchList(
        apiKey: String,
        path: String,
        fallbackType: CinovaMediaType?,
        expectList: Boolean = true,
    ): Result<List<CinovaMedia>> = fetchJson(apiKey, path).map { o ->
        if (!expectList) return@map emptyList()
        parseResults(o.optJSONArray("results") ?: JSONArray(), fallbackType)
    }

    private suspend fun fetchJson(
        apiKey: String,
        path: String,
        extraQuery: String? = null,
    ): Result<JSONObject> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return Result.failure(IllegalStateException("TMDB API key is not configured."))
        }
        val encoded = URLEncoder.encode(cleanKey, Charsets.UTF_8)
        val suffix = if (extraQuery.isNullOrBlank()) "" else "&$extraQuery"
        val url = "${baseUrl.trimEnd('/')}$path?api_key=$encoded&language=en-US$suffix"
        return when (val res = httpClient.getText(url)) {
            is NetworkResult.Failure -> {
                val safeMsg = res.error.toString().replace(cleanKey, "***").replace(encoded, "***")
                Result.failure(IllegalStateException("TMDB request failed: $safeMsg"))
            }
            is NetworkResult.Success -> {
                runCatching { JSONObject(res.value) }
                    .onFailure { }
                    .fold(
                        onSuccess = { Result.success(it) },
                        onFailure = { err ->
                            val safe = (err.message ?: "Invalid JSON").replace(cleanKey, "***")
                            Result.failure(IllegalStateException("TMDB response parse error: $safe"))
                        },
                    )
            }
        }
    }

    private fun parseMovieDetails(o: JSONObject, fallbackId: Int): TmdbMovieDetails {
        val id = o.optInt("id", fallbackId).takeIf { it > 0 } ?: fallbackId
        val external = o.optJSONObject("external_ids")
        val imdbId = o.optString("imdb_id").ifBlank { external?.optString("imdb_id").orEmpty() }.ifBlank { null }
        val rating = o.optDouble("vote_average", 0.0).takeIf { it > 0.0 }?.let { "%.1f".format(it) }
        val genres = parseNames(o.optJSONArray("genres"))
        val companies = parseNames(o.optJSONArray("production_companies"))
        val cast = parseCast(o.optJSONObject("credits")?.optJSONArray("cast"))
        val similar = parseResults(o.optJSONObject("similar")?.optJSONArray("results") ?: JSONArray(), CinovaMediaType.MOVIE)
        val recs = parseResults(o.optJSONObject("recommendations")?.optJSONArray("results") ?: JSONArray(), CinovaMediaType.MOVIE)
        return TmdbMovieDetails(
            id = id,
            imdbId = imdbId,
            title = o.optString("title").ifBlank { o.optString("original_title") },
            originalTitle = o.optString("original_title"),
            overview = o.optString("overview"),
            posterUrl = o.optString("poster_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" },
            backdropUrl = o.optString("backdrop_path").takeIf { it.startsWith('/') }?.let { "$backdropBase$it" },
            releaseDate = o.optString("release_date"),
            runtimeMinutes = o.optInt("runtime", 0).takeIf { it > 0 },
            rating = rating,
            genres = genres,
            originalLanguage = o.optString("original_language"),
            certification = extractMovieCertification(o.optJSONObject("release_dates")),
            productionCompanies = companies,
            cast = cast,
            similar = similar,
            recommendations = recs,
        )
    }

    private fun parseSeriesDetails(o: JSONObject, fallbackId: Int): TmdbSeriesDetails {
        val id = o.optInt("id", fallbackId).takeIf { it > 0 } ?: fallbackId
        val external = o.optJSONObject("external_ids")
        val imdbId = external?.optString("imdb_id")?.ifBlank { null }
        val rating = o.optDouble("vote_average", 0.0).takeIf { it > 0.0 }?.let { "%.1f".format(it) }
        val seasonsArr = o.optJSONArray("seasons") ?: JSONArray()
        val seasons = buildList(seasonsArr.length()) {
            for (i in 0 until seasonsArr.length()) {
                val s = seasonsArr.optJSONObject(i) ?: continue
                add(
                    TmdbSeasonSummary(
                        seasonNumber = s.optInt("season_number", 0),
                        name = s.optString("name").ifBlank { "Season ${s.optInt("season_number", 0)}" },
                        episodeCount = s.optInt("episode_count", 0),
                        posterUrl = s.optString("poster_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" },
                        airDate = s.optString("air_date"),
                        overview = s.optString("overview"),
                    ),
                )
            }
        }
        return TmdbSeriesDetails(
            id = id,
            imdbId = imdbId,
            title = o.optString("name").ifBlank { o.optString("original_name") },
            originalTitle = o.optString("original_name"),
            overview = o.optString("overview"),
            posterUrl = o.optString("poster_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" },
            backdropUrl = o.optString("backdrop_path").takeIf { it.startsWith('/') }?.let { "$backdropBase$it" },
            firstAirDate = o.optString("first_air_date"),
            lastAirDate = o.optString("last_air_date"),
            numberOfSeasons = o.optInt("number_of_seasons", seasons.count { it.seasonNumber > 0 }),
            numberOfEpisodes = o.optInt("number_of_episodes", 0),
            status = o.optString("status"),
            rating = rating,
            genres = parseNames(o.optJSONArray("genres")),
            originalLanguage = o.optString("original_language"),
            seasons = seasons,
            cast = parseCast(o.optJSONObject("credits")?.optJSONArray("cast")),
            similar = parseResults(o.optJSONObject("similar")?.optJSONArray("results") ?: JSONArray(), CinovaMediaType.SERIES),
            recommendations = parseResults(o.optJSONObject("recommendations")?.optJSONArray("results") ?: JSONArray(), CinovaMediaType.SERIES),
        )
    }

    private fun parseEpisodes(arr: JSONArray, seasonNumber: Int): List<TmdbEpisodeDetail> =
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val epNum = e.optInt("episode_number", 0)
                if (epNum <= 0) continue
                val rating = e.optDouble("vote_average", 0.0).takeIf { it > 0.0 }?.let { "%.1f".format(it) }
                add(
                    TmdbEpisodeDetail(
                        seasonNumber = e.optInt("season_number", seasonNumber),
                        episodeNumber = epNum,
                        name = e.optString("name").ifBlank { "Episode $epNum" },
                        overview = e.optString("overview"),
                        airDate = e.optString("air_date"),
                        runtimeMinutes = e.optInt("runtime", 0).takeIf { it > 0 },
                        stillUrl = e.optString("still_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" },
                        rating = rating,
                    ),
                )
            }
        }

    private fun parseNames(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val name = arr.optJSONObject(i)?.optString("name").orEmpty().trim()
                if (name.isNotEmpty()) add(name)
            }
        }
    }

    private fun parseCast(arr: JSONArray?): List<TmdbCastMember> {
        if (arr == null) return emptyList()
        val limit = minOf(arr.length(), 20)
        return buildList(limit) {
            for (i in 0 until limit) {
                val c = arr.optJSONObject(i) ?: continue
                val name = c.optString("name").trim()
                if (name.isEmpty()) continue
                add(
                    TmdbCastMember(
                        name = name,
                        character = c.optString("character").trim(),
                        profileUrl = c.optString("profile_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" },
                    ),
                )
            }
        }
    }

    private fun extractMovieCertification(releaseDates: JSONObject?): String? {
        val results = releaseDates?.optJSONArray("results") ?: return null
        val us = (0 until results.length())
            .mapNotNull { results.optJSONObject(it) }
            .firstOrNull { it.optString("iso_3166_1").equals("US", ignoreCase = true) }
            ?: return null
        val dates = us.optJSONArray("release_dates") ?: return null
        for (i in 0 until dates.length()) {
            val cert = dates.optJSONObject(i)?.optString("certification").orEmpty().trim()
            if (cert.isNotEmpty()) return cert
        }
        return null
    }

    private fun parseResults(arr: JSONArray, fallbackType: CinovaMediaType?): List<CinovaMedia> =
        buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optInt("id", 0).takeIf { it > 0 }?.toString() ?: continue
                val mediaType = when (o.optString("media_type").lowercase()) {
                    "tv" -> CinovaMediaType.SERIES
                    "movie" -> CinovaMediaType.MOVIE
                    else -> fallbackType ?: CinovaMediaType.MOVIE
                }
                val title = o.optString("title").ifBlank { o.optString("name") }.takeIf { it.isNotBlank() } ?: continue
                val date = o.optString("release_date").ifBlank { o.optString("first_air_date") }
                val year = date.take(4).toIntOrNull()
                val rating = o.optDouble("vote_average", 0.0).takeIf { it > 0.0 }?.let { "%.1f".format(it) }
                val poster = o.optString("poster_path").takeIf { it.startsWith('/') }?.let { "$imageBase$it" }
                val backdrop = o.optString("backdrop_path").takeIf { it.startsWith('/') }?.let { "$backdropBase$it" }
                add(
                    CinovaMedia(
                        id = "tmdb:$id",
                        sourceId = "tmdb",
                        ecosystem = CinovaEcosystem.CINOVA_NATIVE,
                        type = mediaType,
                        metadata = CinovaMediaMetadata(
                            title = title,
                            description = o.optString("overview"),
                            posterUrl = poster,
                            backdropUrl = backdrop,
                            year = year,
                            rating = rating,
                        ),
                        url = "tmdb:${if (mediaType == CinovaMediaType.SERIES) "tv" else "movie"}:$id",
                    ),
                )
            }
        }
}
