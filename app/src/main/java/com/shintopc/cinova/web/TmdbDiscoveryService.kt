/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.cache.DataCache
import com.shintopc.cinova.network.NetworkClient
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Host-side TMDB v3 discovery, metadata, genre, and search service for CINOVA Web.
 * Keeps TMDB credentials strictly on the Android host, caches responses in memory and DataCache
 * (stale-while-revalidate), and coalesces concurrent duplicate requests.
 */
object TmdbDiscoveryService {
    private const val DEFAULT_BASE_URL = "https://api.themoviedb.org/3"
    private const val IMG_POSTER_BASE = "https://image.tmdb.org/t/p/w342"
    private const val IMG_BACKDROP_BASE = "https://image.tmdb.org/t/p/w780"
    private const val CACHE_NS = "tmdb_web"
    private const val FRESH_TTL_MS = 30L * 60_000L
    private const val GENRE_TTL_MS = 6L * 3600_000L
    private const val STALE_TTL_MS = 24L * 3600_000L

    private val JSON = Json { ignoreUnknownKeys = true }

    data class SectionDef(
        val key: String,
        val title: String,
        val mediaType: String,
        val language: String? = null,
    )

    val HOME_SECTIONS = listOf(
        SectionDef("trending_movies", "Trending Movies", "movie"),
        SectionDef("popular_movies", "Popular Movies", "movie"),
        SectionDef("latest_en", "Latest English Movies", "movie", "en"),
        SectionDef("latest_hi", "Latest Hindi Movies", "movie", "hi"),
        SectionDef("latest_ml", "Latest Malayalam Movies", "movie", "ml"),
        SectionDef("latest_ta", "Latest Tamil Movies", "movie", "ta"),
        SectionDef("now_playing", "Now Playing", "movie"),
        SectionDef("upcoming", "Upcoming Movies", "movie"),
        SectionDef("top_rated", "Top Rated Movies", "movie"),
        SectionDef("popular_tv", "Popular TV Shows", "tv"),
        SectionDef("trending_tv", "Trending TV Shows", "tv"),
        SectionDef("popular_anime", "Popular Anime & Animation", "tv"),
    )

    data class CacheEntry(
        val body: JsonObject,
        val cachedAtMs: Long,
    )

    sealed interface TmdbResult {
        data class Ok(val data: JsonObject, val fromCache: Boolean, val stale: Boolean) : TmdbResult
        data class Error(val code: String, val message: String, val status: Int = 502) : TmdbResult
    }

    private val memoryCache = ConcurrentHashMap<String, CacheEntry>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<TmdbResult>>()

    @Volatile internal var baseUrlOverride: String? = null
    @Volatile internal var clientOverride: OkHttpClient? = null
    @Volatile internal var tokenOverride: String? = null

    fun resolveCredential(context: Context?): String {
        tokenOverride?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        if (context != null) {
            OnlineSettings.init(context.applicationContext)
            OnlineSettings.tmdbKey.value.takeIf { it.isNotBlank() }?.let { return it.trim() }
        }
        return BuildConfig.TMDB_API_KEY.trim()
    }

    fun isConfigured(context: Context?): Boolean = resolveCredential(context).isNotBlank()

    fun clearCache() {
        memoryCache.clear()
    }

    suspend fun getSection(
        context: Context?,
        key: String,
        page: Int = 1,
        forceRefresh: Boolean = false,
        includeAdult: Boolean = false,
    ): TmdbResult {
        val def = HOME_SECTIONS.firstOrNull { it.key == key }
            ?: return TmdbResult.Error("UNKNOWN_SECTION", "Unknown TMDB section: $key", 400)
        val today = LocalDate.now().toString()
        val (path, params) = sectionEndpoint(key, page, today, includeAdult)
        val cacheKey = "sec:$key:p$page:a$includeAdult"
        return fetchCached(context, cacheKey, path, params, FRESH_TTL_MS, forceRefresh) { raw ->
            normalizePageResponse(raw, def.mediaType, def.key, def.title)
        }
    }

