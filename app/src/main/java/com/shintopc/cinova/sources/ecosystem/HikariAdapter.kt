/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.ecosystem

import android.content.Context
import com.hikari.ext.HikariCatalog
import com.hikari.ext.HikariEpisode
import com.hikari.ext.HikariMedia
import com.hikari.ext.HikariMediaType
import com.hikari.ext.HikariNet
import com.hikari.ext.HikariProvider
import com.lagradost.cloudstream3.Episode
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
import dalvik.system.DexClassLoader
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.zip.ZipFile

/**
 * Runtime adapter for the Hikari `.hiki` ecosystem (`com.hikari.ext.HikariProvider`).
 */
object HikariAdapter : RuntimeAdapter {
    override val ecosystem = SourceHub.Ecosystem.HIKARI
    override val flag = FeatureFlags.Flag.SCRIPTS_HIKARI
    override fun required(p: PluginEntry): Set<String> = setOf("plugin.hiki")

    override fun build(
        context: Context,
        plugin: EcosystemRegistry.Installed,
        dir: File,
        displayName: String,
    ): MainAPI? {
        val app = context.applicationContext
        HikariNet.init(app)
        val hikiFile = File(dir, "plugin.hiki")
        if (!hikiFile.isFile) return null
        val mainClass = readMainClass(hikiFile) ?: error("Hikari manifest.json missing mainClass")
        // Android 14+ (API 34+) requires DEX/JAR files passed to DexClassLoader to be read-only.
        hikiFile.setReadOnly()
        val optDir = File(dir, "odex").apply { mkdirs() }
        val loader = DexClassLoader(
            hikiFile.absolutePath,
            optDir.absolutePath,
            null,
            HikariAdapter::class.java.classLoader,
        )
        val clazz = loader.loadClass(mainClass)
        val instance = clazz.getDeclaredConstructor().newInstance()
        val provider = instance as? HikariProvider
            ?: error("$mainClass does not implement com.hikari.ext.HikariProvider")
        return HikariMainApiBridge(provider, plugin, displayName)
    }

