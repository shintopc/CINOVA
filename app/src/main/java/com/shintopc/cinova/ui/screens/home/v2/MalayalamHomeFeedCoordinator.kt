/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineRow
import com.shintopc.cinova.web.TmdbDiscoveryService
import com.shintopc.cinova.web.TraktDiscoveryService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

enum class HomeContentLang(val code: String, val label: String) {
    MALAYALAM("ml", "Malayalam"),
    TAMIL("ta", "Tamil"),
    HINDI("hi", "Hindi"),
    ENGLISH("en", "English"),
    UNKNOWN("unknown", "Unknown"),
}

@Immutable
data class HybridDiscoveryShelves(
    val trendingMovies: List<HomeCatalogItem> = emptyList(),
    val trendingSeries: List<HomeCatalogItem> = emptyList(),
    val latestEnglishMovies: List<HomeCatalogItem> = emptyList(),
    val upcomingMovies: List<HomeCatalogItem> = emptyList(),
    val popularMovies: List<HomeCatalogItem> = emptyList(),
    val anticipatedMovies: List<HomeCatalogItem> = emptyList(),
    val popularSeries: List<HomeCatalogItem> = emptyList(),
)

data class HybridDiscoveryResult(
    val regionalItems: List<HomeCatalogItem> = emptyList(),
    val shelves: HybridDiscoveryShelves = HybridDiscoveryShelves(),
)

enum class HomeMediaKind { MOVIE, SERIES }

@Immutable
data class HomeCatalogItem(
    val id: String,
    val title: String,
    val language: HomeContentLang,
    val mediaKind: HomeMediaKind,
    val posterUrl: String?,
    val backdropUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val overview: String? = null,
    val year: String? = null,
    val rating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val sourceName: String? = null,
    val isLatest: Boolean = false,
    val isPopular: Boolean = false,
    val popularityScore: Double = 0.0,
    val onlineItem: OnlineItem? = null,
)

@Immutable
data class MalayalamHomeFeed(
    val heroItems: List<HomeHeroItem> = emptyList(),
    val malayalamMovies: List<HomeCatalogItem> = emptyList(),
    val malayalamSeries: List<HomeCatalogItem> = emptyList(),
    val latestMalayalamMovies: List<HomeCatalogItem> = emptyList(),
    val popularMalayalamMovies: List<HomeCatalogItem> = emptyList(),
    val latestMalayalamSeries: List<HomeCatalogItem> = emptyList(),
    val tamilMovies: List<HomeCatalogItem> = emptyList(),
    val hindiMovies: List<HomeCatalogItem> = emptyList(),
    val tamilSeries: List<HomeCatalogItem> = emptyList(),
    val hindiSeries: List<HomeCatalogItem> = emptyList(),
) {
    val isEmpty: Boolean
        get() = heroItems.isEmpty() &&
            malayalamMovies.isEmpty() &&
            malayalamSeries.isEmpty() &&
            latestMalayalamMovies.isEmpty() &&
            popularMalayalamMovies.isEmpty() &&
            tamilMovies.isEmpty() &&
            hindiMovies.isEmpty() &&
            tamilSeries.isEmpty() &&
            hindiSeries.isEmpty()
}

/**
 * Coordinates CINOVA's Malayalam-first Home discovery feed:
 * - Strict original-language normalization (Malayalam, Tamil, Hindi only; unknown excluded)
 * - Never infers language from title alone or treats dubbed audio as original language
 * - Targets 75% Malayalam / 25% combined Tamil + Hindi across discovery shelves
 * - Separates Movies and Series and deduplicates across rows
 */
object MalayalamHomeFeedCoordinator {

    private val MALAYALAM_CODES = setOf("ml", "mal", "malayalam", "mollywood", "മലയാളം")
    private val TAMIL_CODES = setOf("ta", "tam", "tamil", "kollywood", "தமிழ்")
    private val HINDI_CODES = setOf("hi", "hin", "hindi", "bollywood", "हिन्दी", "हिंदी")

