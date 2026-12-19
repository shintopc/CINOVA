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
        fetchList(apiKey, "/configuration", fallbackType = null, expectList = false).map { Unit }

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

    private suspend fun fetchList(
        apiKey: String,
        path: String,
        fallbackType: CinovaMediaType?,
        expectList: Boolean = true,
    ): Result<List<CinovaMedia>> {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return Result.failure(IllegalStateException("TMDB API key is not configured."))
        }
        val encoded = URLEncoder.encode(cleanKey, Charsets.UTF_8)
        val url = "${baseUrl.trimEnd('/')}$path?api_key=$encoded&language=en-US&page=1"
        return when (val res = httpClient.getText(url)) {
            is NetworkResult.Failure -> {
                val safeMsg = res.error.toString().replace(cleanKey, "***")
                Result.failure(IllegalStateException("TMDB request failed: $safeMsg"))
            }
            is NetworkResult.Success -> {
                if (!expectList) return Result.success(emptyList())
                val results = runCatching { JSONObject(res.value).optJSONArray("results") }.getOrNull()
                    ?: JSONArray()
                Result.success(parseResults(results, fallbackType))
            }
        }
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
