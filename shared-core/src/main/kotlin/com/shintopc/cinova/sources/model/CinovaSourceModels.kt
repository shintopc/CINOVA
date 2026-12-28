package com.shintopc.cinova.sources.model

enum class CinovaEcosystem(val label: String) {
    CLOUDSTREAM("CloudStream"),
    STREMIO("Stremio"),
    NUVIO("Nuvio"),
    VEGA("Vega"),
    ZANGETSU("Zangetsu"),
    SKYSTREAM("SkyStream"),
    HIKARI("Hikari"),
    IPTV("IPTV"),
    SMB("SMB Share"),
    WEBDAV("WebDAV"),
    JELLYFIN("Jellyfin"),
    EMBY("Emby"),
    PLEX("Plex"),
    DLNA("DLNA"),
    TORRENT("Torrent"),
    CINOVA_NATIVE("CINOVA"),
}

enum class CinovaMediaType {
    MOVIE,
    SERIES,
    ANIME,
    LIVE,
    AUDIO,
    OTHER,
}

data class CinovaSourceCapabilities(
    val supportsCatalog: Boolean = false,
    val supportsSearch: Boolean = false,
    val supportsDetails: Boolean = false,
    val supportsEpisodes: Boolean = false,
    val supportsStreams: Boolean = true,
    val supportsSubtitles: Boolean = false,
)

enum class CinovaSourceStatus {
    READY,
    LOADING,
    DISABLED,
    ERROR,
    REVIEW_REQUIRED,
    UNSUPPORTED,
}

data class CinovaSourceError(
    val sourceId: String,
    val ecosystem: CinovaEcosystem,
    val message: String,
    val causeClass: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class CinovaSourceConfiguration(
    val enabled: Boolean = true,
    val timeoutMs: Long = 15_000L,
    val maxConcurrentCalls: Int = 4,
    val customValues: Map<String, String> = emptyMap(),
)

data class CinovaMediaMetadata(
    val title: String,
    val description: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: String? = null,
    val genres: List<String> = emptyList(),
    val language: String? = null,
    val cast: List<String> = emptyList(),
    val originalTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
)

data class CinovaMedia(
    val id: String,
    val sourceId: String,
    val ecosystem: CinovaEcosystem,
    val type: CinovaMediaType,
    val metadata: CinovaMediaMetadata,
    val url: String = id,
    val alternateSources: List<Pair<String, String>> = emptyList(), // sourceId to mediaId/url
)

data class CinovaEpisode(
    val id: String,
    val number: Int,
    val seasonNumber: Int = 1,
    val title: String,
    val description: String = "",
    val posterUrl: String? = null,
    val url: String = id,
)

data class CinovaSeason(
    val number: Int,
    val name: String = "Season $number",
    val episodes: List<CinovaEpisode> = emptyList(),
)

data class CinovaSubtitle(
    val url: String,
    val label: String,
    val language: String = "",
)

data class CinovaStream(
    val url: String,
    val sourceName: String,
    val ecosystem: CinovaEcosystem,
    val sourceId: String,
    val quality: String = "auto",
    val format: String = "",
    val language: String? = null,
    val audioInfo: String? = null,
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<CinovaSubtitle> = emptyList(),
    val drmProtected: Boolean = false,
    val extractionError: String? = null,
    val resolution: String? = null,
    val fileSizeBytes: Long? = null,
    val seeders: Int? = null,
    val leechers: Int? = null,
    val expiresAtMs: Long? = null,
)

data class CinovaSearchQuery(
    val text: String,
    val mediaType: CinovaMediaType? = null,
    val language: String? = null,
    val page: Int = 1,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val originalTitle: String? = null,
    val alternativeTitles: List<String> = emptyList(),
)

enum class CinovaStreamSort {
    BEST_QUALITY,
    RESOLUTION,
    LANGUAGE,
    PROVIDER,
    FORMAT,
}

object CinovaStreamIntelligence {
    private val RES_RX = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)

    fun isExpired(stream: CinovaStream, nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = stream.expiresAtMs ?: return false
        return exp in 1..nowMs
    }

    fun resolutionScore(stream: CinovaStream): Int {
        val candidate = listOfNotNull(stream.resolution, stream.quality).joinToString(" ").lowercase()
        return when {
            candidate.contains("2160") || candidate.contains("4k") || candidate.contains("uhd") -> 2160
            candidate.contains("1440") || candidate.contains("2k") -> 1440
            else -> RES_RX.find(candidate)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
    }

    fun deduplicate(streams: List<CinovaStream>): List<CinovaStream> {
        val byKey = linkedMapOf<String, CinovaStream>()
        for (s in streams) {
            val key = s.url.trim().lowercase()
            if (key.isEmpty()) continue
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = s
            } else {
                byKey[key] = existing.copy(
                    resolution = existing.resolution ?: s.resolution,
                    language = existing.language ?: s.language,
                    audioInfo = existing.audioInfo ?: s.audioInfo,
                    fileSizeBytes = existing.fileSizeBytes ?: s.fileSizeBytes,
                    seeders = existing.seeders ?: s.seeders,
                    leechers = existing.leechers ?: s.leechers,
                    subtitles = (existing.subtitles + s.subtitles).distinctBy { it.url },
                    referer = existing.referer ?: s.referer,
                )
            }
        }
        return byKey.values.toList()
    }

    fun sort(streams: List<CinovaStream>, sortBy: CinovaStreamSort): List<CinovaStream> = when (sortBy) {
        CinovaStreamSort.BEST_QUALITY -> streams.sortedWith(
            compareBy<CinovaStream> { it.drmProtected }
                .thenByDescending { resolutionScore(it) }
                .thenByDescending { it.seeders ?: -1 }
                .thenBy { it.sourceName.lowercase() },
        )
        CinovaStreamSort.RESOLUTION -> streams.sortedWith(
            compareByDescending<CinovaStream> { resolutionScore(it) }
                .thenBy { it.sourceName.lowercase() },
        )
        CinovaStreamSort.LANGUAGE -> streams.sortedWith(
            compareBy<CinovaStream> { it.language.isNullOrBlank() }
                .thenBy { it.language.orEmpty().lowercase() }
                .thenByDescending { resolutionScore(it) },
        )
        CinovaStreamSort.PROVIDER -> streams.sortedWith(
            compareBy<CinovaStream> { it.sourceName.lowercase() }
                .thenByDescending { resolutionScore(it) },
        )
        CinovaStreamSort.FORMAT -> streams.sortedWith(
            compareBy<CinovaStream> { it.format.isBlank() }
                .thenBy { it.format.lowercase() }
                .thenByDescending { resolutionScore(it) },
        )
    }
}