    private val ROW_ML_REGEX = Regex("(?i)\\b(malayalam|mollywood)\\b|മലയാളം")
    private val ROW_TA_REGEX = Regex("(?i)\\b(tamil|kollywood)\\b|தமிழ்")
    private val ROW_HI_REGEX = Regex("(?i)\\b(hindi|bollywood)\\b|हिन्दी|हिंदी")
    private val DUB_MARKER_REGEX = Regex("(?i)\\b(dub|dubbed|multi[- ]?audio)\\b")
    private val LATEST_REGEX = Regex("(?i)\\b(latest|new|recent|recently|release[sd]?|added|2025|2026|now)\\b")
    private val POPULAR_REGEX = Regex("(?i)\\b(popular|trending|top|hit|featured|recommended|best)\\b")
    private val SERIES_REGEX = Regex("(?i)\\b(series|tv|show|shows|drama|anime|season|episodes?)\\b")
    private val TITLE_NORM_REGEX = Regex("[^a-z0-9]")

    /**
     * Normalizes explicit language metadata only. Missing or unsupported languages return [HomeContentLang.UNKNOWN].
     */
    fun normalizeLanguage(raw: String?): HomeContentLang {
        val clean = raw?.trim()?.lowercase().orEmpty()
        if (clean.isEmpty()) return HomeContentLang.UNKNOWN
        val primary = clean.substringBefore('-').substringBefore('_').trim()
        return when {
            clean in MALAYALAM_CODES || primary in MALAYALAM_CODES -> HomeContentLang.MALAYALAM
            clean in TAMIL_CODES || primary in TAMIL_CODES -> HomeContentLang.TAMIL
            clean in HINDI_CODES || primary in HINDI_CODES -> HomeContentLang.HINDI
            else -> HomeContentLang.UNKNOWN
        }
    }

    /**
     * Detects original language from provider metadata and row context.
     * Never classifies from item title alone, and never treats dubbed rows as original language.
     */
    fun detectProviderOrRowLanguage(
        providerLang: String?,
        rowTitle: String?,
    ): HomeContentLang {
        val fromProvider = normalizeLanguage(providerLang)
        if (fromProvider != HomeContentLang.UNKNOWN) return fromProvider

        val row = rowTitle?.trim().orEmpty()
        if (row.isEmpty() || DUB_MARKER_REGEX.containsMatchIn(row)) {
            return HomeContentLang.UNKNOWN
        }
        return when {
            ROW_ML_REGEX.containsMatchIn(row) -> HomeContentLang.MALAYALAM
            ROW_TA_REGEX.containsMatchIn(row) -> HomeContentLang.TAMIL
            ROW_HI_REGEX.containsMatchIn(row) -> HomeContentLang.HINDI
            else -> HomeContentLang.UNKNOWN
        }
    }

    fun classifyMediaKind(typeRaw: String?, rowTitle: String? = null): HomeMediaKind {
        val t = typeRaw?.trim()?.lowercase().orEmpty()
        if (t.contains("movie") || t == "film") return HomeMediaKind.MOVIE
        if (SERIES_REGEX.containsMatchIn(t)) return HomeMediaKind.SERIES
        if (!rowTitle.isNullOrBlank() && SERIES_REGEX.containsMatchIn(rowTitle)) return HomeMediaKind.SERIES
        return HomeMediaKind.MOVIE
    }

    private fun dedupeKey(item: HomeCatalogItem): String {
        val normTitle = item.title.lowercase().replace(TITLE_NORM_REGEX, "")
        return if (normTitle.isNotBlank()) {
            "${item.language.code}:${item.mediaKind.name}:$normTitle"
        } else {
            item.id
        }
    }

