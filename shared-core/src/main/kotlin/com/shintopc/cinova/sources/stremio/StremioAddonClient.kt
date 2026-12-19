package com.shintopc.cinova.sources.stremio

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.NetworkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Pure-JVM Stremio HTTP addon client supporting manifest loading, catalog browsing, search, and
 * HTTP stream resolution.
 */
class StremioAddonClient(
    private val client: HttpClientProvider,
) {
    companion object {
        const val CINEMETA_MANIFEST = "https://v3-cinemeta.strem.io/manifest.json"
    }

    suspend fun fetchManifest(manifestUrl: String): Result<StremioAddon> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = normalizeManifestUrl(manifestUrl)
            val body = getString(normalized)
            parseManifest(normalized, body)
        }
    }

    suspend fun fetchCatalog(
        addon: StremioAddon,
        catalog: StremioCatalog,
        searchQuery: String? = null,
    ): Result<List<StremioMetaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = if (!searchQuery.isNullOrBlank()) {
                val q = URLEncoder.encode(searchQuery.trim(), Charsets.UTF_8)
                "${addon.base}/catalog/${catalog.type}/${catalog.id}/search=$q.json"
            } else {
                "${addon.base}/catalog/${catalog.type}/${catalog.id}.json"
            }
            parseCatalog(getString(url), fallbackType = catalog.type)
        }
    }

    suspend fun fetchStreams(
        addons: List<StremioAddon>,
        type: String,
        id: String,
    ): List<StremioStreamItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<StremioStreamItem>()
        for (addon in addons) {
            if (!addon.supports("stream", type, id)) continue
            val encodedId = URLEncoder.encode(id, Charsets.UTF_8)
            val url = "${addon.base}/stream/$type/$encodedId.json"
            val body = runCatching { getString(url) }.getOrNull() ?: continue
            out += parseStreams(body, addon.name)
        }
        out
    }

    fun normalizeManifestUrl(raw: String): String {
        val trimmed = raw.trim().replace("stremio://", "https://")
        return if (trimmed.endsWith("/manifest.json")) trimmed else "${trimmed.trimEnd('/')}/manifest.json"
    }

    fun parseManifest(manifestUrl: String, jsonText: String): StremioAddon {
        val o = JSONObject(jsonText)
        val types = o.optJSONArray("types").toStringList()
        val idPrefixes = o.optJSONArray("idPrefixes")?.toStringList()
        val resources = parseResources(o.optJSONArray("resources"))
        val catalogs = parseCatalogs(o.optJSONArray("catalogs"))
        return StremioAddon(
            manifestUrl = manifestUrl,
            id = o.optString("id").ifBlank { manifestUrl },
            name = o.optString("name").ifBlank { "Stremio Addon" },
            version = o.optString("version").ifBlank { "0.0.0" },
            description = o.optString("description"),
            logo = o.optString("logo").takeIf { it.isNotBlank() },
            types = types,
            idPrefixes = idPrefixes,
            resources = resources,
            catalogs = catalogs,
        )
    }

    fun parseCatalog(jsonText: String, fallbackType: String): List<StremioMetaItem> {
        val o = JSONObject(jsonText)
        val metas = o.optJSONArray("metas") ?: return emptyList()
        return buildList(metas.length()) {
            for (i in 0 until metas.length()) {
                val item = metas.optJSONObject(i) ?: continue
                val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = item.optString("name").takeIf { it.isNotBlank() } ?: continue
                add(
                    StremioMetaItem(
                        id = id,
                        type = item.optString("type").ifBlank { fallbackType },
                        name = name,
                        poster = item.optString("poster").takeIf { it.isNotBlank() },
                        description = item.optString("description").takeIf { it.isNotBlank() },
                        releaseInfo = item.optString("releaseInfo").takeIf { it.isNotBlank() },
                    ),
                )
            }
        }
    }

    fun parseStreams(jsonText: String, addonName: String): List<StremioStreamItem> {
        val o = JSONObject(jsonText)
        val streams = o.optJSONArray("streams") ?: return emptyList()
        return buildList(streams.length()) {
            for (i in 0 until streams.length()) {
                val s = streams.optJSONObject(i) ?: continue
                val url = s.optString("url").takeIf { it.startsWith("http", ignoreCase = true) } ?: continue
                val title = s.optString("title").ifBlank {
                    s.optString("name").ifBlank { addonName }
                }
                val headers = parseHeaders(s.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request"))
                add(
                    StremioStreamItem(
                        url = url,
                        title = title,
                        addonName = addonName,
                        headers = headers,
                    ),
                )
            }
        }
    }

    private fun parseResources(arr: JSONArray?): List<StremioResource> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val entry = arr.opt(i) ?: continue
                when (entry) {
                    is String -> if (entry.isNotBlank()) add(StremioResource(entry, null, null))
                    is JSONObject -> {
                        val name = entry.optString("name").takeIf { it.isNotBlank() } ?: continue
                        add(
                            StremioResource(
                                name = name,
                                types = entry.optJSONArray("types")?.toStringList(),
                                idPrefixes = entry.optJSONArray("idPrefixes")?.toStringList(),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun parseCatalogs(arr: JSONArray?): List<StremioCatalog> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val type = c.optString("type").takeIf { it.isNotBlank() } ?: continue
                val id = c.optString("id").takeIf { it.isNotBlank() } ?: continue
                val name = c.optString("name").ifBlank { "$type/$id" }
                val extra = c.optJSONArray("extra")
                var searchable = false
                var requiresExtra = false
                if (extra != null) {
                    for (j in 0 until extra.length()) {
                        val e = extra.optJSONObject(j) ?: continue
                        if (e.optString("name") == "search") searchable = true
                        if (e.optBoolean("isRequired", false)) requiresExtra = true
                    }
                }
                add(StremioCatalog(type = type, id = id, name = name, searchable = searchable, requiresExtra = requiresExtra))
            }
        }
    }

    private fun parseHeaders(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = linkedMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        return out
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }

    private suspend fun getString(url: String): String = when (val res = client.getText(url)) {
        is NetworkResult.Success -> res.value
        is NetworkResult.Failure -> error("HTTP error for $url: ${res.error}")
    }
}
