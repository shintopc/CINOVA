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
 * Windows/JVM Zangetsu provider adapter (`getHome`, `search`, `getDetail`, `getEpisodes`,
 * `getVideoSources` / `getStreams`).
 */
class ZangetsuCinovaSource(
    override val id: String,
    override val name: String,
    private val providerCode: String,
    private val runtime: JsRuntimeEngine,
    override val language: String? = "en",
    override val repositoryUrl: String? = null,
) : CinovaSource {
    override val ecosystem = CinovaEcosystem.ZANGETSU
    override val capabilities = CinovaSourceCapabilities(
        supportsCatalog = true,
        supportsSearch = true,
        supportsDetails = true,
        supportsEpisodes = true,
        supportsStreams = true,
    )
    override var status: CinovaSourceStatus = CinovaSourceStatus.READY
        private set

    private val modules = listOf(
        JsModule("provider", providerCode, raw = true),
        JsModule("bridge", BRIDGE_JS, raw = false),
    )

    override suspend fun getHome(page: Int): Map<String, List<CinovaMedia>> {
        val raw = runtime.call(
            "zangetsu_$id",
            modules,
            "bridge",
            "home",
            JSONObject().put("page", page).toString(),
        )
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyMap()
            val out = linkedMapOf<String, List<CinovaMedia>>()
            val flat = mutableListOf<CinovaMedia>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val rowItems = o.optJSONArray("items")
                if (rowItems != null) {
                    val rowTitle = o.optString("title").ifBlank { name }
                    val parsed = parseMediaArray(rowItems)
                    if (parsed.isNotEmpty()) out[rowTitle] = parsed
                } else {
                    parseMediaObject(o)?.let { flat += it }
                }
            }
            if (flat.isNotEmpty()) out[name] = flat
            return out
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, List<CinovaMedia>>()
        obj.keys().forEach { key ->
            val arr = obj.optJSONArray(key) ?: return@forEach
            val parsed = parseMediaArray(arr)
            if (parsed.isNotEmpty()) out[key] = parsed
        }
        return out
    }

    override suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> {
        val raw = runtime.call(
            "zangetsu_$id",
            modules,
            "bridge",
            "search",
            JSONObject().put("query", query.text).put("page", query.page).toString(),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return parseMediaArray(arr)
    }

    override suspend fun getDetails(media: CinovaMedia): CinovaMedia {
        val raw = runtime.call(
            "zangetsu_$id",
            modules,
            "bridge",
            "detail",
            JSONObject().put("url", media.url).toString(),
        )
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return media
        val rawType = o.optString("type").lowercase()
        val type = when {
            rawType.contains("series") || rawType.contains("tv") -> CinovaMediaType.SERIES
            rawType.contains("anime") -> CinovaMediaType.ANIME
            else -> media.type
        }
        val genres = o.optJSONArray("genres")?.let { ga ->
            buildList { for (i in 0 until ga.length()) ga.optString(i).takeIf { it.isNotBlank() }?.let(::add) }
        } ?: media.metadata.genres
        return media.copy(
            type = type,
            metadata = media.metadata.copy(
                title = o.optString("title").ifBlank { o.optString("name").ifBlank { media.metadata.title } },
                description = o.optString("description").ifBlank { o.optString("synopsis").ifBlank { media.metadata.description } },
                posterUrl = o.optString("poster").takeIf { it.isNotBlank() } ?: media.metadata.posterUrl,
                backdropUrl = o.optString("backdrop").takeIf { it.isNotBlank() } ?: media.metadata.backdropUrl,
                year = o.optInt("year").takeIf { it > 1800 } ?: media.metadata.year,
                rating = o.optString("rating").takeIf { it.isNotBlank() } ?: media.metadata.rating,
                genres = genres,
                language = o.optString("language").takeIf { it.isNotBlank() } ?: media.metadata.language,
            ),
        )
    }

    private fun parseMediaArray(arr: JSONArray): List<CinovaMedia> = buildList(arr.length()) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            parseMediaObject(o)?.let(::add)
        }
    }

    private fun parseMediaObject(o: JSONObject): CinovaMedia? {
        val title = o.optString("title").ifBlank { o.optString("name") }.takeIf { it.isNotBlank() } ?: return null
        val url = o.optString("url").ifBlank { o.optString("id") }.takeIf { it.isNotBlank() } ?: return null
        val rawType = o.optString("type").lowercase()
        val type = when {
            rawType.contains("series") || rawType.contains("tv") -> CinovaMediaType.SERIES
            rawType.contains("anime") -> CinovaMediaType.ANIME
            else -> CinovaMediaType.MOVIE
        }
        return CinovaMedia(
            id = url,
            sourceId = id,
            ecosystem = CinovaEcosystem.ZANGETSU,
            type = type,
            metadata = CinovaMediaMetadata(
                title = title,
                description = o.optString("description").ifBlank { o.optString("synopsis") },
                posterUrl = o.optString("poster").takeIf { it.isNotBlank() },
                year = o.optInt("year").takeIf { it > 1800 },
                language = o.optString("language").takeIf { it.isNotBlank() } ?: language,
            ),
            url = url,
        )
    }

    override suspend fun getSeasons(media: CinovaMedia): List<CinovaSeason> {
        val raw = runtime.call("zangetsu_$id", modules, "bridge", "episodes", JSONObject().put("url", media.url).toString())
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val eps = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                add(CinovaEpisode(url, o.optInt("number", i + 1), 1, o.optString("title").ifBlank { "Episode ${i + 1}" }, url = url))
            }
        }
        return if (eps.isEmpty()) emptyList() else listOf(CinovaSeason(1, episodes = eps))
    }

    override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?): List<CinovaStream> {
        val raw = runtime.call("zangetsu_$id", modules, "bridge", "streams", JSONObject().put("url", id).toString())
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").takeIf { it.startsWith("http", true) } ?: continue
                add(
                    CinovaStream(
                        url = url,
                        sourceName = o.optString("server").ifBlank { name },
                        ecosystem = CinovaEcosystem.ZANGETSU,
                        sourceId = this@ZangetsuCinovaSource.id,
                        quality = o.optString("quality").ifBlank { "auto" },
                    ),
                )
            }
        }
    }

    companion object {
        internal const val BRIDGE_JS = """
            var _fn = function(name) {
                if (typeof globalThis !== 'undefined' && typeof globalThis[name] === 'function') return globalThis[name];
                if (typeof module !== 'undefined' && module.exports && typeof module.exports[name] === 'function') return module.exports[name];
                return null;
            };
            exports.home = function(args) { var fn = _fn('getHome'); return fn ? fn(args || {}) : []; };
            exports.search = function(args) { var fn = _fn('search'); return fn ? fn(args.query || '', args.page || 1, args.opts || {}) : []; };
            exports.detail = function(args) { var fn = _fn('getDetail'); return fn ? fn(args.url || '', args.opts || {}) : null; };
            exports.episodes = function(args) { var fn = _fn('getEpisodes'); return fn ? fn(args.url || '', args.opts || {}) : []; };
            exports.streams = function(args) { var fn = _fn('getVideoSources') || _fn('getStreams'); return fn ? fn(args.url || '') : []; };
        """
    }
}