    private fun readMainClass(hikiFile: File): String? = ZipFile(hikiFile).use { zip ->
        val entry = zip.getEntry("manifest.json") ?: return@use null
        val text = zip.getInputStream(entry).bufferedReader().readText()
        val obj = RepoFormats.json.parseToJsonElement(text) as? JsonObject ?: return@use null
        (obj["mainClass"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    }
}

internal class HikariMainApiBridge(
    private val provider: HikariProvider,
    plugin: EcosystemRegistry.Installed,
    displayName: String,
) : MainAPI() {
    override var name = displayName
    override var mainUrl = provider.mainUrl.ifBlank { "https://${plugin.id}.hikari.invalid" }
    override var lang = plugin.lang ?: "en"
    override val hasMainPage = provider.catalogs().isNotEmpty()
    override val supportedTypes = provider.tvTypes.map {
        when (it) {
            HikariMediaType.MOVIE -> TvType.Movie
            HikariMediaType.SERIES -> TvType.TvSeries
            HikariMediaType.UNKNOWN -> TvType.Others
        }
    }.toSet().ifEmpty { setOf(TvType.Movie, TvType.TvSeries) }

    init {
        sourcePlugin = "yumeiro-bridge:hikari:" + plugin.key
    }

    private val catalogs: List<HikariCatalog> = provider.catalogs()

    override val mainPage: List<MainPageData> = catalogs.map { cat ->
        MainPageData(cat.name, cat.id)
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val cat = catalogs.firstOrNull { it.id == request.data }
            ?: catalogs.firstOrNull { it.name == request.name }
            ?: return newHomePageResponse(emptyList(), false)
        val items = provider.getCatalog(cat, page)
        return newHomePageResponse(
            listOf(HomePageList(request.name, items.map { it.toSearchResponse() })),
            hasNext = items.isNotEmpty(),
        )
    }

    override suspend fun search(query: String): List<SearchResponse> =
        provider.search(query, 1).map { it.toSearchResponse() }

    override suspend fun load(url: String): LoadResponse {
        val media = decodeMedia(url)
        val meta = provider.getMeta(media)
        val encodedMeta = encodeMedia(meta)
        val eps = if (meta.type == HikariMediaType.MOVIE) {
            try { provider.getEpisodes(meta).orEmpty() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { emptyList() }
        } else {
            provider.getEpisodes(meta).orEmpty()
        }
        return if (meta.type == HikariMediaType.MOVIE && eps.isEmpty()) {
            newMovieLoadResponse(meta.title, encodedMeta, TvType.Movie, encodedMeta) {
                posterUrl = meta.posterUrl
                backgroundPosterUrl = meta.backdropUrl
                plot = meta.overview
                year = meta.year
                tags = meta.genres
            }
        } else {
            val mappedEps: List<Episode> = eps.map { ep ->
                val epData = encodeEpisode(meta, ep)
                newEpisode(epData) {
                    this.name = ep.name ?: "Episode ${ep.number}"
                    this.season = ep.season
                    this.episode = ep.number
                    this.posterUrl = ep.image
                }
            }
            newTvSeriesLoadResponse(meta.title, encodedMeta, TvType.TvSeries, mappedEps) {
                posterUrl = meta.posterUrl
                backgroundPosterUrl = meta.backdropUrl
                plot = meta.overview
                year = meta.year
                tags = meta.genres
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val (media, episode) = decodeEpisodeOrMedia(data)
        val streams = provider.getStreams(media, episode)
        var any = false
        for (s in streams) {
            for (sub in s.subtitles) {
                if (sub.url.startsWith("http://", true) || sub.url.startsWith("https://", true)) {
                    subtitleCallback(newSubtitleFile(sub.lang.ifBlank { "Subtitle" }, sub.url))
                }
            }
            val linkUrl = when {
                s.isTorrent && !s.infoHash.isNullOrBlank() -> buildMagnet(s.infoHash, s.name, s.trackers)
                !s.ytId.isNullOrBlank() -> "https://www.youtube.com/watch?v=${s.ytId}"
                else -> s.url
            }
            if (linkUrl.isBlank()) continue
            val isSafeScheme = linkUrl.startsWith("http://", true) ||
                linkUrl.startsWith("https://", true) ||
                linkUrl.startsWith("magnet:", true)
            if (!isSafeScheme) continue
            val linkType = when {
                s.isM3u8 || linkUrl.contains(".m3u8", ignoreCase = true) -> ExtractorLinkType.M3U8
                s.isMpd || linkUrl.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
                s.isTorrent || linkUrl.startsWith("magnet:", ignoreCase = true) -> ExtractorLinkType.MAGNET
                else -> ExtractorLinkType.VIDEO
            }
            val referer = s.headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value.orEmpty()
            callback(
                newExtractorLink(
                    source = name,
                    name = s.name.ifBlank { name },
                    url = linkUrl,
                    type = linkType,
                ) {
                    this.referer = referer
                    this.headers = s.headers
                    this.quality = Qualities.Unknown.value
                },
            )
            any = true
        }
        return any
    }

    private fun HikariMedia.toSearchResponse(): SearchResponse {
        val encoded = encodeMedia(this)
        return if (type == HikariMediaType.MOVIE) {
            newMovieSearchResponse(title, encoded, TvType.Movie) {
                posterUrl = this@toSearchResponse.posterUrl
                year = this@toSearchResponse.year
            }
        } else {
            newAnimeSearchResponse(title, encoded, TvType.TvSeries) {
                posterUrl = this@toSearchResponse.posterUrl
                year = this@toSearchResponse.year
            }
        }
    }

    private fun buildMagnet(hash: String, title: String, trackers: List<String>): String {
        val tr = trackers.joinToString("") { "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
        val dn = java.net.URLEncoder.encode(title, "UTF-8")
        return "magnet:?xt=urn:btih:$hash&dn=$dn$tr"
    }

    private fun encodeMedia(m: HikariMedia): String = Json.encodeToString(
        buildJsonObject {
            put("id", m.id)
            put("title", m.title)
            put("type", m.type.name)
            m.posterUrl?.let { put("posterUrl", it) }
            m.year?.let { put("year", it) }
            m.overview?.let { put("overview", it) }
            m.backdropUrl?.let { put("backdropUrl", it) }
            if (m.rawType.isNotBlank()) put("rawType", m.rawType)
        },
    )

    private fun decodeMedia(raw: String): HikariMedia {
        val obj = runCatching { RepoFormats.json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        if (obj == null) return HikariMedia(id = raw, title = name, type = HikariMediaType.UNKNOWN)
        return HikariMedia(
            id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: raw,
            title = (obj["title"] as? JsonPrimitive)?.contentOrNull ?: name,
            type = runCatching { HikariMediaType.valueOf((obj["type"] as? JsonPrimitive)?.contentOrNull ?: "UNKNOWN") }
                .getOrDefault(HikariMediaType.UNKNOWN),
            posterUrl = (obj["posterUrl"] as? JsonPrimitive)?.contentOrNull,
            year = (obj["year"] as? JsonPrimitive)?.intOrNull,
            overview = (obj["overview"] as? JsonPrimitive)?.contentOrNull,
            backdropUrl = (obj["backdropUrl"] as? JsonPrimitive)?.contentOrNull,
            rawType = (obj["rawType"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
        )
    }

    private fun encodeEpisode(m: HikariMedia, ep: HikariEpisode): String = Json.encodeToString(
        buildJsonObject {
            put("media", RepoFormats.json.parseToJsonElement(encodeMedia(m)))
            put("epId", ep.id)
            put("epNum", ep.number)
            put("season", ep.season)
            ep.name?.let { put("epName", it) }
        },
    )

    private fun decodeEpisodeOrMedia(raw: String): Pair<HikariMedia, HikariEpisode?> {
        val obj = runCatching { RepoFormats.json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return decodeMedia(raw) to null
        val mediaObj = obj["media"] as? JsonObject ?: return decodeMedia(raw) to null
        val media = decodeMedia(mediaObj.toString())
        val epId = (obj["epId"] as? JsonPrimitive)?.contentOrNull ?: return media to null
        val ep = HikariEpisode(
            number = (obj["epNum"] as? JsonPrimitive)?.intOrNull ?: 1,
            id = epId,
            name = (obj["epName"] as? JsonPrimitive)?.contentOrNull,
            season = (obj["season"] as? JsonPrimitive)?.intOrNull ?: 1,
        )
        return media to ep
    }
}
