/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.cache.DataCache
import com.shintopc.cinova.network.NetworkClient
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

enum class RegionalLang(val label: String, val shortCode: String) {
    ALL("All", "ALL"),
    MALAYALAM("Malayalam", "ML"),
    TAMIL("Tamil", "TA"),
}

@Immutable
data class RegionalReleaseItem(
    val id: String,
    val title: String,
    val language: RegionalLang,
    val posterUrl: String?,
    val backdropUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitle: String? = null,
    val overview: String? = null,
    val rating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
    val onlineItem: OnlineItem? = null,
)

@Serializable
private data class CachedDiscoveryItem(
    val id: String,
    val title: String,
    val lang: String,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val subtitle: String? = null,
    val overview: String? = null,
    val rating: String? = null,
    val runtime: String? = null,
    val genres: List<String> = emptyList(),
)

/**
 * Extracts and discovers Malayalam & Tamil new releases from:
 * 1) Installed extensions (`ExtensionFeed`) — directly playable in CINOVA.
 * 2) Keyless public discovery (Wikidata SPARQL + Cinemeta) — opens Search when tapped.
 */
object RegionalReleases {

    private const val CACHE_NS = "regional_releases"
    private const val CACHE_KEY = "ml_ta_v2"
    private const val CACHE_TTL_MS = 6L * 60 * 60 * 1000
    private val UA = "CINOVA/" + BuildConfig.VERSION_NAME + " (https://github.com/shintopc/CINOVA; regional releases)"
    private val json = Json { ignoreUnknownKeys = true }

    private val ML_PATTERN = Regex("(?i)\\b(malayalam|mollywood|mal)\\b|മലയാളം")
    private val TA_PATTERN = Regex("(?i)\\b(tamil|kollywood|tam)\\b|தமிழ்")
    private val NEW_ROW_PATTERN = Regex("(?i)\\b(latest|new|recent|recently|release[sd]?|added|2025|2026|trending|now)\\b")
    private val NORMALIZE_TITLE = Regex("[^a-z0-9]")

    fun detectLanguage(
        providerLang: String?,
        rowTitle: String?,
        itemName: String?,
        tags: List<String> = emptyList(),
    ): RegionalLang? {
        val pLang = providerLang?.trim()?.lowercase().orEmpty()
        val combinedText = buildString {
            if (!rowTitle.isNullOrBlank()) append(rowTitle).append(' ')
            if (!itemName.isNullOrBlank()) append(itemName).append(' ')
            tags.forEach { append(it).append(' ') }
        }
        return when {
            pLang == "ml" || pLang == "malayalam" || ML_PATTERN.containsMatchIn(combinedText) -> RegionalLang.MALAYALAM
            pLang == "ta" || pLang == "tamil" || TA_PATTERN.containsMatchIn(combinedText) -> RegionalLang.TAMIL
            else -> null
        }
    }

    /**
     * Collects Malayalam & Tamil items from already-loaded extension rows, prioritizing
     * "new / latest / recent" rows and deduplicating by normalized title.
     */
    fun fromExtensions(
        channels: List<Pair<String, List<OnlineRow>>>,
        providers: List<MainAPI>,
        max: Int = 24,
    ): List<RegionalReleaseItem> {
        val langByProvider = providers.associate { p ->
            p.name to runCatching { p.lang }.getOrNull()
        }
        val candidates = ArrayList<Pair<Boolean, RegionalReleaseItem>>()
        val seen = HashSet<String>()

        for ((apiName, rows) in channels) {
            val providerLang = langByProvider[apiName]
            for (row in rows) {
                val isNewRow = NEW_ROW_PATTERN.containsMatchIn(row.title)
                for (item in row.items) {
                    val lang = detectLanguage(providerLang, row.title, item.name, item.tags.map { it.label }) ?: continue
                    val normKey = "${lang.shortCode}:${normalizeTitle(item.name)}"
                    if (!seen.add(normKey)) continue
                    candidates += isNewRow to RegionalReleaseItem(
                        id = "ext_${item.key}",
                        title = item.name,
                        language = lang,
                        posterUrl = item.posterUrl,
                        headers = item.posterHeaders,
                        subtitle = apiName,
                        onlineItem = item,
                    )
                }
            }
        }
        return candidates
            .sortedByDescending { it.first }
            .map { it.second }
            .take(max)
    }

    /**
     * Merges extension releases (playable directly) with discovery releases (search-backed),
     * deduplicating by normalized title and applying [filter].
     */
    fun merge(
        extensionItems: List<RegionalReleaseItem>,
        discoveryItems: List<RegionalReleaseItem>,
        filter: RegionalLang,
        max: Int = 24,
    ): List<RegionalReleaseItem> {
        val seen = HashSet<String>()
        val merged = ArrayList<RegionalReleaseItem>(max)
        for (item in extensionItems + discoveryItems) {
            if (filter != RegionalLang.ALL && item.language != filter) continue
            val norm = normalizeTitle(item.title)
            if (norm.isNotEmpty() && !seen.add("${item.language.shortCode}:$norm")) continue
            merged += item
            if (merged.size >= max) break
        }
        return merged
    }

