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

    override suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> {
        val raw = runtime.call(
            "zangetsu_$id",
            modules,
            "bridge",
            "search",
            JSONObject().put("query", query.text).put("page", query.page).toString(),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").ifBlank { o.optString("name") }.takeIf { it.isNotBlank() } ?: continue
                val url = o.optString("url").ifBlank { o.optString("id") }.takeIf { it.isNotBlank() } ?: continue
                add(
                    CinovaMedia(
                        id = url,
                        sourceId = id,
                        ecosystem = CinovaEcosystem.ZANGETSU,
                        type = CinovaMediaType.MOVIE,
                        metadata = CinovaMediaMetadata(title = title, posterUrl = o.optString("poster").takeIf { it.isNotBlank() }),
                        url = url,
                    ),
                )
            }
        }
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
