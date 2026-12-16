/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.cache.DataCache
import com.shintopc.cinova.network.NetworkClient
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.tracking.Trakt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Optional Trakt v2 read-only discovery service (Trending, Popular, Anticipated Movies & TV Series).
 * Uses only the user's Trakt Client ID (never requires OAuth or Client Secret) and resolves
 * discovered items against [TmdbDiscoveryService] as the authoritative metadata/poster source.
 */
object TraktDiscoveryService {
    private const val DEFAULT_BASE_URL = "https://api.trakt.tv"
    private const val CACHE_NS = "trakt_discovery"
    private const val FRESH_TTL_MS = 30L * 60_000L
    private const val STALE_TTL_MS = 24L * 3600_000L
    private const val DEFAULT_LIMIT = 20

    private val JSON = Json { ignoreUnknownKeys = true }

    enum class Section(val key: String, val path: String, val mediaType: String, val wrapperKey: String?) {
        TRENDING_MOVIES("trakt_trending_movies", "/movies/trending", "movie", "movie"),
        POPULAR_MOVIES("trakt_popular_movies", "/movies/popular", "movie", null),
        ANTICIPATED_MOVIES("trakt_anticipated_movies", "/movies/anticipated", "movie", "movie"),
        TRENDING_SHOWS("trakt_trending_shows", "/shows/trending", "tv", "show"),
        POPULAR_SHOWS("trakt_popular_shows", "/shows/popular", "tv", null),
    }

    enum class ConnectionStatus(val label: String) {
        NOT_CONFIGURED("Not configured"),
        DISABLED("Disabled"),
        READY("Ready"),
        CONNECTED("Connected"),
        INVALID_CLIENT_ID("Invalid Client ID"),
        API_UNAVAILABLE("API unavailable"),
    }

    data class ConnectionCheckResult(
        val status: ConnectionStatus,
        val message: String,
    )

    data class TraktItem(
        val traktId: Long,
        val tmdbId: Long?,
        val imdbId: String?,
        val title: String,
        val year: Int?,
        val overview: String?,
        val mediaType: String,
        val metricCount: Int = 0,
    )

    data class ResolvedDiscoveryItem(
        val tmdbId: Long,
        val title: String,
        val mediaType: String,
        val originalLanguage: String,
        val posterUrl: String?,
        val backdropUrl: String?,
        val overview: String?,
        val year: String?,
        val rating: Double?,
        val genres: List<String>,
        val isAnticipated: Boolean,
        val popularityScore: Double,
    )

    data class CacheEntry(
        val rawBody: String,
        val cachedAtMs: Long,
    )

    sealed interface TraktResult {
        data class Ok(val items: List<TraktItem>, val fromCache: Boolean, val stale: Boolean) : TraktResult
        data class Error(val status: ConnectionStatus, val message: String, val httpCode: Int = 0) : TraktResult
    }

    private val memoryCache = ConcurrentHashMap<String, CacheEntry>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<TraktResult>>()
    private val cacheEpoch = AtomicLong(0L)

    @Volatile internal var baseUrlOverride: String? = null
    @Volatile internal var clientOverride: OkHttpClient? = null
    @Volatile internal var clientIdOverride: String? = null

    fun resolveClientId(context: Context?): String {
        clientIdOverride?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        if (context != null) {
            OnlineSettings.init(context.applicationContext)
        }
        return Trakt.clientId().trim()
    }

    fun isEnabled(context: Context?): Boolean {
        if (context != null) {
            OnlineSettings.init(context.applicationContext)
        }
        return OnlineSettings.traktDiscoveryEnabled.value
    }

    fun isDiscoveryActive(context: Context?): Boolean =
        isEnabled(context) && resolveClientId(context).isNotBlank()

    fun currentStatus(context: Context?): ConnectionStatus {
        if (!isEnabled(context)) return ConnectionStatus.DISABLED
        if (resolveClientId(context).isBlank()) return ConnectionStatus.NOT_CONFIGURED
        return ConnectionStatus.READY
    }

