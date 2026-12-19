package com.shintopc.cinova.sources.extractor

import com.shintopc.cinova.sources.javascript.JsUnpacker
import com.shintopc.cinova.sources.model.CinovaSubtitle
import com.shintopc.cinova.sources.security.PublicOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers.Companion.toHeaders
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class ExtractedMediaStream(
    val url: String,
    val format: String,
    val quality: String = "auto",
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<CinovaSubtitle> = emptyList(),
    val drmDetected: Boolean = false,
)

sealed class ExtractorResult {
    data class Success(val extractor: String, val streams: List<ExtractedMediaStream>) : ExtractorResult()
    data class Unsupported(val reason: String, val drmDetected: Boolean = false) : ExtractorResult()
    data class Failure(val reason: String) : ExtractorResult()
}

interface ExtractorEngine {
    suspend fun extract(
        url: String,
        referer: String? = null,
        cookies: String? = null,
        userAgent: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): ExtractorResult
}

/**
 * Pure-JVM universal extractor engine supporting direct MP4/HLS/DASH, SSRF-validated redirects,
 * multi-variant HLS master playlist parsing, HTML embedded `<video><source>` + `<track>` subtitles,
 * Dean Edwards `p,a,c,k,e,d` unpacking, DRM detection, bounded response reads, and DNS-rebinding
 * protection via [PublicOnly].
 */
