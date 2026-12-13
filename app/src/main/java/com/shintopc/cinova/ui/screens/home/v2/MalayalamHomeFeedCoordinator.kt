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
    UNKNOWN("unknown", "Unknown"),
}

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
            .filter { it.language != HomeContentLang.UNKNOWN && it.title.isNotBlank() }
            .distinctBy { dedupeKey(it) }

        if (eligible.isEmpty()) return MalayalamHomeFeed()

        val mlAll = eligible.filter { it.language == HomeContentLang.MALAYALAM }
        val taAll = eligible.filter { it.language == HomeContentLang.TAMIL }
        val hiAll = eligible.filter { it.language == HomeContentLang.HINDI }

        // Hero: Malayalam movies & series first; Tamil/Hindi only if Malayalam hero content < 3
        val mlHeroCandidates = mlAll.sortedWith(
            compareByDescending<HomeCatalogItem> { it.backdropUrl != null }
                .thenByDescending { it.isLatest || it.isPopular }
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

        // Enforce ~75% Malayalam / 25% secondary (Tamil + Hindi) budget when Malayalam content is present
        val mlCount = (malayalamMovies.size + malayalamSeries.size + latestMlUnique.size + popularMlUnique.size)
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
    suspend fun fetchTmdbDiscovery(context: Context): List<HomeCatalogItem> = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric" || !TmdbDiscoveryService.isConfigured(context)) {
            return@withContext emptyList()
        }
        val includeAdult = TmdbDiscoveryService.isAdultAllowed(context)
        val specs = listOf(
            Triple("ml", "movie", "release_date") to true,
            Triple("ml", "movie", "popularity.desc") to false,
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
                            includeAdult = includeAdult,
                        )
                    }.getOrNull() as? TmdbDiscoveryService.TmdbResult.Ok ?: return@async emptyList()

                    val items = res.data["items"]?.jsonArray.orEmpty()
                    items.mapNotNull { el ->
                        val obj = el.jsonObject
                        val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val origLang = normalizeLanguage(obj["originalLanguage"]?.jsonPrimitive?.contentOrNull)
                        if (origLang == HomeContentLang.UNKNOWN) return@mapNotNull null
                        val mt = if (obj["mediaType"]?.jsonPrimitive?.contentOrNull == "tv") HomeMediaKind.SERIES else HomeMediaKind.MOVIE
                        val tmdbId = obj["tmdbId"]?.jsonPrimitive?.contentOrNull ?: title
                        HomeCatalogItem(
                            id = "tmdb_${mt.name.lowercase()}_$tmdbId",
                            title = title,
                            language = origLang,
                            mediaKind = mt,
                            posterUrl = obj["posterUrl"]?.jsonPrimitive?.contentOrNull,
                            backdropUrl = obj["backdropUrl"]?.jsonPrimitive?.contentOrNull,
                            overview = obj["overview"]?.jsonPrimitive?.contentOrNull,
                            year = obj["year"]?.jsonPrimitive?.contentOrNull,
                            rating = obj["rating"]?.jsonPrimitive?.doubleOrNull
                                ?.takeIf { it > 0.0 }
                                ?.let { String.format(java.util.Locale.US, "★ %.1f", it) },
                            sourceName = "TMDB",
                            isLatest = isLatest,
                            isPopular = !isLatest,
                            popularityScore = obj["rating"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                        )
                    }
                }
            }.awaitAll().flatten()
        }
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
                year = r.subtitle,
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
        subtitle = listOfNotNull(year, sourceName).joinToString(" · ").ifBlank { null },
        description = overview,
        backdropUrl = backdropUrl ?: posterUrl,
        posterUrl = posterUrl,
        headers = headers,
        rating = rating,
        sourceName = sourceName,
        primaryCtaLabel = if (onlineItem != null) "Watch now" else "Find & Watch",
        secondaryCtaLabel = "Details",
        onlineItem = onlineItem,
    )
}
