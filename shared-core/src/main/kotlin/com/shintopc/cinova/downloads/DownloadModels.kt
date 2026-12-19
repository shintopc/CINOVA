package com.shintopc.cinova.downloads

enum class DownloadStatus {
    QUEUED,
    INITIALIZING,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED,
    VERIFYING,
}

enum class DownloadMediaType {
    MOVIE,
    SERIES,
    EPISODE,
    OTHER,
}

data class DownloadRequest(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val mediaType: DownloadMediaType = DownloadMediaType.MOVIE,
    val tmdbId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val posterUrl: String? = null,
    val fileNameHint: String? = null,
    val subtitlePaths: List<String> = emptyList(),
)

data class DownloadTask(
    val id: String,
    val title: String,
    val mediaType: DownloadMediaType,
    val tmdbId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val posterUrl: String? = null,
    val sourceUrl: String,
    val destinationPath: String,
    val fileName: String,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val error: String? = null,
    val supportsRange: Boolean = false,
    val fileMissing: Boolean = false,
    val subtitlePaths: List<String> = emptyList(),
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val stableMediaId: String?
        get() = tmdbId?.let { idVal ->
            when (mediaType) {
                DownloadMediaType.MOVIE -> "tmdb:movie:$idVal"
                DownloadMediaType.SERIES, DownloadMediaType.EPISODE -> "tmdb:tv:$idVal"
                DownloadMediaType.OTHER -> null
            }
        }

    val episodeData: String?
        get() = if (tmdbId != null && seasonNumber != null && episodeNumber != null) {
            "tmdb:tv:$tmdbId:s$seasonNumber:e$episodeNumber"
        } else {
            stableMediaId
        }

    val episodeLabel: String?
        get() = if (seasonNumber != null && episodeNumber != null) "S$seasonNumber E$episodeNumber" else null
}

data class DownloadDiagnostics(
    val activeCount: Int,
    val queuedCount: Int,
    val pausedCount: Int,
    val completedCount: Int,
    val failedCount: Int,
    val maxConcurrent: Int,
    val storagePath: String,
    val freeBytes: Long,
    val totalBytes: Long,
    val lastError: String?,
)

/**
 * Clean extension point for a future native torrent engine.
 * CINOVA Windows does not currently bundle a native libtorrent client; magnet links and torrent
 * search results must NOT be reported as completed downloads.
 */
interface TorrentDownloadAdapter {
    val available: Boolean
    suspend fun enqueueMagnet(magnetUri: String, destinationDir: String): Result<String>
}