class JvmExtractorEngine(
    private val httpClient: OkHttpClient = defaultHttpClient(enforcePublicOnly = true),
    private val enforcePublicOnly: Boolean = true,
    private val maxBodyBytes: Int = 4 * 1024 * 1024,
    private val maxRedirects: Int = 5,
) : ExtractorEngine {

    companion object {
        private const val DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val STREAM_URL_RX = Regex("""(?:file|src|source|hls|url)\s*[:=]\s*["'](https?://[^"']+\.(?:m3u8|mp4|mpd)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)
        private val RESOLUTION_RX = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
        private val BANDWIDTH_RX = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)

        fun defaultHttpClient(enforcePublicOnly: Boolean = true): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .apply { if (enforcePublicOnly) dns(PublicOnly.dns) }
                .build()
    }

    override suspend fun extract(
        url: String,
        referer: String?,
        cookies: String?,
        userAgent: String?,
        extraHeaders: Map<String, String>,
    ): ExtractorResult = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        validateTarget(cleanUrl)?.let { return@withContext ExtractorResult.Failure(it) }

        val reqHeaders = linkedMapOf<String, String>().apply {
            putAll(extraHeaders)
            if (!referer.isNullOrBlank()) put("Referer", referer)
            if (!cookies.isNullOrBlank()) put("Cookie", cookies)
            put("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: DEFAULT_UA)
        }

        val lower = cleanUrl.substringBefore('?').lowercase()
        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm")) {
            val fmt = lower.substringAfterLast('.').uppercase()
            return@withContext ExtractorResult.Success("Direct$fmt", listOf(ExtractedMediaStream(cleanUrl, fmt, "auto", reqHeaders)))
        }

        val resp = fetchFollowingSafeRedirects(cleanUrl, reqHeaders)
            ?: return@withContext ExtractorResult.Failure("Too many redirects or network failure for $cleanUrl")

        resp.fold(
            onFailure = { err -> ExtractorResult.Failure(err.message ?: "Network/redirect error") },
            onSuccess = { r ->
                r.use { response ->
                    if (!response.isSuccessful) {
                        return@withContext ExtractorResult.Failure("HTTP ${response.code} for ${response.request.url}")
                    }
                    val finalUrl = response.request.url.toString()
                    val finalLower = finalUrl.substringBefore('?').lowercase()
                    val ct = response.header("Content-Type").orEmpty().lowercase()
                    val bytes = readBoundedBytes(response, maxBodyBytes)
                        ?: return@withContext ExtractorResult.Failure("Response exceeds $maxBodyBytes byte limit")
                    val body = String(bytes, Charsets.UTF_8)

                    if (finalLower.endsWith(".m3u8") || ct.contains("mpegurl")) {
                        return@withContext parseHls(finalUrl, body, reqHeaders)
                    }
                    if (finalLower.endsWith(".mpd") || ct.contains("dash+xml")) {
                        val drm = body.contains("ContentProtection", true) ||
                            body.contains("edef8ba9", true) ||
                            body.contains("com.microsoft.playready", true)
                        return@withContext if (drm) {
                            ExtractorResult.Unsupported("DASH manifest contains ContentProtection (DRM)", drmDetected = true)
                        } else {
                            ExtractorResult.Success("DirectDash", listOf(ExtractedMediaStream(finalUrl, "DASH", "adaptive", reqHeaders)))
                        }
                    }
                    if (finalLower.endsWith(".mp4") || ct.contains("video/mp4")) {
                        return@withContext ExtractorResult.Success("RedirectMp4", listOf(ExtractedMediaStream(finalUrl, "MP4", "auto", reqHeaders)))
                    }

                    parseHtmlPlayer(finalUrl, body, reqHeaders)
                }
            },
        )
    }

    private fun validateTarget(url: String): String? {
        if (enforcePublicOnly) {
            return runCatching { PublicOnly.requirePublicUrl(url, allowHttp = true) }.exceptionOrNull()?.message
        }
        return if (url.startsWith("http://", true) || url.startsWith("https://", true)) null
        else "Unsupported URL scheme: $url"
    }

    private fun fetchFollowingSafeRedirects(startUrl: String, headers: Map<String, String>): Result<Response>? {
        val noRedirectClient = if (httpClient.followRedirects || httpClient.followSslRedirects) {
            httpClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
        } else {
            httpClient
        }
        var current = startUrl
        repeat(maxRedirects + 1) { hop ->
            validateTarget(current)?.let { return Result.failure(IllegalArgumentException(it)) }
            val req = Request.Builder().url(current).headers(headers.toHeaders()).build()
            val resp = runCatching { noRedirectClient.newCall(req).execute() }
                .getOrElse { return Result.failure(IllegalStateException("Network error: ${it.message}", it)) }
            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val loc = resp.header("Location")
                resp.close()
                if (loc.isNullOrBlank()) return Result.failure(IllegalStateException("Redirect missing Location header"))
                if (hop >= maxRedirects) return Result.failure(IllegalStateException("Exceeded maximum redirect hops ($maxRedirects)"))
                val resolved = current.toHttpUrlOrNull()?.resolve(loc)?.toString()
                    ?: return Result.failure(IllegalStateException("Malformed redirect URL: $loc"))
                current = resolved
            } else {
                return Result.success(resp)
            }
        }
        return null
    }

    private fun parseHls(finalUrl: String, body: String, reqHeaders: Map<String, String>): ExtractorResult {
        val drm = (body.contains("EXT-X-KEY", true) &&
            (body.contains("SAMPLE-AES", true) ||
                body.contains("urn:uuid:edef8ba9", true) ||
                body.contains("com.apple.fps", true) ||
                body.contains("com.microsoft.playready", true)))
        if (drm) {
            return ExtractorResult.Unsupported("HLS stream uses DRM / SAMPLE-AES", drmDetected = true)
        }
        if (body.contains("#EXT-X-STREAM-INF", true)) {
            val base = finalUrl.toHttpUrlOrNull()
            val lines = body.lineSequence().map { it.trim() }.toList()
            val variants = mutableListOf<Pair<Int, ExtractedMediaStream>>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i]
                if (line.startsWith("#EXT-X-STREAM-INF", true)) {
                    val height = RESOLUTION_RX.find(line)?.groupValues?.get(2)?.toIntOrNull() ?: 0
                    val bw = BANDWIDTH_RX.find(line)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val qualityLabel = if (height > 0) "${height}p" else "adaptive"
                    val nextUrlLine = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith('#') }
                    val resolved = nextUrlLine?.let { base?.resolve(it)?.toString() ?: it }
                    if (!resolved.isNullOrBlank() && (resolved.startsWith("http://", true) || resolved.startsWith("https://", true))) {
                        variants += (height * 100_000 + bw / 1000) to ExtractedMediaStream(
                            url = resolved,
                            format = "HLS",
                            quality = qualityLabel,
                            headers = reqHeaders,
                        )
                    }
                }
                i++
            }
            if (variants.isNotEmpty()) {
                val sorted = variants.sortedByDescending { it.first }.map { it.second }.distinctBy { it.url }
                return ExtractorResult.Success("DirectHlsMaster", sorted)
            }
        }
        return ExtractorResult.Success("DirectHls", listOf(ExtractedMediaStream(finalUrl, "HLS", "adaptive", reqHeaders)))
    }

    private fun parseHtmlPlayer(finalUrl: String, body: String, reqHeaders: Map<String, String>): ExtractorResult {
        val doc = Jsoup.parse(body, finalUrl)
        val subs = doc.select("track[kind=subtitles][src], track[kind=captions][src]").mapNotNull { el ->
            val subUrl = el.attr("abs:src").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CinovaSubtitle(
                url = subUrl,
                label = el.attr("label").ifBlank { el.attr("srclang").ifBlank { "Subtitle" } },
                language = el.attr("srclang"),
            )
        }
        val found = mutableListOf<ExtractedMediaStream>()
        doc.select("video source[src], video[src]").forEach { el ->
            val u = el.attr("abs:src").takeIf { it.startsWith("http", true) } ?: return@forEach
            if (found.none { it.url == u }) {
                found += ExtractedMediaStream(
                    url = u,
                    format = detectFormat(u),
                    quality = el.attr("data-quality").ifBlank { el.attr("size").takeIf { it.isNotBlank() }?.let { "${it}p" } ?: "auto" },
                    headers = reqHeaders,
                    subtitles = subs,
                )
            }
        }
        val scriptText = doc.select("script").joinToString("\n") { it.data() }
        val unpacked = if (JsUnpacker.isPacked(scriptText)) JsUnpacker.unpack(scriptText) else scriptText
        STREAM_URL_RX.findAll(unpacked).forEach { m ->
            val u = m.groupValues[1]
            if (found.none { it.url == u }) {
                found += ExtractedMediaStream(u, detectFormat(u), "auto", reqHeaders, subs)
            }
        }
        if (unpacked.contains("com.widevine.alpha", true) ||
            unpacked.contains("com.microsoft.playready", true) ||
            unpacked.contains("com.apple.fps", true) ||
            unpacked.contains("org.w3.clearkey", true)
        ) {
            return ExtractorResult.Unsupported("Page indicates DRM protection", drmDetected = true)
        }
        return if (found.isNotEmpty()) {
            ExtractorResult.Success("HtmlPlayerExtractor", found)
        } else {
            ExtractorResult.Unsupported("No playable media URL found in HTML")
        }
    }

    private fun readBoundedBytes(response: Response, maxBytes: Int): ByteArray? {
        val len = response.body.contentLength()
        if (len > maxBytes) return null
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        response.body.byteStream().use { input ->
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun detectFormat(url: String): String {
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".m3u8") -> "HLS"
            clean.endsWith(".mpd") -> "DASH"
            clean.endsWith(".mkv") -> "MKV"
            clean.endsWith(".webm") -> "WEBM"
            else -> "MP4"
        }
    }
}