data class CinovaSearchResult(
    val sourceId: String,
    val ecosystem: CinovaEcosystem,
    val items: List<CinovaMedia>,
    val error: CinovaSourceError? = null,
    val elapsedMs: Long = 0L,
)

sealed class OrchestratedSearchEvent {
    data class PartialResult(val result: CinovaSearchResult) : OrchestratedSearchEvent()
    data class Completed(val aggregated: List<CinovaMedia>, val errors: List<CinovaSourceError>) : OrchestratedSearchEvent()
}

data class HomeCatalogSection(
    val key: String,
    val title: String,
    val subtitle: String,
    val items: List<CinovaMedia>,
    val sourceNames: Set<String> = emptySet(),
)

data class CinovaHomeResult(
    val sourceId: String,
    val sourceName: String,
    val ecosystem: CinovaEcosystem,
    val rows: Map<String, List<CinovaMedia>>,
    val error: CinovaSourceError? = null,
    val elapsedMs: Long = 0L,
)

sealed class OrchestratedHomeEvent {
    data class PartialResult(
        val result: CinovaHomeResult,
        val sections: List<HomeCatalogSection>,
    ) : OrchestratedHomeEvent()

    data class Completed(
        val sections: List<HomeCatalogSection>,
        val allItems: List<CinovaMedia>,
        val errors: List<CinovaSourceError>,
    ) : OrchestratedHomeEvent()
}

object CinovaMediaIdentity {
    private val NON_ALNUM_RX = Regex("""[^a-z0-9]+""")

    fun normalizeTitle(raw: String): String =
        raw.trim().lowercase().replace(NON_ALNUM_RX, " ").trim()

    fun stableId(media: CinovaMedia): String {
        val normTitle = normalizeTitle(media.metadata.originalTitle?.takeIf { it.isNotBlank() } ?: media.metadata.title)
        val yearPart = media.metadata.year?.toString() ?: "0"
        val slug = normTitle.replace(' ', '-').ifBlank { media.id.lowercase().replace(NON_ALNUM_RX, "-").trim('-') }
        return "cinova:${media.type.name.lowercase()}:$slug:$yearPart"
    }

    fun titleKeys(metadata: CinovaMediaMetadata): Set<String> = buildSet {
        normalizeTitle(metadata.title).takeIf { it.isNotEmpty() }?.let(::add)
        metadata.originalTitle?.let { normalizeTitle(it) }?.takeIf { it.isNotEmpty() }?.let(::add)
        metadata.alternativeTitles.forEach { alt ->
            normalizeTitle(alt).takeIf { it.isNotEmpty() }?.let(::add)
        }
    }
}
