package com.shintopc.cinova.sources.torrent

import com.shintopc.cinova.network.HttpClientProvider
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

private fun formatBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return if (gb >= 1.0) "%.2f GB".format(gb) else "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
