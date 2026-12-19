package com.shintopc.cinova.downloads

import com.shintopc.cinova.sources.security.PublicOnly
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

sealed class DownloadOutcome {
    data class Completed(val finalFile: File, val totalBytes: Long, val supportsRange: Boolean) : DownloadOutcome()
    data class Paused(val downloadedBytes: Long, val totalBytes: Long, val supportsRange: Boolean) : DownloadOutcome()
    data object Cancelled : DownloadOutcome()
    data class Failed(val reason: String, val downloadedBytes: Long, val totalBytes: Long) : DownloadOutcome()
}

/**
 * Streaming HTTP/HTTPS download engine with bounded 64 KB buffers, safe SSRF-validated redirects,
 * Range resume (206 Partial Content with 200 OK fallback), pause/cancel checks, and atomic `.part`
 * finalization.
 */
class HttpDownloadEngine(
    private val httpClient: OkHttpClient = defaultClient(enforcePublicOnly = true),
    private val enforcePublicOnly: Boolean = true,
    private val maxRedirects: Int = 5,
    private val bufferBytes: Int = 64 * 1024,
) {
    companion object {
        fun defaultClient(enforcePublicOnly: Boolean = true): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .apply { if (enforcePublicOnly) dns(PublicOnly.dns) }
                .build()
    }

    fun download(
        sourceUrl: String,
        destinationFile: File,
        partFile: File,
        isPauseRequested: () -> Boolean,
        isCancelRequested: () -> Boolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long, supportsRange: Boolean) -> Unit,
    ): DownloadOutcome {
        validateUrl(sourceUrl)?.let { return DownloadOutcome.Failed(it, partFile.takeIf { f -> f.exists() }?.length() ?: 0L, -1L) }

        val existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
        val extraHeaders = if (existingBytes > 0L) mapOf("Range" to "bytes=$existingBytes-") else emptyMap()

        val resp = fetchFollowingSafeRedirects(sourceUrl, extraHeaders)
            .getOrElse { return DownloadOutcome.Failed(it.message ?: "Network error", existingBytes, -1L) }

        resp.use { r ->
            if (!r.isSuccessful) {
                return DownloadOutcome.Failed("HTTP ${r.code} from source", existingBytes, -1L)
            }
            val ct = r.header("Content-Type").orEmpty().lowercase()
            val isM3u8 = sourceUrl.substringBefore('?').lowercase().endsWith(".m3u8") || ct.contains("mpegurl")
            if (isM3u8) {
                val peek = r.body.string().take(4096)
                if (peek.contains("EXT-X-KEY", ignoreCase = true)) {
                    return DownloadOutcome.Failed("Encrypted/DRM HLS playlist is unsupported for offline download.", 0L, -1L)
                }
                return DownloadOutcome.Failed("Segmented HLS offline muxing requires external ffmpeg; only direct HTTP media files are downloaded natively.", 0L, -1L)
            }

            val isPartial = r.code == 206 && existingBytes > 0L
            val acceptRanges = r.header("Accept-Ranges").orEmpty().equals("bytes", ignoreCase = true) || isPartial
            val contentLength = r.body.contentLength()
            val totalBytes = when {
                isPartial -> parseContentRangeTotal(r.header("Content-Range")) ?: if (contentLength >= 0L) existingBytes + contentLength else -1L
                contentLength >= 0L -> contentLength
                else -> -1L
            }

            destinationFile.parentFile?.mkdirs()
            var written = if (isPartial) existingBytes else 0L
            val buf = ByteArray(bufferBytes)
            val startTimeMs = System.currentTimeMillis()
            var lastReportMs = startTimeMs
            var bytesSinceReport = 0L

            try {
                FileOutputStream(partFile, isPartial).use { out ->
                    r.body.byteStream().use { input ->
                        while (true) {
                            if (isCancelRequested()) {
                                out.flush()
                                return DownloadOutcome.Cancelled
                            }
                            if (isPauseRequested()) {
                                out.flush()
                                return DownloadOutcome.Paused(written, totalBytes, acceptRanges)
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            written += n
                            bytesSinceReport += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 200L) {
                                val dtSec = ((now - lastReportMs).coerceAtLeast(1L)) / 1000.0
                                val speed = (bytesSinceReport / dtSec).toLong()
                                onProgress(written, totalBytes, speed, acceptRanges)
                                lastReportMs = now
                                bytesSinceReport = 0L
                            }
                        }
                        out.flush()
                        out.fd.sync()
                    }
                }
            } catch (t: Throwable) {
                return DownloadOutcome.Failed(t.message ?: "Write error", written, totalBytes)
            }

            if (totalBytes > 0L && written != totalBytes) {
                return DownloadOutcome.Failed("Incomplete download ($written of $totalBytes bytes)", written, totalBytes)
            }

            if (!partFile.renameTo(destinationFile)) {
                runCatching {
                    partFile.copyTo(destinationFile, overwrite = true)
                    partFile.delete()
                }.onFailure {
                    return DownloadOutcome.Failed("Failed to finalize file: ${it.message}", written, totalBytes)
                }
            }
            onProgress(written, if (totalBytes > 0L) totalBytes else written, 0L, acceptRanges)
            return DownloadOutcome.Completed(destinationFile, if (totalBytes > 0L) totalBytes else written, acceptRanges)
        }
    }

    private fun validateUrl(url: String): String? {
        if (enforcePublicOnly) {
            return runCatching { PublicOnly.requirePublicUrl(url, allowHttp = true) }.exceptionOrNull()?.message
        }
        return if (url.startsWith("http://", true) || url.startsWith("https://", true)) null
        else "Unsupported URL scheme: $url"
    }

    private fun fetchFollowingSafeRedirects(startUrl: String, headers: Map<String, String>): Result<Response> {
        val client = if (httpClient.followRedirects || httpClient.followSslRedirects) {
            httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        } else {
            httpClient
        }
        var current = startUrl
        repeat(maxRedirects + 1) { hop ->
            validateUrl(current)?.let { return Result.failure(IllegalArgumentException(it)) }
            val builder = Request.Builder().url(current)
            headers.forEach { (k, v) -> builder.header(k, v) }
            val resp = runCatching { client.newCall(builder.build()).execute() }
                .getOrElse { return Result.failure(IllegalStateException("Network error: ${it.message}", it)) }
            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val loc = resp.header("Location")
                resp.close()
                if (loc.isNullOrBlank()) return Result.failure(IllegalStateException("Redirect missing Location"))
                if (hop >= maxRedirects) return Result.failure(IllegalStateException("Exceeded maximum redirect hops ($maxRedirects)"))
                current = current.toHttpUrlOrNull()?.resolve(loc)?.toString()
                    ?: return Result.failure(IllegalStateException("Malformed redirect URL: $loc"))
            } else {
                return Result.success(resp)
            }
        }
        return Result.failure(IllegalStateException("Exceeded redirect limit"))
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        val slash = header?.substringAfter('/', "")?.trim() ?: return null
        return slash.takeIf { it != "*" }?.toLongOrNull()
    }
}
