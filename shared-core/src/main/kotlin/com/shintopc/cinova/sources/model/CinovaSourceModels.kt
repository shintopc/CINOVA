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
)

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
