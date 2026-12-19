package com.shintopc.cinova.sources.stremio

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream

/**
 * Adapts a [StremioAddon] + [StremioAddonClient] into the unified [CinovaSource] contract.
 */
class StremioCinovaSource(
    val addon: StremioAddon,
    private val client: StremioAddonClient,
) : CinovaSource {
    override val id: String = "stremio:${addon.id}"
    override val name: String = addon.name
    override val ecosystem = CinovaEcosystem.STREMIO
    override val language: String? = null
    override val repositoryUrl: String = addon.manifestUrl
    override val capabilities = CinovaSourceCapabilities(
        supportsCatalog = addon.catalogs.any { !it.requiresExtra },
        supportsSearch = addon.catalogs.any { it.searchable },
        supportsDetails = false,
        supportsEpisodes = false,
        supportsStreams = addon.resources.any { it.name == "stream" },
        supportsSubtitles = addon.resources.any { it.name == "subtitles" },
    )
    override var status: CinovaSourceStatus = CinovaSourceStatus.READY
        private set

    override suspend fun getHome(page: Int): Map<String, List<CinovaMedia>> {
        val out = linkedMapOf<String, List<CinovaMedia>>()
        for (cat in addon.catalogs.filter { !it.requiresExtra }.take(4)) {
            val items = client.fetchCatalog(addon, cat, null).getOrNull().orEmpty()
            if (items.isNotEmpty()) {
                out["${addon.name} · ${cat.name}"] = items.map(::toMedia)
            }
        }
        return out
    }

    override suspend fun search(query: CinovaSearchQuery): List<CinovaMedia> {
        val targets = addon.catalogs.filter { it.searchable }
        if (targets.isEmpty()) return emptyList()
        val results = mutableListOf<CinovaMedia>()
        for (cat in targets) {
            if (query.mediaType != null && toMediaType(cat.type) != query.mediaType) continue
            val items = client.fetchCatalog(addon, cat, query.text).getOrNull().orEmpty()
            results += items.map(::toMedia)
        }
        return results
    }

    override suspend fun getStreams(
        id: String,
        type: CinovaMediaType,
        season: Int?,
        episode: Int?,
    ): List<CinovaStream> {
        val stremioType = when (type) {
            CinovaMediaType.SERIES, CinovaMediaType.ANIME -> "series"
            else -> "movie"
        }
        val streamId = if (stremioType == "series" && season != null && episode != null && !id.contains(':')) {
            "$id:$season:$episode"
        } else {
            id
        }
        if (!addon.supports("stream", stremioType, streamId)) return emptyList()
        return client.fetchStreams(listOf(addon), stremioType, streamId).map { s ->
            CinovaStream(
                url = s.url,
                sourceName = s.title,
                ecosystem = CinovaEcosystem.STREMIO,
                sourceId = this.id,
                headers = s.headers,
                referer = s.headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value,
                format = if (s.url.contains(".m3u8", true)) "HLS" else "MP4",
            )
        }
    }

    private fun toMedia(item: StremioMetaItem): CinovaMedia = CinovaMedia(
        id = item.id,
        sourceId = this.id,
        ecosystem = CinovaEcosystem.STREMIO,
        type = toMediaType(item.type),
        metadata = CinovaMediaMetadata(
            title = item.name,
            description = item.description.orEmpty(),
            posterUrl = item.poster,
            year = item.releaseInfo?.take(4)?.toIntOrNull(),
        ),
        url = item.id,
    )

    private fun toMediaType(type: String): CinovaMediaType = when (type.lowercase()) {
        "series", "tv" -> CinovaMediaType.SERIES
        "anime" -> CinovaMediaType.ANIME
        else -> CinovaMediaType.MOVIE
    }
}