    fun clearCache() {
        cacheEpoch.incrementAndGet()
        memoryCache.clear()
    }

    /**
     * Validates [candidateClientId] (or the currently saved Client ID) against the official Trakt v2 API
     * without logging or persisting credentials.
     */
    suspend fun testConnection(
        context: Context?,
        candidateClientId: String? = null,
    ): ConnectionCheckResult = withContext(Dispatchers.IO) {
        val key = (candidateClientId ?: resolveClientId(context)).trim()
        if (key.isBlank()) {
            return@withContext ConnectionCheckResult(
                ConnectionStatus.NOT_CONFIGURED,
                "Enter a Trakt Client ID first.",
            )
        }
        val base = (baseUrlOverride ?: DEFAULT_BASE_URL).trimEnd('/')
        val req = buildRequest("$base/movies/trending?page=1&limit=1", key)
        val client = clientOverride ?: NetworkClient.get(requireNotNull(context))
        runCatching {
            client.newCall(req).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> ConnectionCheckResult(
                        ConnectionStatus.CONNECTED,
                        "Connected to Trakt API v2.",
                    )
                    401, 403 -> ConnectionCheckResult(
                        ConnectionStatus.INVALID_CLIENT_ID,
                        "Invalid Trakt Client ID (HTTP ${resp.code}).",
                    )
                    429 -> ConnectionCheckResult(
                        ConnectionStatus.API_UNAVAILABLE,
                        "Trakt rate limit reached. Try again shortly.",
                    )
                    else -> ConnectionCheckResult(
                        ConnectionStatus.API_UNAVAILABLE,
                        "Trakt API unavailable (HTTP ${resp.code}).",
                    )
                }
            }
        }.getOrElse {
            ConnectionCheckResult(
                ConnectionStatus.API_UNAVAILABLE,
                "Could not reach Trakt API. Check your internet connection.",
            )
        }
    }

    suspend fun getSection(
        context: Context?,
        section: Section,
        page: Int = 1,
        limit: Int = DEFAULT_LIMIT,
        forceRefresh: Boolean = false,
    ): TraktResult {
        if (!isEnabled(context)) {
            return TraktResult.Error(ConnectionStatus.DISABLED, "Trakt discovery is disabled.")
        }
        val clientId = resolveClientId(context)
        if (clientId.isBlank()) {
            return TraktResult.Error(ConnectionStatus.NOT_CONFIGURED, "Trakt Client ID is not configured.")
        }

        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val cacheKey = "e${cacheEpoch.get()}:${section.key}:p$safePage:l$safeLimit"

        if (!forceRefresh) {
            readCache(cacheKey, FRESH_TTL_MS)?.let { entry ->
                return TraktResult.Ok(parseSectionArray(entry.rawBody, section), fromCache = true, stale = false)
            }
        }

        inflight[cacheKey]?.let { existing ->
            return existing.await()
        }

        val deferred = CompletableDeferred<TraktResult>()
        val race = inflight.putIfAbsent(cacheKey, deferred)
        if (race != null) return race.await()

        return try {
            val base = (baseUrlOverride ?: DEFAULT_BASE_URL).trimEnd('/')
            val url = "$base${section.path}?page=$safePage&limit=$safeLimit&extended=full"
            val result = executeWithBackoff(context, url, clientId, section, cacheKey, forceRefresh)
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            val err = TraktResult.Error(ConnectionStatus.API_UNAVAILABLE, "Trakt request failed.")
            deferred.complete(err)
            err
        } finally {
            inflight.remove(cacheKey, deferred)
        }
    }

    /**
     * Fetches [section] from Trakt and resolves each item against [TmdbDiscoveryService.getDetail]
     * for authoritative posters, backdrops, release dates, and descriptions.
     * Never throws; returns empty list if Trakt is disabled, unconfigured, or unreachable.
     */
    suspend fun resolveSectionToTmdb(
        context: Context?,
        section: Section,
        page: Int = 1,
        limit: Int = DEFAULT_LIMIT,
        forceRefresh: Boolean = false,
        includeAdult: Boolean = false,
    ): List<ResolvedDiscoveryItem> = withContext(Dispatchers.IO) {
        if (!isDiscoveryActive(context) || !TmdbDiscoveryService.isConfigured(context)) {
            return@withContext emptyList()
        }
        val traktRes = getSection(context, section, page, limit, forceRefresh) as? TraktResult.Ok
            ?: return@withContext emptyList()

        val candidates = traktRes.items
            .filter { it.tmdbId != null && it.tmdbId > 0L }
            .distinctBy { it.tmdbId }

        val gate = Semaphore(6)
        val resolved = coroutineScope {
            candidates.mapIndexed { idx, item ->
                async {
                    val tmdbId = item.tmdbId ?: return@async null
                    gate.withPermit {
                        val detail = runCatching {
                            TmdbDiscoveryService.getDetail(context, section.mediaType, tmdbId)
                        }.getOrNull() as? TmdbDiscoveryService.TmdbResult.Ok ?: return@withPermit null
                        val d = detail.data
                        val isAdult = d["adult"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() == true
                        if (isAdult && !includeAdult) return@withPermit null

                        val posterUrl = d["posterUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: return@withPermit null
                        val title = (d["title"] ?: d["name"])?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: item.title
                        val lang = d["originalLanguage"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val backdropUrl = d["backdropUrl"]?.jsonPrimitive?.contentOrNull
                        val overview = d["overview"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: item.overview
                        val year = d["year"]?.jsonPrimitive?.contentOrNull ?: item.year?.toString()
                        val rating = d["rating"]?.jsonPrimitive?.doubleOrNull
                        val genres = d["genres"]?.jsonArray.orEmpty()
                            .mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { g -> g.isNotBlank() } }
                            .take(3)

                        ResolvedDiscoveryItem(
                            tmdbId = tmdbId,
                            title = title,
                            mediaType = section.mediaType,
                            originalLanguage = lang,
                            posterUrl = posterUrl,
                            backdropUrl = backdropUrl,
                            overview = overview,
                            year = year,
                            rating = rating,
                            genres = genres,
                            isAnticipated = section == Section.ANTICIPATED_MOVIES,
                            popularityScore = (candidates.size - idx).toDouble() + (rating ?: 0.0),
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }
        resolved.distinctBy { "${it.mediaType}:${it.tmdbId}" }
    }

    private suspend fun executeWithBackoff(
        context: Context?,
        url: String,
        clientId: String,
        section: Section,
        cacheKey: String,
        forceRefresh: Boolean,
    ): TraktResult = withContext(Dispatchers.IO) {
        val client = clientOverride ?: NetworkClient.get(requireNotNull(context))
        val backoffs = longArrayOf(250L, 600L)
        var lastError = TraktResult.Error(ConnectionStatus.API_UNAVAILABLE, "Trakt API unavailable")

        for (attempt in 0..backoffs.size) {
            try {
                val req = buildRequest(url, clientId)
                val outcome = client.newCall(req).execute().use { resp ->
                    when (resp.code) {
                        in 200..299 -> {
                            val body = resp.body.string()
                            writeCache(cacheKey, body)
                            TraktResult.Ok(parseSectionArray(body, section), fromCache = false, stale = false)
                        }
                        401, 403 -> TraktResult.Error(
                            ConnectionStatus.INVALID_CLIENT_ID,
                            "Invalid Trakt Client ID (HTTP ${resp.code}).",
                            resp.code,
                        )
                        429 -> {
                            val retryAfterSec = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 3L)
                            lastError = TraktResult.Error(
                                ConnectionStatus.API_UNAVAILABLE,
                                "Trakt rate limit reached (HTTP 429).",
                                429,
                            )
                            if (attempt < backoffs.size) {
                                delay((retryAfterSec ?: 1L) * 1000L)
                                null
                            } else {
                                lastError
                            }
                        }
                        in 500..599 -> {
                            lastError = TraktResult.Error(
                                ConnectionStatus.API_UNAVAILABLE,
                                "Trakt server error (HTTP ${resp.code}).",
                                resp.code,
                            )
                            if (attempt < backoffs.size) {
                                delay(backoffs[attempt])
                                null
                            } else {
                                lastError
                            }
                        }
                        else -> TraktResult.Error(
                            ConnectionStatus.API_UNAVAILABLE,
                            "Trakt answered HTTP ${resp.code}.",
                            resp.code,
                        )
                    }
                }
                if (outcome != null) {
                    if (outcome is TraktResult.Error && outcome.status == ConnectionStatus.API_UNAVAILABLE && !forceRefresh) {
                        readCache(cacheKey, STALE_TTL_MS)?.let { stale ->
                            return@withContext TraktResult.Ok(
                                parseSectionArray(stale.rawBody, section),
                                fromCache = true,
                                stale = true,
                            )
                        }
                    }
                    return@withContext outcome
                }
            } catch (_: IOException) {
                lastError = TraktResult.Error(ConnectionStatus.API_UNAVAILABLE, "Network error reaching Trakt.")
                if (attempt < backoffs.size) {
                    delay(backoffs[attempt])
                }
            }
        }

        if (!forceRefresh) {
            readCache(cacheKey, STALE_TTL_MS)?.let { stale ->
                return@withContext TraktResult.Ok(
                    parseSectionArray(stale.rawBody, section),
                    fromCache = true,
                    stale = true,
                )
            }
        }
        lastError
    }

    private fun buildRequest(url: String, clientId: String): Request =
        Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId)
            .header("User-Agent", "CINOVA/${BuildConfig.VERSION_NAME}")
            .build()

    internal fun parseSectionArray(raw: String, section: Section): List<TraktItem> {
        val arr = runCatching { JSON.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val mediaObj = if (section.wrapperKey != null) {
                obj[section.wrapperKey]?.jsonObject ?: return@mapNotNull null
            } else {
                obj
            }
            val ids = mediaObj["ids"]?.jsonObject ?: return@mapNotNull null
            val traktId = ids["trakt"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val tmdbId = ids["tmdb"]?.jsonPrimitive?.longOrNull
            val imdbId = ids["imdb"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val title = mediaObj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val year = mediaObj["year"]?.jsonPrimitive?.intOrNull
            val overview = mediaObj["overview"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val metric = (obj["watchers"] ?: obj["list_count"])?.jsonPrimitive?.intOrNull ?: 0
            TraktItem(
                traktId = traktId,
                tmdbId = tmdbId,
                imdbId = imdbId,
                title = title,
                year = year,
                overview = overview,
                mediaType = section.mediaType,
                metricCount = metric,
            )
        }
    }

    private fun readCache(key: String, maxAgeMs: Long): CacheEntry? {
        val now = System.currentTimeMillis()
        memoryCache[key]?.let { entry ->
            if (now - entry.cachedAtMs <= maxAgeMs) return entry
        }
        val persisted = runCatching { DataCache.read(CACHE_NS, key) }.getOrNull() ?: return null
        val age = runCatching { DataCache.ageOf(CACHE_NS, key) }.getOrNull() ?: 0L
        if (age > maxAgeMs) return null
        val entry = CacheEntry(persisted, now - age)
        memoryCache[key] = entry
        return entry
    }

    private fun writeCache(key: String, body: String) {
        val entry = CacheEntry(body, System.currentTimeMillis())
        memoryCache[key] = entry
        runCatching { DataCache.write(CACHE_NS, key, body) }
    }
}
