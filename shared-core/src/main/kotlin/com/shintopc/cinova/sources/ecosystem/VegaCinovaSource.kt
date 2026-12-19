package com.shintopc.cinova.sources.ecosystem

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.javascript.JsModule
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaEpisode
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSeason
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Windows/JVM Vega 5-file CommonJS source (`catalog`, `posts`, `meta`, `episodes`, `stream`).
 */
class VegaCinovaSource(
    override val id: String,
    override val name: String,
    private val moduleCodes: Map<String, String>,
    private val runtime: JsRuntimeEngine,
    override val language: String? = "en",
    override val repositoryUrl: String? = null,
) : CinovaSource {
    override val ecosystem = CinovaEcosystem.VEGA
    override val capabilities = CinovaSourceCapabilities(
        supportsCatalog = true,
        supportsSearch = true,
        supportsDetails = true,
        supportsEpisodes = true,
        supportsStreams = true,
    )
    override var status: CinovaSourceStatus = CinovaSourceStatus.READY
        private set

    private val modules: List<JsModule> = moduleCodes.map { (k, v) -> JsModule(k.removeSuffix(".js"), v) }

    override suspend fun getHome(page: Int): Map<String, List<CinovaMedia>> {
        val raw = runtime.call("vega_$id", modules, "catalog", "catalog", "{}")
        val rows = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, List<CinovaMedia>>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val title = row.optString("title").ifBlank { continue }
            val filter = row.optString("filter")
            val postsRaw = runtime.call(
                "vega_$id",
                modules,
                "posts",
                "getPosts",
                JSONObject().put("filter", filter).put("page", page).toString(),
            )
            out[title] = parseMediaList(postsRaw)
        }
        return out
    }

    override suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> {
        val raw = runtime.call(
            "vega_$id",
            modules,
            "posts",
            "getSearchPosts",
            JSONObject().put("searchQuery", query.text).put("page", query.page).toString(),
        )
        return parseMediaList(raw)
    }

    override suspend fun getDetails(media: CinovaMedia): CinovaMedia {
        val raw = runtime.call(
            "vega_$id",
            modules,
            "meta",
            "getMeta",
            JSONObject().put("link", media.url).toString(),
        )
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return media
        val type = if (o.optString("type").equals("series", true)) CinovaMediaType.SERIES else media.type
        return media.copy(
            type = type,
            metadata = media.metadata.copy(
                title = o.optString("title").ifBlank { media.metadata.title },
                description = o.optString("synopsis").ifBlank { media.metadata.description },
                posterUrl = o.optString("image").takeIf { it.isNotBlank() } ?: media.metadata.posterUrl,
            ),
        )
    }

    override suspend fun getSeasons(media: CinovaMedia): List<CinovaSeason> {
        val raw = runtime.call(
            "vega_$id",
            modules,
            "episodes",
            "getEpisodes",
            JSONObject().put("url", media.url).toString(),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val eps = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val link = o.optString("link").takeIf { it.isNotBlank() } ?: continue
                add(CinovaEpisode(id = link, number = i + 1, title = o.optString("title").ifBlank { "Episode ${i + 1}" }, url = link))
            }
        }
        return if (eps.isEmpty()) emptyList() else listOf(CinovaSeason(number = 1, episodes = eps))
    }

    override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?): List<CinovaStream> {
        val raw = runtime.call(
            "vega_$id",
            modules,
            "stream",
            "getStream",
            JSONObject().put("link", id).put("type", if (type == CinovaMediaType.SERIES) "series" else "movie").toString(),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (!o.isNull("drm")) continue // Skip DRM streams
                val link = o.optString("link").takeIf { it.startsWith("http", true) } ?: continue
                add(
                    CinovaStream(
                        url = link,
                        sourceName = o.optString("server").ifBlank { name },
                        ecosystem = CinovaEcosystem.VEGA,
                        sourceId = this@VegaCinovaSource.id,
                        quality = o.optString("quality").ifBlank { o.optString("type", "auto") },
                        format = o.optString("type").uppercase(),
                    ),
                )
            }
        }
    }

    private fun parseMediaList(raw: String): List<CinovaMedia> {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                val link = o.optString("link").takeIf { it.isNotBlank() } ?: continue
                add(
                    CinovaMedia(
                        id = link,
                        sourceId = id,
                        ecosystem = CinovaEcosystem.VEGA,
                        type = CinovaMediaType.MOVIE,
                        metadata = CinovaMediaMetadata(
                            title = title,
                            posterUrl = o.optString("image").takeIf { it.isNotBlank() },
                        ),
                        url = link,
                    ),
                )
            }
        }
    }
}
