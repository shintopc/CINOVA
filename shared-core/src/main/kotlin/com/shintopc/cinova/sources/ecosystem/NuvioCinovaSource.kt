package com.shintopc.cinova.sources.ecosystem

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.javascript.JsModule
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.CinovaSubtitle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Windows/JVM Nuvio stream-only source (`scraper.js` exporting `getStreams(tmdbId, mediaType, season, episode)`).
 */
class NuvioCinovaSource(
    override val id: String,
    override val name: String,
    private val scraperCode: String,
    private val runtime: JsRuntimeEngine,
    override val language: String? = "en",
    override val repositoryUrl: String? = null,
) : CinovaSource {
    override val ecosystem = CinovaEcosystem.NUVIO
    override val capabilities = CinovaSourceCapabilities(
        supportsCatalog = false,
        supportsSearch = false,
        supportsDetails = false,
        supportsEpisodes = false,
        supportsStreams = true,
        supportsSubtitles = true,
    )
    override var status: CinovaSourceStatus = CinovaSourceStatus.READY
        private set

    override suspend fun getStreams(
        id: String,
        type: CinovaMediaType,
        season: Int?,
        episode: Int?,
    ): List<CinovaStream> {
        val mediaType = if (type == CinovaMediaType.SERIES || type == CinovaMediaType.ANIME) "tv" else "movie"
        val args = JSONArray().apply {
            put(id)
            put(mediaType)
            if (season != null) put(season) else put(JSONObject.NULL)
            if (episode != null) put(episode) else put(JSONObject.NULL)
        }
        val raw = runtime.call(
            storeName = "nuvio_${this.id}",
            modules = listOf(JsModule("scraper", scraperCode)),
            entry = "scraper",
            fn = "getStreams",
            argsJson = args.toString(),
            invoker = "__invokePositional",
            globals = mapOf("SCRAPER_ID" to JSONObject.quote(this.id)),
        )
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").takeIf { it.startsWith("http", true) } ?: continue
                val headers = o.optJSONObject("headers")?.let { h ->
                    buildMap { h.keys().forEach { k -> put(k, h.optString(k)) } }
                }.orEmpty()
                val subs = o.optJSONArray("subtitles")?.let { sa ->
                    buildList {
                        for (j in 0 until sa.length()) {
                            val s = sa.optJSONObject(j) ?: continue
                            val su = s.optString("url").takeIf { it.isNotBlank() } ?: continue
                            add(CinovaSubtitle(su, s.optString("label").ifBlank { s.optString("lang", "Sub") }, s.optString("lang")))
                        }
                    }
                }.orEmpty()
                add(
                    CinovaStream(
                        url = url,
                        sourceName = o.optString("name").ifBlank { name },
                        ecosystem = CinovaEcosystem.NUVIO,
                        sourceId = this@NuvioCinovaSource.id,
                        quality = o.optString("quality").ifBlank { "auto" },
                        headers = headers,
                        referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
                        subtitles = subs,
                    ),
                )
            }
        }
    }
}