    /**
     * Composes the Malayalam-first Home feed from eligible [HomeCatalogItem]s.
     * Targets 75% Malayalam / 25% combined Tamil + Hindi without producing empty shelves when content is limited.
     */
    fun composeFeed(
        items: List<HomeCatalogItem>,
        maxPerShelf: Int = 18,
        maxHero: Int = 6,
    ): MalayalamHomeFeed {
        val eligible = items
            .filter {
                (it.language == HomeContentLang.MALAYALAM ||
                    it.language == HomeContentLang.TAMIL ||
                    it.language == HomeContentLang.HINDI) &&
                    it.title.isNotBlank()
            }
            .distinctBy { dedupeKey(it) }

        if (eligible.isEmpty()) return MalayalamHomeFeed()

        val mlAll = eligible.filter { it.language == HomeContentLang.MALAYALAM }
        val taAll = eligible.filter { it.language == HomeContentLang.TAMIL }
        val hiAll = eligible.filter { it.language == HomeContentLang.HINDI }

        // Hero: Latest Malayalam Movies first (with backdrop & newest year), then other Malayalam content;
        // Tamil/Hindi only if Malayalam hero content < 3.
        val mlHeroCandidates = mlAll.sortedWith(
            compareByDescending<HomeCatalogItem> { it.mediaKind == HomeMediaKind.MOVIE && it.isLatest }
                .thenByDescending { it.backdropUrl != null }
                .thenByDescending { it.year.orEmpty() }
                .thenByDescending { it.isLatest }
                .thenByDescending { it.popularityScore },
        )
        val secondaryHeroCandidates = (taAll + hiAll).sortedWith(
            compareByDescending<HomeCatalogItem> { it.backdropUrl != null }
                .thenByDescending { it.popularityScore },
        )
        val heroPool = if (mlHeroCandidates.size >= 3) {
            mlHeroCandidates.take(maxHero)
        } else {
            val needSecondary = (maxHero - mlHeroCandidates.size).coerceAtLeast(0)
            // Keep secondary hero share bounded when Malayalam exists
            val allowedSecondary = if (mlHeroCandidates.isNotEmpty()) {
                needSecondary.coerceAtMost((mlHeroCandidates.size / 3).coerceAtLeast(1))
            } else {
                needSecondary
            }
            (mlHeroCandidates + secondaryHeroCandidates.take(allowedSecondary)).take(maxHero)
        }
        val heroItems = heroPool.map { it.toHeroItem() }

        val mlMoviesPool = mlAll.filter { it.mediaKind == HomeMediaKind.MOVIE }
        val mlSeriesPool = mlAll.filter { it.mediaKind == HomeMediaKind.SERIES }

        // Track used movie IDs to reduce repetition across Malayalam movie shelves while keeping shelves populated
        val usedMovieIds = HashSet<String>()

        val latestMl = mlMoviesPool
            .sortedWith(compareByDescending<HomeCatalogItem> { it.isLatest }.thenByDescending { it.year.orEmpty() })
            .take(maxPerShelf)
        val popularMl = mlMoviesPool
            .sortedWith(compareByDescending<HomeCatalogItem> { it.isPopular }.thenByDescending { it.popularityScore })
            .let { sorted ->
                val fresh = sorted.filterNot { dedupeKey(it) in usedMovieIds }
                (if (fresh.size >= 4) fresh else sorted).take(maxPerShelf)
            }
        val malayalamMovies = mlMoviesPool
            .filterNot { dedupeKey(it) in usedMovieIds }
            .ifEmpty { mlMoviesPool }
            .take(maxPerShelf)
            .also { list -> list.forEach { usedMovieIds += dedupeKey(it) } }

        val latestMlUnique = latestMl
            .filterNot { dedupeKey(it) in usedMovieIds }
            .ifEmpty { latestMl }
            .take(maxPerShelf)
            .also { list -> list.forEach { usedMovieIds += dedupeKey(it) } }

        val popularMlUnique = popularMl
            .filterNot { dedupeKey(it) in usedMovieIds }
            .ifEmpty { popularMl }
            .take(maxPerShelf)

        val malayalamSeries = mlSeriesPool.take(maxPerShelf)
        val latestMlSeries = mlSeriesPool
            .sortedWith(compareByDescending<HomeCatalogItem> { it.isLatest }.thenByDescending { it.year.orEmpty() })
            .filterNot { it in malayalamSeries }
            .take(maxPerShelf)

        // Enforce ~75% Malayalam / 25% secondary (Tamil + Hindi) budget when Malayalam content is present
        val mlCount = (malayalamMovies.size + malayalamSeries.size + latestMlUnique.size + popularMlUnique.size + latestMlSeries.size)
            .coerceAtLeast(mlAll.size)
        val secondaryBudget = if (mlCount > 0) {
            (mlCount / 3.0).roundToInt().coerceAtLeast(4)
        } else {
            maxPerShelf * 4
        }

        val taMoviesAll = taAll.filter { it.mediaKind == HomeMediaKind.MOVIE }
        val hiMoviesAll = hiAll.filter { it.mediaKind == HomeMediaKind.MOVIE }
        val taSeriesAll = taAll.filter { it.mediaKind == HomeMediaKind.SERIES }
        val hiSeriesAll = hiAll.filter { it.mediaKind == HomeMediaKind.SERIES }

        var remainingSecondary = secondaryBudget
        val tamilMovies = taMoviesAll.take(minOf(maxPerShelf, remainingSecondary)).also { remainingSecondary -= it.size }
        val hindiMovies = hiMoviesAll.take(minOf(maxPerShelf, remainingSecondary.coerceAtLeast(0))).also { remainingSecondary -= it.size }
        val tamilSeries = taSeriesAll.take(minOf(maxPerShelf, remainingSecondary.coerceAtLeast(0))).also { remainingSecondary -= it.size }
        val hindiSeries = hiSeriesAll.take(minOf(maxPerShelf, remainingSecondary.coerceAtLeast(0)))

        return MalayalamHomeFeed(
            heroItems = heroItems,
            malayalamMovies = malayalamMovies,
            malayalamSeries = malayalamSeries,
            latestMalayalamMovies = latestMlUnique,
            popularMalayalamMovies = popularMlUnique,
            latestMalayalamSeries = latestMlSeries,
            tamilMovies = tamilMovies,
            hindiMovies = hindiMovies,
            tamilSeries = tamilSeries,
            hindiSeries = hindiSeries,
        )
    }