    /**
     * Fetches recent Malayalam (`wd:Q36236`) and Tamil (`wd:Q5885`) films from Wikidata SPARQL
     * with Cinemeta posters, cached for 6 hours via [DataCache]. Safe off-main-thread; never throws.
     */
    suspend fun fetchDiscovery(context: Context): List<RegionalReleaseItem> = withContext(Dispatchers.IO) {
        if (Build.FINGERPRINT == "robolectric") return@withContext emptyList()
        runCatching {
            DataCache.read(CACHE_NS, CACHE_KEY, CACHE_TTL_MS)?.let { raw ->
                val cached = json.decodeFromString<List<CachedDiscoveryItem>>(raw)
                if (cached.isNotEmpty()) return@withContext cached.map { it.toUi() }
            }
        }

        val sparql = """
            SELECT DISTINCT ?item ?title ?imdb ?date ?langCode WHERE {
              VALUES (?langEntity ?langCode) { (wd:Q36236 "ml") (wd:Q5885 "ta") }
              ?item wdt:P31 wd:Q11424;
                    wdt:P364 ?langEntity;
                    wdt:P345 ?imdb;
                    wdt:P577 ?date;
                    rdfs:label ?title.
              FILTER(LANG(?title) = "en")
              FILTER(?date >= "2024-06-01T00:00:00Z"^^xsd:dateTime)
            }
            ORDER BY DESC(?date)
            LIMIT 24
        """.trimIndent()

        val client = NetworkClient.get()
        val url = "https://query.wikidata.org/sparql".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("query", sparql)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/sparql-results+json")
            .header("User-Agent", UA)
            .build()

        val rows = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList<CachedDiscoveryItem>()
                val body = resp.body.string()
                val bindings = json.parseToJsonElement(body)
                    .jsonObject["results"]?.jsonObject
                    ?.get("bindings")?.jsonArray
                    ?: return@use emptyList()
                bindings.mapNotNull { el ->
                    val obj = el.jsonObject
                    val title = obj["title"]?.jsonObject?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                    val imdb = obj["imdb"]?.jsonObject?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                    val lang = obj["langCode"]?.jsonObject?.get("value")?.jsonPrimitive?.content ?: return@mapNotNull null
                    val date = obj["date"]?.jsonObject?.get("value")?.jsonPrimitive?.content?.take(4)
                    CachedDiscoveryItem(
                        id = "tmdb_imdb_$imdb",
                        title = title,
                        lang = lang,
                        posterUrl = "https://images.metahub.space/poster/medium/$imdb/img",
                        subtitle = date ?: "New release",
                    )
                }.distinctBy { it.id }
            }
        }.getOrDefault(emptyList())

        // Verify/enrich via Cinemeta so real backdrops, IMDb ratings, runtimes, and genres are available.
        val enriched = coroutineScope {
            rows.take(16).map { item ->
                async {
                    val imdb = item.id.removePrefix("tmdb_imdb_")
                    fetchCinemetaMeta(client, imdb, item)
                }
            }.awaitAll()
        }

        if (enriched.isNotEmpty()) {
            runCatching { DataCache.write(CACHE_NS, CACHE_KEY, json.encodeToString(enriched)) }
        }
        enriched.map { it.toUi() }
    }

    private fun fetchCinemetaMeta(
        client: okhttp3.OkHttpClient,
        imdb: String,
        fallback: CachedDiscoveryItem,
    ): CachedDiscoveryItem = runCatching {
        val req = Request.Builder()
            .url("https://v3-cinemeta.strem.io/meta/movie/$imdb.json")
            .header("User-Agent", UA)
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use fallback
            val meta = json.parseToJsonElement(resp.body.string()).jsonObject["meta"]?.jsonObject ?: return@use fallback
            val poster = meta["poster"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: fallback.posterUrl
            val bg = meta["background"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: "https://images.metahub.space/background/medium/$imdb/img"
            val desc = meta["description"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val imdbRating = meta["imdbRating"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
            val runtime = meta["runtime"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            val genres = meta["genres"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { g -> g.isNotBlank() } }.orEmpty()
            val release = meta["releaseInfo"]?.jsonPrimitive?.contentOrNull?.take(4)?.takeIf { it.isNotBlank() } ?: fallback.subtitle
            fallback.copy(
                posterUrl = poster,
                backdropUrl = bg,
                subtitle = release,
                overview = desc,
                rating = imdbRating?.let { "IMDb $it" },
                runtime = runtime,
                genres = genres,
            )
        }
    }.getOrDefault(fallback)

    private fun CachedDiscoveryItem.toUi(): RegionalReleaseItem = RegionalReleaseItem(
        id = id,
        title = title,
        language = if (lang == "ta") RegionalLang.TAMIL else RegionalLang.MALAYALAM,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        subtitle = subtitle,
        overview = overview,
        rating = rating,
        runtime = runtime,
        genres = genres,
        onlineItem = null,
    )

    private fun normalizeTitle(raw: String): String =
        raw.lowercase().replace(NORMALIZE_TITLE, "")
}
