package com.shintopc.cinova.sources.torrent

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.NetworkResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class TorrentCategory { ALL, MOVIES, SERIES, ANIME }

enum class TorrentProviderStatus {
    IMPLEMENTED_PENDING_LIVE,
    CLOUDFLARE_REQUIRED,
    UNSUPPORTED,
}

data class TorrentResultItem(
    val title: String,
    val magnetUri: String,
    val providerId: String,
    val providerName: String,
    val sizeLabel: String = "",
    val seeders: Int = 0,
    val leechers: Int = 0,
    val infoHash: String = "",
) {
    val isValidMagnet: Boolean get() = magnetUri.startsWith("magnet:?xt=urn:btih:", ignoreCase = true)
}

interface TorrentSearchProvider {
    val id: String
    val name: String
    val status: TorrentProviderStatus get() = TorrentProviderStatus.IMPLEMENTED_PENDING_LIVE
    val supportedCategories: Set<TorrentCategory> get() = setOf(TorrentCategory.ALL)
    val enabledByDefault: Boolean get() = true

    suspend fun search(query: String, category: TorrentCategory = TorrentCategory.ALL): List<TorrentResultItem>
}

data class TorrentSearchBatch(
    val items: List<TorrentResultItem>,
    val errors: Map<String, String>,
)

class TorrentSearchEngine(
    private val providers: List<TorrentSearchProvider>,
    private val defaultTimeoutMs: Long = 12_000L,
) {
    private val disabledIds = ConcurrentHashMap.newKeySet<String>()

    fun allProviders(): List<TorrentSearchProvider> = providers
    fun isEnabled(id: String): Boolean = id !in disabledIds
    fun setEnabled(id: String, enabled: Boolean) {
        if (enabled) disabledIds.remove(id) else disabledIds.add(id)
    }

    suspend fun search(
        query: String,
        category: TorrentCategory = TorrentCategory.ALL,
        timeoutMs: Long = defaultTimeoutMs,
    ): TorrentSearchBatch = coroutineScope {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@coroutineScope TorrentSearchBatch(emptyList(), emptyMap())

        val errors = ConcurrentHashMap<String, String>()
        val targets = providers.filter { it.id !in disabledIds && it.status != TorrentProviderStatus.CLOUDFLARE_REQUIRED && it.status != TorrentProviderStatus.UNSUPPORTED }
        val items = targets.map { provider ->
            async {
                try {
                    withTimeoutOrNull(timeoutMs) {
                        provider.search(cleanQuery, category)
                    } ?: run {
                        errors[provider.id] = "Timed out after ${timeoutMs}ms"
                        emptyList()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    errors[provider.id] = t.message ?: "Search error"
                    emptyList()
                }
            }
        }.awaitAll()
            .flatten()
            .filter { it.isValidMagnet }
            .sortedByDescending { it.seeders }

        TorrentSearchBatch(items = items, errors = errors.toMap())
    }
}

class YtsTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "yts"
    override val name = "YTS"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.MOVIES)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = getText(httpClient, "https://yts.mx/api/v2/list_movies.json?query_term=$q&limit=20") ?: return emptyList()
        val movies = JSONObject(body).optJSONObject("data")?.optJSONArray("movies") ?: return emptyList()
        val out = mutableListOf<TorrentResultItem>()
        for (i in 0 until movies.length()) {
            val m = movies.optJSONObject(i) ?: continue
            val title = m.optString("title_long").ifBlank { m.optString("title") }
            val torrents = m.optJSONArray("torrents") ?: continue
            for (j in 0 until torrents.length()) {
                val t = torrents.optJSONObject(j) ?: continue
                val hash = t.optString("hash").takeIf { it.isNotBlank() } ?: continue
                val quality = t.optString("quality")
                val encTitle = URLEncoder.encode("$title $quality", Charsets.UTF_8)
                out += TorrentResultItem(
                    title = "$title [$quality]",
                    magnetUri = "magnet:?xt=urn:btih:$hash&dn=$encTitle",
                    providerId = id,
                    providerName = name,
                    sizeLabel = t.optString("size"),
                    seeders = t.optInt("seeds", 0),
                    leechers = t.optInt("peers", 0),
                    infoHash = hash,
                )
            }
        }
        return out
    }
}

class TorrentsCsvTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "torrents_csv"
    override val name = "TorrentsCSV"

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = getText(httpClient, "https://torrents-csv.com/service/search?q=$q&size=25") ?: return emptyList()
        val arr = JSONObject(body).optJSONArray("torrents") ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val hash = o.optString("infohash").takeIf { it.isNotBlank() } ?: continue
                val nameText = o.optString("name").ifBlank { hash }
                val encName = URLEncoder.encode(nameText, Charsets.UTF_8)
                val bytes = o.optLong("size_bytes", 0L)
                add(
                    TorrentResultItem(
                        title = nameText,
                        magnetUri = "magnet:?xt=urn:btih:$hash&dn=$encName",
                        providerId = id,
                        providerName = name,
                        sizeLabel = if (bytes > 0L) formatTorrentBytes(bytes) else "",
                        seeders = o.optInt("seeders", 0),
                        leechers = o.optInt("leechers", 0),
                        infoHash = hash,
                    ),
                )
            }
        }
    }
}

class NyaaTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "nyaa"
    override val name = "Nyaa"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.ANIME)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = getText(httpClient, "https://nyaa.si/?page=rss&q=$q&c=1_0&f=0") ?: return emptyList()
        val doc = Jsoup.parse(body, "", Parser.xmlParser())
        return doc.select("item").mapNotNull { item ->
            val title = item.selectFirst("title")?.text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val hash = item.getElementsByTag("nyaa:infoHash").firstOrNull()?.text()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val enc = URLEncoder.encode(title, Charsets.UTF_8)
            TorrentResultItem(
                title = title,
                magnetUri = "magnet:?xt=urn:btih:$hash&dn=$enc",
                providerId = id,
                providerName = name,
                sizeLabel = item.getElementsByTag("nyaa:size").firstOrNull()?.text().orEmpty(),
                seeders = item.getElementsByTag("nyaa:seeders").firstOrNull()?.text()?.toIntOrNull() ?: 0,
                leechers = item.getElementsByTag("nyaa:leechers").firstOrNull()?.text()?.toIntOrNull() ?: 0,
                infoHash = hash,
            )
        }
    }
}

class TorznabTorrentProvider(
    override val id: String,
    override val name: String,
    private val baseUrl: String,
    private val apiKey: String,
    private val httpClient: HttpClientProvider,
) : TorrentSearchProvider {
    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val key = URLEncoder.encode(apiKey, Charsets.UTF_8)
        val sep = if (baseUrl.contains('?')) '&' else '?'
        val url = "${baseUrl}${sep}t=search&q=$q&apikey=$key"
        val body = getText(httpClient, url) ?: return emptyList()
        val doc = Jsoup.parse(body, "", Parser.xmlParser())
        return doc.select("item").mapNotNull { item ->
            val title = item.selectFirst("title")?.text()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val magnetAttr = item.getElementsByTag("torznab:attr")
                .firstOrNull { it.attr("name").equals("magneturl", true) }?.attr("value").orEmpty()
            val hashAttr = item.getElementsByTag("torznab:attr")
                .firstOrNull { it.attr("name").equals("infohash", true) }?.attr("value").orEmpty()
            val magnet = magnetAttr.ifBlank {
                if (hashAttr.isNotBlank()) "magnet:?xt=urn:btih:$hashAttr&dn=${URLEncoder.encode(title, Charsets.UTF_8)}" else ""
            }
            if (magnet.isBlank()) return@mapNotNull null
            val seeders = item.getElementsByTag("torznab:attr")
                .firstOrNull { it.attr("name").equals("seeders", true) }?.attr("value")?.toIntOrNull() ?: 0
            TorrentResultItem(
                title = title,
                magnetUri = magnet,
                providerId = id,
                providerName = name,
                seeders = seeders,
                infoHash = hashAttr,
            )
        }
    }
}

private suspend fun getText(client: HttpClientProvider, url: String): String? =
    when (val res = client.getText(url)) {
        is NetworkResult.Success -> if (res.value.isNotEmpty()) res.value else null
        is NetworkResult.Failure -> null
    }

private fun formatTorrentBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) "%.2f GB".format(gb) else "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
