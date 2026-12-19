/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.ecosystem

import android.content.Context
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.sources.SourceHub
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Runtime adapter for Zangetsu JavaScript providers (`index.json` `sources` JS files).
 */
object ZangetsuAdapter : RuntimeAdapter {
    override val ecosystem = SourceHub.Ecosystem.ZANGETSU
    override val flag = FeatureFlags.Flag.SCRIPTS_ZANGETSU
    override fun required(p: PluginEntry): Set<String> = setOf("provider.js")

    override fun build(
        context: Context,
        plugin: EcosystemRegistry.Installed,
        dir: File,
        displayName: String,
    ): MainAPI = ZangetsuProvider(context.applicationContext, plugin, dir, displayName)

    internal const val BRIDGE_JS = """
        var _fn = function(name) {
            if (typeof globalThis !== 'undefined' && typeof globalThis[name] === 'function') return globalThis[name];
            if (typeof module !== 'undefined' && module.exports && typeof module.exports[name] === 'function') return module.exports[name];
            return null;
        };
        exports.home = function(args) {
            var fn = _fn('getHome');
            return fn ? fn(args || {}) : [];
        };
        exports.search = function(args) {
            var fn = _fn('search');
            return fn ? fn(args.query || '', args.page || 1, args.opts || {}) : [];
        };
        exports.detail = function(args) {
            var fn = _fn('getDetail');
            return fn ? fn(args.url || '', args.opts || {}) : null;
        };
        exports.episodes = function(args) {
            var fn = _fn('getEpisodes');
            return fn ? fn(args.url || '', args.opts || {}) : [];
        };
        exports.streams = function(args) {
            var fn = _fn('getVideoSources') || _fn('getStreams');
            return fn ? fn(args.url || '') : [];
        };
    """
}

internal class ZangetsuProvider(
    private val context: Context,
    private val plugin: EcosystemRegistry.Installed,
    private val dir: File,
    displayName: String,
) : MainAPI() {
    override var name = displayName
    override var mainUrl = "https://${plugin.id}.zangetsu.invalid"
    override var lang = plugin.lang ?: "en"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Anime)

    init {
        sourcePlugin = "yumeiro-bridge:zangetsu:" + plugin.key
    }

    override val mainPage = listOf(MainPageData("Latest", "home"))

    private fun modules(): List<ScriptRuntime.Module> {
        val file = File(dir, "provider.js")
        return listOf(
            ScriptRuntime.Module("provider", file, raw = true),
            ScriptRuntime.Module("zangetsu_bridge", file, raw = false, code = ZangetsuAdapter.BRIDGE_JS),
        )
    }

    private suspend fun call(fn: String, args: JsonObject): JsonElement? =
        ScriptRuntime.call(context, plugin.storeName, modules(), "zangetsu_bridge", fn, args.toString())

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val res = call("home", buildJsonObject { put("page", page) })
        val items = extractCards(res)
        return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val res = call("search", buildJsonObject { put("query", query); put("page", 1) })
        return extractCards(res)
    }

    override suspend fun load(url: String): LoadResponse {
        val obj = call("detail", buildJsonObject { put("url", url) }) as? JsonObject
            ?: throw IllegalStateException("Source returned empty details")
        val title = obj.str("title") ?: obj.str("name") ?: name
        val cover = obj.str("cover") ?: obj.str("poster") ?: obj.str("image")
        val synopsis = obj.str("description") ?: obj.str("synopsis") ?: obj.str("overview")
        val isSeriesHint = obj.str("type")?.let {
            it.contains("series", true) || it.contains("anime", true) || it.contains("tv", true)
        } == true
        val rawEps = (obj["episodes"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?: (call("episodes", buildJsonObject { put("url", url) }) as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val eps = rawEps.mapIndexedNotNull { idx, e ->
            val epUrl = e.str("url") ?: e.str("id") ?: return@mapIndexedNotNull null
            newEpisode(epUrl) {
                this.name = e.str("title") ?: e.str("name") ?: "Episode ${e.int("number") ?: (idx + 1)}"
                this.episode = e.int("number") ?: (idx + 1)
                this.season = e.int("season") ?: 1
                this.posterUrl = e.str("cover") ?: e.str("image")
            }
        }
        return if (eps.isEmpty() || (eps.size == 1 && !isSeriesHint)) {
            val playUrl = eps.firstOrNull()?.data ?: url
            newMovieLoadResponse(title, url, TvType.Movie, playUrl) {
                posterUrl = cover
                plot = synopsis
            }
        } else {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, eps) {
                posterUrl = cover
                plot = synopsis
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val res = call("streams", buildJsonObject { put("url", data) })
        val list = when (res) {
            is JsonArray -> res.mapNotNull { it as? JsonObject }
            is JsonObject -> (res["sources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            else -> emptyList()
        }
        var any = false
        for (s in list) {
            if (s.str("drm") != null || s.str("drmKey") != null || s.str("licenseUrl") != null) continue
            val link = s.str("url") ?: s.str("link") ?: continue
            val isSafeScheme = link.startsWith("http://", true) ||
                link.startsWith("https://", true) ||
                link.startsWith("magnet:", true)
            if (!isSafeScheme) continue
            val subs = (s["subtitles"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            for (sub in subs) {
                val subUrl = sub.str("url") ?: sub.str("uri") ?: continue
                if (subUrl.startsWith("http://", true) || subUrl.startsWith("https://", true)) {
                    subtitleCallback(newSubtitleFile(sub.str("lang") ?: sub.str("language") ?: "Subtitle", subUrl))
                }
            }
            val label = s.str("label") ?: s.str("quality") ?: s.str("name") ?: name
            val isM3u8 = link.contains(".m3u8", ignoreCase = true) || s.str("type").equals("hls", true)
            val isMagnet = link.startsWith("magnet:", ignoreCase = true)
            val type = when {
                isM3u8 -> ExtractorLinkType.M3U8
                isMagnet -> ExtractorLinkType.MAGNET
                else -> ExtractorLinkType.VIDEO
            }
            val headers = (s["headers"] as? JsonObject)?.entries
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }
                ?.toMap().orEmpty()
            callback(
                newExtractorLink(name, label, link, type) {
                    this.headers = headers
                    this.referer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value.orEmpty()
                    this.quality = Qualities.Unknown.value
                },
            )
            any = true
        }
        return any
    }

    private fun extractCards(el: JsonElement?): List<SearchResponse> {
        val arr = when (el) {
            is JsonArray -> el
            is JsonObject -> (el["items"] as? JsonArray) ?: (el["results"] as? JsonArray) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return arr.mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val title = o.str("title") ?: o.str("name") ?: return@mapNotNull null
            val target = o.str("url") ?: o.str("id") ?: return@mapNotNull null
            val cover = o.str("cover") ?: o.str("poster") ?: o.str("image")
            val isSeries = o.str("type")?.contains("series", true) == true || o.str("type")?.contains("anime", true) == true
            if (isSeries) {
                newAnimeSearchResponse(title, target, TvType.Anime) { posterUrl = cover }
            } else {
                newMovieSearchResponse(title, target, TvType.Movie) { posterUrl = cover }
            }
        }
    }

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
}