    fun getCachedSectionOnly(key: String, page: Int = 1, includeAdult: Boolean = false): CacheEntry? {
        val cacheKey = "sec:$key:p$page:a$includeAdult"
        return readCache(cacheKey, STALE_TTL_MS)
    }

    suspend fun getGenres(context: Context?, mediaType: String = "movie"): TmdbResult {
        val mt = if (mediaType == "tv") "tv" else "movie"
        return fetchCached(context, "genres:$mt", "/genre/$mt/list", emptyMap(), GENRE_TTL_MS, false) { raw ->
            buildJsonObject {
                put("mediaType", mt)
                put("genres", raw["genres"] ?: JsonArray(emptyList()))
            }
        }
    }

    suspend fun discover(
        context: Context?,
        mediaType: String = "movie",
        genreId: Int? = null,
        language: String? = null,
        year: Int? = null,
        minRating: Double? = null,
        sortBy: String = "popularity.desc",
        page: Int = 1,
        includeAdult: Boolean = false,
        forceRefresh: Boolean = false,
    ): TmdbResult {
        val mt = if (mediaType == "tv") "tv" else "movie"
        val normalizedSort = when (sortBy) {
            "rating", "vote_average.desc" -> "vote_average.desc"
            "release_date", "primary_release_date.desc", "first_air_date.desc" ->
                if (mt == "tv") "first_air_date.desc" else "primary_release_date.desc"
            else -> "popularity.desc"
        }
        val params = buildMap<String, String> {
            put("page", page.coerceAtLeast(1).toString())
            put("sort_by", normalizedSort)
            put("include_adult", includeAdult.toString())
            if (genreId != null && genreId > 0) put("with_genres", genreId.toString())
            if (!language.isNullOrBlank() && language != "all") put("with_original_language", language.lowercase())
            if (year != null && year in 1900..2100) {
                put(if (mt == "tv") "first_air_date_year" else "primary_release_year", year.toString())
            }
            if (minRating != null && minRating > 0.0) {
                put("vote_average.gte", minRating.toString())
                put("vote_count.gte", "20")
            } else if (normalizedSort == "vote_average.desc") {
                put("vote_count.gte", "50")
            }
            if (normalizedSort.endsWith("date.desc")) {
                val today = LocalDate.now().toString()
                put(if (mt == "tv") "first_air_date.lte" else "primary_release_date.lte", today)
            }
        }
        val cacheKey = "disc:$mt:g$genreId:l$language:y$year:r$minRating:s$normalizedSort:p$page:a$includeAdult"
        return fetchCached(context, cacheKey, "/discover/$mt", params, FRESH_TTL_MS, forceRefresh) { raw ->
            normalizePageResponse(raw, mt, "discover", "Discover")
        }
    }