    /**
     * Extracts eligible Malayalam, Tamil, and Hindi items from installed extension rows.
     */
    fun fromExtensions(
        channels: List<Pair<String, List<OnlineRow>>>,
        providers: List<MainAPI>,
    ): List<HomeCatalogItem> {
        val langByProvider = providers.associate { p ->
            p.name to runCatching { p.lang }.getOrNull()
        }
        val out = ArrayList<HomeCatalogItem>()
        for ((apiName, rows) in channels) {
            val providerLang = langByProvider[apiName]
            for (row in rows) {
                val lang = detectProviderOrRowLanguage(providerLang, row.title)
                if (lang == HomeContentLang.UNKNOWN) continue
                val isLatest = LATEST_REGEX.containsMatchIn(row.title)
                val isPopular = POPULAR_REGEX.containsMatchIn(row.title)
                for (item in row.items) {
                    val kind = classifyMediaKind(item.type, row.title)
                    out += HomeCatalogItem(
                        id = "ext_${item.key}",
                        title = item.name,
                        language = lang,
                        mediaKind = kind,
                        posterUrl = item.posterUrl,
                        headers = item.posterHeaders,
                        rating = item.score?.let { String.format(java.util.Locale.US, "%.1f", it) },
                        sourceName = apiName,
                        isLatest = isLatest,
                        isPopular = isPopular,
                        popularityScore = item.score ?: 0.0,
                        onlineItem = item,
                    )
                }
            }
        }
        return out
    }

