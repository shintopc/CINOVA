package com.shintopc.cinova.sources.torrent

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpMethod
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkResult
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Additional pure-JVM JSON torrent providers migrated from Android Torrent Hub (no Cloudflare).
 */
class ThePirateBayTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "tpb"
    override val name = "ThePirateBay"

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = fetchText(httpClient, "https://apibay.org/q.php?q=$q&cat=0") ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val hash = o.optString("info_hash").takeIf { it.isNotBlank() && it != "0000000000000000000000000000000000000000" } ?: continue
                val title = o.optString("name").takeIf { it.isNotBlank() } ?: continue
                val bytes = o.optString("size").toLongOrNull() ?: 0L
                add(
                    TorrentResultItem(
                        title = title,
                        magnetUri = "magnet:?xt=urn:btih:$hash&dn=${URLEncoder.encode(title, Charsets.UTF_8)}",
                        providerId = id,
                        providerName = name,
                        sizeLabel = if (bytes > 0L) formatBytes(bytes) else "",
                        seeders = o.optString("seeders").toIntOrNull() ?: 0,
                        leechers = o.optString("leechers").toIntOrNull() ?: 0,
                        infoHash = hash,
                    ),
                )
            }
        }
    }
}

class AnimeToshoTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "animetosho"
    override val name = "AnimeTosho"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.ANIME)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = fetchText(httpClient, "https://feed.animetosho.org/json?q=$q") ?: return emptyList()
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                val magnet = o.optString("magnet_uri").takeIf { it.isNotBlank() } ?: continue
                val bytes = o.optLong("total_size", 0L)
                add(
                    TorrentResultItem(
                        title = title,
                        magnetUri = magnet,
                        providerId = id,
                        providerName = name,
                        sizeLabel = if (bytes > 0L) formatBytes(bytes) else "",
                        seeders = o.optInt("seeders", 0),
                        leechers = o.optInt("leechers", 0),
                        infoHash = o.optString("info_hash"),
                    ),
                )
            }
        }
    }
}

class SubsPleaseTorrentProvider(private val httpClient: HttpClientProvider) : TorrentSearchProvider {
    override val id = "subsplease"
    override val name = "SubsPlease"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.ANIME)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query, Charsets.UTF_8)
        val body = fetchText(httpClient, "https://subsplease.org/api/?f=search&tz=UTC&s=$q") ?: return emptyList()
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<TorrentResultItem>()
        obj.keys().forEach { key ->
            val entry = obj.optJSONObject(key) ?: return@forEach
            val show = entry.optString("show").ifBlank { key }
            val ep = entry.optString("episode")
            val downloads = entry.optJSONArray("downloads") ?: return@forEach
            for (i in 0 until downloads.length()) {
                val d = downloads.optJSONObject(i) ?: continue
                val magnet = d.optString("magnet").takeIf { it.isNotBlank() } ?: continue
                val res = d.optString("res")
                out += TorrentResultItem(
                    title = "$show - $ep [${res}p]".trim(),
                    magnetUri = magnet,
                    providerId = id,
                    providerName = name,
                    sizeLabel = "${res}p",
                )
            }
        }
        return out
    }
}

private suspend fun fetchText(client: HttpClientProvider, url: String): String? =
    when (val res = client.getText(url)) {
        is NetworkResult.Success -> res.value.takeIf { it.isNotEmpty() }
        is NetworkResult.Failure -> null
    }

private suspend fun postJsonText(client: HttpClientProvider, url: String, jsonBody: String): String? =
    when (
        val res = client.execute(
            HttpRequest(
                url = url,
                method = HttpMethod.POST,
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
                body = jsonBody.toByteArray(Charsets.UTF_8),
            ),
        )
    ) {
        is NetworkResult.Success -> if (res.value.isSuccessful) res.value.bodyText().takeIf { it.isNotEmpty() } else null
        is NetworkResult.Failure -> null
    }

/**
 * Public-domain and openly licensed media archive via Internet Archive JSON API (no Cloudflare).
 */
class InternetArchiveTorrentProvider(
    private val httpClient: HttpClientProvider,
    private val baseUrl: String = "https://archive.org",
) : TorrentSearchProvider {
    override val id = "internetarchive"
    override val name = "InternetArchive"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.MOVIES)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val q = URLEncoder.encode(query.trim(), Charsets.UTF_8)
        val mediatype = if (category == TorrentCategory.MOVIES) "%20AND%20mediatype%3A(movies)" else ""
        val url = "${baseUrl.trimEnd('/')}/advancedsearch.php?q=title%3A($q)$mediatype&fl[]=title,item_size,identifier,btih&rows=40&page=1&output=json"
        val body = fetchText(httpClient, url) ?: return emptyList()
        val docs = runCatching { JSONObject(body).optJSONObject("response")?.optJSONArray("docs") }.getOrNull() ?: return emptyList()
        return buildList(docs.length()) {
            for (i in 0 until docs.length()) {
                val o = docs.optJSONObject(i) ?: continue
                val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                val hash = o.optString("btih").lowercase().trim().takeIf { it.isNotBlank() } ?: continue
                val bytes = o.optLong("item_size", 0L)
                add(
                    TorrentResultItem(
                        title = title,
                        magnetUri = "magnet:?xt=urn:btih:$hash&dn=${URLEncoder.encode(title, Charsets.UTF_8)}",
                        providerId = id,
                        providerName = name,
                        sizeLabel = if (bytes > 0L) formatBytes(bytes) else "",
                        infoHash = hash,
                    ),
                )
            }
        }
    }
}

/**
 * Official Knaben JSON POST API (no Cloudflare).
 */
class KnabenTorrentProvider(
    private val httpClient: HttpClientProvider,
    private val apiUrl: String = "https://api.knaben.org/v1",
) : TorrentSearchProvider {
    override val id = "knaben"
    override val name = "Knaben"
    override val supportedCategories = setOf(TorrentCategory.ALL, TorrentCategory.MOVIES, TorrentCategory.SERIES, TorrentCategory.ANIME)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> {
        val catIds = when (category) {
            TorrentCategory.MOVIES -> listOf(3000000)
            TorrentCategory.SERIES -> listOf(2000000)
            TorrentCategory.ANIME -> listOf(6000000)
            else -> emptyList()
        }
        val payload = JSONObject()
            .put("query", query.trim())
            .put("size", 50)
            .put("order_by", "seeders")
            .put("order_direction", "desc")
            .put("hide_unsafe", true)
            .apply { if (catIds.isNotEmpty()) put("categories", JSONArray(catIds)) }
            .toString()

        val body = postJsonText(httpClient, apiUrl, payload) ?: return emptyList()
        val hits = runCatching { JSONObject(body).optJSONArray("hits") }.getOrNull() ?: return emptyList()
        return buildList(hits.length()) {
            for (i in 0 until hits.length()) {
                val o = hits.optJSONObject(i) ?: continue
                val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                val magnet = o.optString("magnetUrl").takeIf { it.isNotBlank() } ?: continue
                val bytes = o.optLong("bytes", 0L)
                add(
                    TorrentResultItem(
                        title = title,
                        magnetUri = magnet,
                        providerId = id,
                        providerName = name,
                        sizeLabel = if (bytes > 0L) formatBytes(bytes) else "",
                        seeders = o.optInt("seeders", 0),
                        leechers = o.optInt("peers", 0),
                        infoHash = o.optString("hash"),
                    ),
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) "%.2f GB".format(gb) else "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