    suspend fun search(
        context: Context?,
        query: String,
        mediaType: String = "multi",
        language: String? = null,
        genreId: Int? = null,
        page: Int = 1,
        includeAdult: Boolean = false,
    ): TmdbResult {
        val q = query.trim()
        if (q.isBlank()) return TmdbResult.Error("EMPTY_QUERY", "Search query is required", 400)
        val mt = when (mediaType) {
            "movie" -> "movie"
            "tv" -> "tv"
            else -> "multi"
        }
        val params = buildMap {
            put("query", q)
            put("page", page.coerceAtLeast(1).toString())
            put("include_adult", includeAdult.toString())
        }
        val cacheKey = "search:$mt:${q.lowercase()}:l$language:g$genreId:p$page:a$includeAdult"
        return fetchCached(context, cacheKey, "/search/$mt", params, FRESH_TTL_MS, false) { raw ->
            val results = raw["results"]?.jsonArray.orEmpty()
            val items = buildJsonArray {
                for (el in results) {
                    val obj = el.jsonObject
                    val itemMt = obj["media_type"]?.jsonPrimitive?.contentOrNull ?: mt
                    if (itemMt != "movie" && itemMt != "tv") continue
                    if (!includeAdult && obj["adult"]?.jsonPrimitive?.booleanOrNull == true) continue
                    val origLang = obj["original_language"]?.jsonPrimitive?.contentOrNull
                    if (!language.isNullOrBlank() && language != "all" && !origLang.equals(language, ignoreCase = true)) continue
                    if (genreId != null && genreId > 0) {
                        val ids = obj["genre_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull }.orEmpty()
                        if (genreId !in ids) continue
                    }
                    normalizeItem(obj, itemMt)?.let { add(it) }
                }
            }
            buildJsonObject {
                put("query", q)
                put("page", raw["page"]?.jsonPrimitive?.intOrNull ?: page)
                put("totalPages", raw["total_pages"]?.jsonPrimitive?.intOrNull ?: 1)
                put("totalResults", raw["total_results"]?.jsonPrimitive?.intOrNull ?: items.size)
                put("items", items)
            }
        }
    }

    suspend fun getDetail(context: Context?, mediaType: String, id: Long): TmdbResult {
        val mt = if (mediaType == "tv") "tv" else "movie"
        if (id <= 0L) return TmdbResult.Error("INVALID_ID", "Invalid TMDB id", 400)
        val params = mapOf("append_to_response" to "credits,recommendations,external_ids")
        return fetchCached(context, "detail:$mt:$id", "/$mt/$id", params, GENRE_TTL_MS, false) { raw ->
            normalizeDetail(raw, mt)
        }
    }

    suspend fun getSeason(context: Context?, tvId: Long, seasonNumber: Int): TmdbResult {
        if (tvId <= 0L || seasonNumber < 0) return TmdbResult.Error("INVALID_ID", "Invalid TV/season id", 400)
        return fetchCached(context, "season:$tvId:$seasonNumber", "/tv/$tvId/season/$seasonNumber", emptyMap(), GENRE_TTL_MS, false) { raw ->
            val eps = raw["episodes"]?.jsonArray.orEmpty()
            buildJsonObject {
                put("tvId", tvId)
                put("seasonNumber", raw["season_number"]?.jsonPrimitive?.intOrNull ?: seasonNumber)
                put("name", raw["name"]?.jsonPrimitive?.contentOrNull ?: "Season $seasonNumber")
                putJsonArray("episodes") {
                    for (epEl in eps) {
                        val ep = epEl.jsonObject
                        val epNum = ep["episode_number"]?.jsonPrimitive?.intOrNull ?: 0
                        val sNum = ep["season_number"]?.jsonPrimitive?.intOrNull ?: seasonNumber
                        val epName = ep["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val still = ep["still_path"]?.jsonPrimitive?.contentOrNull?.let { "$IMG_BACKDROP_BASE$it" }
                        add(buildJsonObject {
                            put("id", ep["id"]?.jsonPrimitive?.intOrNull ?: 0)
                            put("season", sNum)
                            put("episode", epNum)
                            put("name", epName)
                            put("label", if (epName.isNotBlank()) "S${sNum}E${epNum} · $epName" else "Episode $epNum")
                            put("overview", ep["overview"]?.jsonPrimitive?.contentOrNull)
                            put("airDate", ep["air_date"]?.jsonPrimitive?.contentOrNull)
                            put("runtimeMin", ep["runtime"]?.jsonPrimitive?.intOrNull)
                            put("stillUrl", still)
                            put("rating", ep["vote_average"]?.jsonPrimitive?.doubleOrNull)
                        })
                    }
                }
            }
        }
    }

    internal fun sectionEndpoint(key: String, page: Int, today: String, includeAdult: Boolean): Pair<String, Map<String, String>> {
        val p = page.coerceAtLeast(1).toString()
        val adult = includeAdult.toString()
        return when (key) {
            "trending_movies" -> "/trending/movie/week" to mapOf("page" to p)
            "popular_movies" -> "/movie/popular" to mapOf("page" to p)
            "latest_en" -> "/discover/movie" to mapOf(
                "page" to p,
                "include_adult" to adult,
                "with_original_language" to "en",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "vote_count.gte" to "10",
            )
            "latest_hi" -> "/discover/movie" to mapOf(
                "page" to p,
                "include_adult" to adult,
                "with_original_language" to "hi",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "region" to "IN",
            )
            "latest_ml" -> "/discover/movie" to mapOf(
                "page" to p,
                "include_adult" to adult,
                "with_original_language" to "ml",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "region" to "IN",
            )
            "latest_ta" -> "/discover/movie" to mapOf(
                "page" to p,
                "include_adult" to adult,
                "with_original_language" to "ta",
                "sort_by" to "primary_release_date.desc",
                "primary_release_date.lte" to today,
                "region" to "IN",
            )
            "now_playing" -> "/movie/now_playing" to mapOf("page" to p)
            "upcoming" -> "/movie/upcoming" to mapOf("page" to p)
            "top_rated" -> "/movie/top_rated" to mapOf("page" to p)
            "popular_tv" -> "/tv/popular" to mapOf("page" to p)
            "trending_tv" -> "/trending/tv/week" to mapOf("page" to p)
            "popular_anime" -> "/discover/tv" to mapOf(
                "page" to p,
                "include_adult" to adult,
                "with_genres" to "16",
                "sort_by" to "popularity.desc",
            )
            else -> "/trending/movie/week" to mapOf("page" to p)
        }
    }

    internal fun normalizePageResponse(raw: JsonObject, defaultMediaType: String, key: String, title: String): JsonObject {
        val results = raw["results"]?.jsonArray.orEmpty()
        val items = buildJsonArray {
            for (el in results) {
                val obj = el.jsonObject
                val mt = obj["media_type"]?.jsonPrimitive?.contentOrNull ?: defaultMediaType
                if (mt != "movie" && mt != "tv") continue
                normalizeItem(obj, mt)?.let { add(it) }
            }
        }
        val page = raw["page"]?.jsonPrimitive?.intOrNull ?: 1
        val totalPages = raw["total_pages"]?.jsonPrimitive?.intOrNull ?: 1
        return buildJsonObject {
            put("key", key)
            put("title", title)
            put("mediaType", defaultMediaType)
            put("page", page)
            put("totalPages", totalPages)
            put("hasNext", page < totalPages)
            put("items", items)
        }
    }

    internal fun normalizeItem(obj: JsonObject, mediaType: String): JsonObject? {
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        val title = (obj["title"] ?: obj["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val originalTitle = (obj["original_title"] ?: obj["original_name"])?.jsonPrimitive?.contentOrNull
        val releaseDate = (obj["release_date"] ?: obj["first_air_date"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val year = releaseDate?.take(4)?.toIntOrNull()
        val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val backdropPath = obj["backdrop_path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val score = obj["vote_average"]?.jsonPrimitive?.doubleOrNull
        val origLang = obj["original_language"]?.jsonPrimitive?.contentOrNull
        val overview = obj["overview"]?.jsonPrimitive?.contentOrNull
        val genreIds = obj["genre_ids"]?.jsonArray ?: JsonArray(emptyList())

        return buildJsonObject {
            put("tmdbId", id)
            put("mediaType", mediaType)
            put("name", title)
            put("originalTitle", originalTitle)
            put("releaseDate", releaseDate)
            put("year", year)
            put("posterUrl", posterPath?.let { "$IMG_POSTER_BASE$it" })
            put("backdropUrl", backdropPath?.let { "$IMG_BACKDROP_BASE$it" })
            put("score", score)
            put("originalLanguage", origLang)
            put("overview", overview)
            put("genreIds", genreIds)
        }
    }

    internal fun normalizeDetail(raw: JsonObject, mediaType: String): JsonObject {
        val id = raw["id"]?.jsonPrimitive?.intOrNull ?: 0
        val title = (raw["title"] ?: raw["name"])?.jsonPrimitive?.contentOrNull.orEmpty()
        val originalTitle = (raw["original_title"] ?: raw["original_name"])?.jsonPrimitive?.contentOrNull
        val releaseDate = (raw["release_date"] ?: raw["first_air_date"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val year = releaseDate?.take(4)?.toIntOrNull()
        val posterPath = raw["poster_path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val backdropPath = raw["backdrop_path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val runtime = raw["runtime"]?.jsonPrimitive?.intOrNull
            ?: raw["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull
        val genres = raw["genres"]?.jsonArray.orEmpty().mapNotNull {
            it.jsonObject["name"]?.jsonPrimitive?.contentOrNull
        }
        val cast = raw["credits"]?.jsonObject?.get("cast")?.jsonArray.orEmpty().take(12).map { c ->
            val co = c.jsonObject
            buildJsonObject {
                put("name", co["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
                put("role", co["character"]?.jsonPrimitive?.contentOrNull)
                put("image", co["profile_path"]?.jsonPrimitive?.contentOrNull?.let { "$IMG_POSTER_BASE$it" })
            }
        }
        val seasons = raw["seasons"]?.jsonArray.orEmpty().mapNotNull { s ->
            val so = s.jsonObject
            val num = so["season_number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            if (num <= 0) return@mapNotNull null
            buildJsonObject {
                put("seasonNumber", num)
                put("name", so["name"]?.jsonPrimitive?.contentOrNull ?: "Season $num")
                put("episodeCount", so["episode_count"]?.jsonPrimitive?.intOrNull ?: 0)
            }
        }
        val recs = raw["recommendations"]?.jsonObject?.get("results")?.jsonArray.orEmpty().take(16).mapNotNull {
            normalizeItem(it.jsonObject, mediaType)
        }
        val imdbId = raw["external_ids"]?.jsonObject?.get("imdb_id")?.jsonPrimitive?.contentOrNull
            ?: raw["imdb_id"]?.jsonPrimitive?.contentOrNull

        return buildJsonObject {
            put("tmdbId", id)
            put("imdbId", imdbId)
            put("mediaType", mediaType)
            put("name", title)
            put("originalTitle", originalTitle)
            put("releaseDate", releaseDate)
            put("year", year)
            put("posterUrl", posterPath?.let { "$IMG_POSTER_BASE$it" })
            put("backdropUrl", backdropPath?.let { "$IMG_BACKDROP_BASE$it" })
            put("overview", raw["overview"]?.jsonPrimitive?.contentOrNull)
            put("score", raw["vote_average"]?.jsonPrimitive?.doubleOrNull)
            put("runtimeMin", runtime)
            put("originalLanguage", raw["original_language"]?.jsonPrimitive?.contentOrNull)
            putJsonArray("genres") { genres.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("cast") { cast.forEach { add(it) } }
            putJsonArray("seasons") { seasons.forEach { add(it) } }
            putJsonArray("recommendations") { recs.forEach { add(it) } }
        }
    }

    private suspend fun fetchCached(
        context: Context?,
        cacheKey: String,
        path: String,
        params: Map<String, String>,
        freshTtlMs: Long,
        forceRefresh: Boolean,
        transform: (JsonObject) -> JsonObject,
    ): TmdbResult = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = readCache(cacheKey, STALE_TTL_MS)
            if (cached != null) {
                val isFresh = (now - cached.cachedAtMs) < freshTtlMs
                return@withContext TmdbResult.Ok(cached.body, fromCache = true, stale = !isFresh)
            }
        }

        val credential = resolveCredential(context)
        if (credential.isBlank()) {
            return@withContext TmdbResult.Error(
                "TMDB_NOT_CONFIGURED",
                "TMDB API key or Read Access Token is not configured. Add it in CINOVA Settings → Web server.",
                503,
            )
        }

        // Coalesce concurrent identical requests
        var created = false
        val deferred = inflight.computeIfAbsent(cacheKey) {
            created = true
            CompletableDeferred()
        }
        if (!created) {
            return@withContext deferred.await()
        }

        val result = try {
            val base = (baseUrlOverride ?: DEFAULT_BASE_URL).trimEnd('/')
            val urlBuilder = "$base$path".toHttpUrlOrNull()?.newBuilder()
                ?: return@withContext TmdbResult.Error("INVALID_URL", "Invalid TMDB URL", 500)
            for ((k, v) in params) {
                urlBuilder.addQueryParameter(k, v)
            }
            val isBearer = credential.contains('.')
            if (!isBearer) {
                urlBuilder.addQueryParameter("api_key", credential)
            }
            val reqBuilder = Request.Builder()
                .url(urlBuilder.build())
                .header("Accept", "application/json")
                .get()
            if (isBearer) {
                reqBuilder.header("Authorization", "Bearer $credential")
            }

            val client = clientOverride ?: NetworkClient.get(context)
            val t0 = System.nanoTime()
            val response = client.newCall(reqBuilder.build()).execute()
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
            WebPerfMonitor.record("tmdb_fetch", elapsedMs, path)

            response.use { res ->
                when (res.code) {
                    in 200..299 -> {
                        val rawStr = res.body?.string().orEmpty()
                        val rawObj = JSON.parseToJsonElement(rawStr).jsonObject
                        val normalized = transform(rawObj)
                        writeCache(cacheKey, normalized, System.currentTimeMillis())
                        TmdbResult.Ok(normalized, fromCache = false, stale = false)
                    }
                    401 -> TmdbResult.Error("TMDB_UNAUTHORIZED", "TMDB API key/token was rejected (401).", 401)
                    429 -> TmdbResult.Error("TMDB_RATE_LIMITED", "TMDB rate limit reached. Please retry shortly.", 429)
                    else -> TmdbResult.Error("TMDB_HTTP_${res.code}", "TMDB returned HTTP ${res.code}", 502)
                }
            }
        } catch (t: Throwable) {
            // Fall back to stale cache on network error if available
            val stale = readCache(cacheKey, STALE_TTL_MS * 7)
            if (stale != null) {
                TmdbResult.Ok(stale.body, fromCache = true, stale = true)
            } else {
                TmdbResult.Error("TMDB_NETWORK_ERROR", t.message ?: "Failed to reach TMDB", 502)
            }
        } finally {
            inflight.remove(cacheKey)
        }
        deferred.complete(result)
        result
    }

    private fun readCache(key: String, maxAgeMs: Long): CacheEntry? {
        val now = System.currentTimeMillis()
        memoryCache[key]?.let { entry ->
            if (now - entry.cachedAtMs < maxAgeMs) return entry
        }
        val disk = runCatching { DataCache.read(CACHE_NS, key) }.getOrNull() ?: return null
        val parsed = runCatching { JSON.parseToJsonElement(disk).jsonObject }.getOrNull() ?: return null
        val age = runCatching { DataCache.ageOf(CACHE_NS, key) }.getOrNull() ?: 0L
        val entry = CacheEntry(parsed, now - age)
        memoryCache[key] = entry
        return entry
    }

    private fun writeCache(key: String, body: JsonObject, nowMs: Long) {
        memoryCache[key] = CacheEntry(body, nowMs)
        runCatching { DataCache.write(CACHE_NS, key, body.toString()) }
    }

    fun isAdultAllowed(context: Context?): Boolean {
        if (context == null) return false
        OnlineSettings.init(context.applicationContext)
        return OnlineSettings.adult.value && Profiles.currentContentMode() != Profiles.ContentMode.STRICT_BLOCK
    }
}