    /**
     * Fetches Malayalam, Tamil, and Hindi movies/series from [TmdbDiscoveryService] (when configured)
     * using original_language metadata and bounded concurrency.
     */
    suspend fun fetchTmdbDiscovery(
        context: Context,
        forceRefresh: Boolean = false,
    ): List<HomeCatalogItem> = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric" || !TmdbDiscoveryService.isConfigured(context)) {
            return@withContext emptyList()
        }
        val includeAdult = TmdbDiscoveryService.isAdultAllowed(context)
        val specs = listOf(
            Triple("ml", "movie", "release_date") to true,
            Triple("ml", "movie", "popularity.desc") to false,
            Triple("ml", "tv", "release_date") to true,
            Triple("ml", "tv", "popularity.desc") to false,
            Triple("ta", "movie", "popularity.desc") to false,
            Triple("hi", "movie", "popularity.desc") to false,
            Triple("ta", "tv", "popularity.desc") to false,
            Triple("hi", "tv", "popularity.desc") to false,
        )
        coroutineScope {
            specs.map { (spec, isLatest) ->
                val (langCode, mediaType, sortBy) = spec
                async {
                    val res = runCatching {
                        TmdbDiscoveryService.discover(
                            context = context,
                            mediaType = mediaType,
                            language = langCode,
                            sortBy = sortBy,
                            page = 1,
                            forceRefresh = forceRefresh,
                            includeAdult = includeAdult,
                        )
                    }.getOrNull() as? TmdbDiscoveryService.TmdbResult.Ok ?: return@async emptyList()

                    val items = res.data["items"]?.jsonArray.orEmpty()
                    items.mapNotNull { el ->
                        parseTmdbObject(el.jsonObject, isLatest = isLatest, sourceLabel = "TMDB")
                    }
                }
            }.awaitAll().flatten()
        }
    }

    /**
     * Hybrid TMDB + Trakt discovery coordinator.
     * - TMDB remains the primary metadata, poster, backdrop, and regional discovery source.
     * - Trakt (when enabled and configured) adds Trending, Popular, and Anticipated signals resolved via TMDB.
     * - Deduplicates by stable TMDB ID across sections so no duplicate posters appear.
     */
    suspend fun fetchHybridDiscovery(
        context: Context,
        forceRefresh: Boolean = false,
    ): HybridDiscoveryResult = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric" || !TmdbDiscoveryService.isConfigured(context)) {
            return@withContext HybridDiscoveryResult()
        }
        val includeAdult = TmdbDiscoveryService.isAdultAllowed(context)
        val traktActive = TraktDiscoveryService.isDiscoveryActive(context)

        coroutineScope {
            val regionalJob = async { fetchTmdbDiscovery(context, forceRefresh) }

            val tmdbTrendingMoviesJob = async { fetchTmdbSectionItems(context, "trending_movies", forceRefresh, includeAdult) }
            val tmdbTrendingTvJob = async { fetchTmdbSectionItems(context, "trending_tv", forceRefresh, includeAdult) }
            val tmdbLatestEnJob = async { fetchTmdbSectionItems(context, "latest_en", forceRefresh, includeAdult, isLatest = true) }
            val tmdbUpcomingJob = async { fetchTmdbSectionItems(context, "upcoming", forceRefresh, includeAdult, isLatest = true, sourceLabel = "TMDB · Upcoming") }
            val tmdbPopularMoviesJob = async { fetchTmdbSectionItems(context, "popular_movies", forceRefresh, includeAdult) }
            val tmdbPopularTvJob = async { fetchTmdbSectionItems(context, "popular_tv", forceRefresh, includeAdult) }

            val traktTrendingMoviesJob = async {
                if (!traktActive) emptyList()
                else TraktDiscoveryService.resolveSectionToTmdb(context, TraktDiscoveryService.Section.TRENDING_MOVIES, forceRefresh = forceRefresh, includeAdult = includeAdult)
                    .map { it.toHomeCatalogItem("Trakt · Trending") }
            }
            val traktPopularMoviesJob = async {
                if (!traktActive) emptyList()
                else TraktDiscoveryService.resolveSectionToTmdb(context, TraktDiscoveryService.Section.POPULAR_MOVIES, forceRefresh = forceRefresh, includeAdult = includeAdult)
                    .map { it.toHomeCatalogItem("Trakt · Popular") }
            }
            val traktAnticipatedJob = async {
                if (!traktActive) emptyList()
                else TraktDiscoveryService.resolveSectionToTmdb(context, TraktDiscoveryService.Section.ANTICIPATED_MOVIES, forceRefresh = forceRefresh, includeAdult = includeAdult)
                    .map { it.toHomeCatalogItem("Trakt · Anticipated", isLatest = true) }
            }
            val traktTrendingTvJob = async {
                if (!traktActive) emptyList()
                else TraktDiscoveryService.resolveSectionToTmdb(context, TraktDiscoveryService.Section.TRENDING_SHOWS, forceRefresh = forceRefresh, includeAdult = includeAdult)
                    .map { it.toHomeCatalogItem("Trakt · Trending") }
            }
            val traktPopularTvJob = async {
                if (!traktActive) emptyList()
                else TraktDiscoveryService.resolveSectionToTmdb(context, TraktDiscoveryService.Section.POPULAR_SHOWS, forceRefresh = forceRefresh, includeAdult = includeAdult)
                    .map { it.toHomeCatalogItem("Trakt · Popular") }
            }

            val regional = regionalJob.await()
            val trendingMovies = mergeHybridItems(
                primary = traktTrendingMoviesJob.await(),
                secondary = tmdbTrendingMoviesJob.await(),
            )
            val trendingMovieIds = trendingMovies.map { it.id }.toSet()

            val popularMovies = mergeHybridItems(
                primary = traktPopularMoviesJob.await(),
                secondary = tmdbPopularMoviesJob.await(),
                excludeIds = trendingMovieIds,
            )

            val upcomingMovies = tmdbUpcomingJob.await().distinctBy { it.id }.take(18)
            val anticipatedMovies = traktAnticipatedJob.await()
                .filterNot { it.id in trendingMovieIds }
                .distinctBy { it.id }
                .take(18)

            val trendingSeries = mergeHybridItems(
                primary = traktTrendingTvJob.await(),
                secondary = tmdbTrendingTvJob.await(),
            )
            val trendingSeriesIds = trendingSeries.map { it.id }.toSet()

            val popularSeries = mergeHybridItems(
                primary = traktPopularTvJob.await(),
                secondary = tmdbPopularTvJob.await(),
                excludeIds = trendingSeriesIds,
            )

            val latestEnglish = tmdbLatestEnJob.await().distinctBy { it.id }.take(18)

            HybridDiscoveryResult(
                regionalItems = regional,
                shelves = HybridDiscoveryShelves(
                    trendingMovies = trendingMovies,
                    trendingSeries = trendingSeries,
                    latestEnglishMovies = latestEnglish,
                    upcomingMovies = upcomingMovies,
                    popularMovies = popularMovies,
                    anticipatedMovies = anticipatedMovies,
                    popularSeries = popularSeries,
                ),
            )
        }
    }

    internal fun mergeHybridItems(
        primary: List<HomeCatalogItem>,
        secondary: List<HomeCatalogItem>,
        excludeIds: Set<String> = emptySet(),
        limit: Int = 18,
    ): List<HomeCatalogItem> {
        val seen = HashSet<String>(excludeIds)
        val out = ArrayList<HomeCatalogItem>(limit)
        for (item in primary + secondary) {
            if (item.posterUrl.isNullOrBlank()) continue
            if (seen.add(item.id)) {
                out += item
                if (out.size >= limit) break
            }
        }
        return out
    }

    private suspend fun fetchTmdbSectionItems(
        context: Context,
        sectionKey: String,
        forceRefresh: Boolean,
        includeAdult: Boolean,
        isLatest: Boolean = false,
        sourceLabel: String = "TMDB",
    ): List<HomeCatalogItem> {
        val res = runCatching {
            TmdbDiscoveryService.getSection(
                context = context,
                key = sectionKey,
                page = 1,
                forceRefresh = forceRefresh,
                includeAdult = includeAdult,
            )
        }.getOrNull() as? TmdbDiscoveryService.TmdbResult.Ok ?: return emptyList()

        return res.data["items"]?.jsonArray.orEmpty().mapNotNull { el ->
            parseTmdbObject(el.jsonObject, isLatest = isLatest, sourceLabel = sourceLabel, allowAnyLanguage = true)
        }
    }

    private fun parseTmdbObject(
        obj: kotlinx.serialization.json.JsonObject,
        isLatest: Boolean,
        sourceLabel: String,
        allowAnyLanguage: Boolean = false,
    ): HomeCatalogItem? {
        val title = (obj["name"] ?: obj["title"])?.jsonPrimitive?.contentOrNull ?: return null
        val langRaw = obj["originalLanguage"]?.jsonPrimitive?.contentOrNull
        val origLang = when (val norm = normalizeLanguage(langRaw)) {
            HomeContentLang.UNKNOWN -> if (allowAnyLanguage && langRaw.equals("en", true)) HomeContentLang.ENGLISH else HomeContentLang.UNKNOWN
            else -> norm
        }
        if (!allowAnyLanguage && origLang == HomeContentLang.UNKNOWN) return null
        val posterUrl = obj["posterUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val mt = if (obj["mediaType"]?.jsonPrimitive?.contentOrNull == "tv") HomeMediaKind.SERIES else HomeMediaKind.MOVIE
        val tmdbId = obj["tmdbId"]?.jsonPrimitive?.contentOrNull ?: title
        val score = (obj["score"] ?: obj["rating"])?.jsonPrimitive?.doubleOrNull
        val rawBackdrop = obj["backdropUrl"]?.jsonPrimitive?.contentOrNull
        val hdBackdrop = rawBackdrop?.replace("/t/p/w780", "/t/p/w1280")
        val genres = obj["genreIds"]?.jsonArray.orEmpty()
            .mapNotNull { g -> tmdbGenreName(g.jsonPrimitive.contentOrNull?.toIntOrNull()) }
            .take(2)
        return HomeCatalogItem(
            id = "tmdb_${mt.name.lowercase()}_$tmdbId",
            title = title,
            language = origLang,
            mediaKind = mt,
            posterUrl = posterUrl,
            backdropUrl = hdBackdrop,
            overview = obj["overview"]?.jsonPrimitive?.contentOrNull,
            year = obj["year"]?.jsonPrimitive?.contentOrNull,
            rating = score?.takeIf { it > 0.0 }?.let { String.format(java.util.Locale.US, "★ %.1f", it) },
            genres = genres,
            sourceName = sourceLabel,
            isLatest = isLatest,
            isPopular = !isLatest,
            popularityScore = score ?: 0.0,
        )
    }

    private fun TraktDiscoveryService.ResolvedDiscoveryItem.toHomeCatalogItem(
        sourceLabel: String,
        isLatest: Boolean = false,
    ): HomeCatalogItem {
        val mt = if (mediaType == "tv") HomeMediaKind.SERIES else HomeMediaKind.MOVIE
        val lang = when (originalLanguage.lowercase()) {
            "ml" -> HomeContentLang.MALAYALAM
            "ta" -> HomeContentLang.TAMIL
            "hi" -> HomeContentLang.HINDI
            "en" -> HomeContentLang.ENGLISH
            else -> HomeContentLang.UNKNOWN
        }
        return HomeCatalogItem(
            id = "tmdb_${mt.name.lowercase()}_$tmdbId",
            title = title,
            language = lang,
            mediaKind = mt,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl?.replace("/t/p/w780", "/t/p/w1280"),
            overview = overview,
            year = year,
            rating = rating?.takeIf { it > 0.0 }?.let { String.format(java.util.Locale.US, "★ %.1f", it) },
            genres = genres.take(2),
            sourceName = sourceLabel,
            isLatest = isLatest,
            isPopular = !isLatest,
            popularityScore = popularityScore,
        )
    }

    /**
     * Enriches top TMDB Hero items with real runtime and genres via cached [TmdbDiscoveryService.getDetail].
     */
    suspend fun enrichHeroMetadata(
        context: Context,
        heroes: List<HomeHeroItem>,
    ): List<HomeHeroItem> = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric" || !TmdbDiscoveryService.isConfigured(context) || heroes.isEmpty()) {
            return@withContext heroes
        }
        coroutineScope {
            heroes.map { hero ->
                async {
                    if (!hero.id.startsWith("tmdb_")) return@async hero
                    val parts = hero.id.removePrefix("tmdb_").split('_')
                    val mt = if (parts.firstOrNull() == "series") "tv" else "movie"
                    val tmdbId = parts.getOrNull(1)?.toLongOrNull() ?: return@async hero
                    val detail = runCatching { TmdbDiscoveryService.getDetail(context, mt, tmdbId) }
                        .getOrNull() as? TmdbDiscoveryService.TmdbResult.Ok ?: return@async hero
                    val d = detail.data
                    val runtimeMin = d["runtimeMin"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                    val runtimeStr = runtimeMin?.takeIf { it > 0 }?.let {
                        val h = it / 60; val m = it % 60
                        if (h > 0) "${h}h ${m}m" else "${m}m"
                    }
                    val genres = d["genres"]?.jsonArray.orEmpty()
                        .mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { g -> g.isNotBlank() } }
                        .take(2)
                    val hdBackdrop = d["backdropUrl"]?.jsonPrimitive?.contentOrNull?.replace("/t/p/w780", "/t/p/w1280")
                    val year = d["year"]?.jsonPrimitive?.contentOrNull
                    val sub = (listOfNotNull(year) + genres).joinToString(" · ").ifBlank { hero.subtitle }
                    hero.copy(
                        backdropUrl = hdBackdrop ?: hero.backdropUrl,
                        runtime = runtimeStr ?: hero.runtime,
                        subtitle = sub,
                    )
                }
            }.awaitAll()
        }
    }

    private fun tmdbGenreName(id: Int?): String? = when (id) {
        28 -> "Action"; 12 -> "Adventure"; 16 -> "Animation"; 35 -> "Comedy"; 80 -> "Crime"
        99 -> "Documentary"; 18 -> "Drama"; 10751 -> "Family"; 14 -> "Fantasy"; 36 -> "History"
        27 -> "Horror"; 10402 -> "Music"; 9648 -> "Mystery"; 10749 -> "Romance"; 878 -> "Sci-Fi"
        53 -> "Thriller"; 10752 -> "War"; 37 -> "Western"; 10759 -> "Action & Adventure"
        10765 -> "Sci-Fi & Fantasy"; else -> null
    }

    fun fromRegionalReleases(items: List<RegionalReleaseItem>): List<HomeCatalogItem> =
        items.mapNotNull { r ->
            val lang = when (r.language) {
                RegionalLang.MALAYALAM -> HomeContentLang.MALAYALAM
                RegionalLang.TAMIL -> HomeContentLang.TAMIL
                RegionalLang.ALL -> HomeContentLang.UNKNOWN
            }
            if (lang == HomeContentLang.UNKNOWN) return@mapNotNull null
            HomeCatalogItem(
                id = r.id,
                title = r.title,
                language = lang,
                mediaKind = HomeMediaKind.MOVIE,
                posterUrl = r.posterUrl,
                backdropUrl = r.backdropUrl,
                overview = r.overview,
                year = r.subtitle,
                rating = r.rating,
                runtime = r.runtime,
                genres = r.genres.take(2),
                sourceName = r.onlineItem?.api,
                isLatest = true,
                onlineItem = r.onlineItem,
            )
        }

    private fun HomeCatalogItem.toHeroItem(): HomeHeroItem = HomeHeroItem(
        id = id,
        title = title,
        badge = "${language.label} · ${if (mediaKind == HomeMediaKind.SERIES) "Series" else "Movie"}",
        isFresh = isLatest,
        subtitle = (listOfNotNull(year) + genres.take(2)).joinToString(" · ").ifBlank { sourceName },
        description = overview,
        backdropUrl = backdropUrl ?: posterUrl,
        posterUrl = posterUrl,
        headers = headers,
        rating = rating,
        runtime = runtime,
        sourceName = sourceName,
        primaryCtaLabel = if (onlineItem != null) "Watch now" else "Find & Watch",
        secondaryCtaLabel = "Details",
        onlineItem = onlineItem,
    )
}
