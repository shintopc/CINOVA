package com.shintopc.cinova.sources.extractor

import com.shintopc.cinova.sources.javascript.JsUnpacker
import com.shintopc.cinova.sources.model.CinovaSubtitle
import com.shintopc.cinova.sources.security.PublicOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers.Companion.toHeaders
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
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
 * Pure-JVM universal extractor engine supporting direct MP4/HLS/DASH, redirects, HTML embedded
 * `<video><source>` + `<track>` subtitles, Dean Edwards `p,a,c,k,e,d` unpacking, DRM detection,
 * and SSRF/DNS-rebinding protection via [PublicOnly].
 */
class JvmExtractorEngine(
    private val httpClient: OkHttpClient = defaultHttpClient(enforcePublicOnly = true),
    private val enforcePublicOnly: Boolean = true,
    private val maxBodyBytes: Int = 4 * 1024 * 1024,
) : ExtractorEngine {

    companion object {
        private const val DEFAULT_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val STREAM_URL_RX = Regex("""(?:file|src|source|hls|url)\s*[:=]\s*["'](https?://[^"']+\.(?:m3u8|mp4|mpd)(?:\?[^"']*)?)["']""", RegexOption.IGNORE_CASE)

        fun defaultHttpClient(enforcePublicOnly: Boolean = true): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(12, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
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
        if (enforcePublicOnly) {
            runCatching { PublicOnly.requirePublicUrl(cleanUrl, allowHttp = true) }
                .onFailure { return@withContext ExtractorResult.Failure(it.message ?: "Blocked URL") }
        } else if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            return@withContext ExtractorResult.Failure("Unsupported URL scheme: $cleanUrl")
        }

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

        val req = Request.Builder().url(cleanUrl).headers(reqHeaders.toHeaders()).build()
        val resp = runCatching { httpClient.newCall(req).execute() }
            .getOrElse { return@withContext ExtractorResult.Failure("Network/redirect error: ${it.message}") }

        resp.use { r ->
            if (!r.isSuccessful) {
                return@withContext ExtractorResult.Failure("HTTP ${r.code} for ${r.request.url}")
            }
            val finalUrl = r.request.url.toString()
            val finalLower = finalUrl.substringBefore('?').lowercase()
            val ct = r.header("Content-Type").orEmpty().lowercase()
            val bytes = r.body.bytes()
            if (bytes.size > maxBodyBytes) {
                return@withContext ExtractorResult.Failure("Response exceeds $maxBodyBytes byte limit")
            }
            val body = String(bytes, Charsets.UTF_8)

            if (finalLower.endsWith(".m3u8") || ct.contains("mpegurl")) {
                val drm = body.contains("EXT-X-KEY", true) &&
                    (body.contains("SAMPLE-AES", true) || body.contains("urn:uuid:edef8ba9", true))
                return@withContext if (drm) {
                    ExtractorResult.Unsupported("HLS stream uses DRM / SAMPLE-AES", drmDetected = true)
                } else {
                    ExtractorResult.Success("DirectHls", listOf(ExtractedMediaStream(finalUrl, "HLS", "adaptive", reqHeaders)))
                }
            }
            if (finalLower.endsWith(".mpd") || ct.contains("dash+xml")) {
                val drm = body.contains("ContentProtection", true) || body.contains("edef8ba9", true)
                return@withContext if (drm) {
                    ExtractorResult.Unsupported("DASH manifest contains ContentProtection (DRM)", drmDetected = true)
                } else {
                    ExtractorResult.Success("DirectDash", listOf(ExtractedMediaStream(finalUrl, "DASH", "adaptive", reqHeaders)))
                }
            }
            if (finalLower.endsWith(".mp4") || ct.contains("video/mp4")) {
                return@withContext ExtractorResult.Success("RedirectMp4", listOf(ExtractedMediaStream(finalUrl, "MP4", "auto", reqHeaders)))
            }

            // HTML / embedded player parsing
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
            if (unpacked.contains("com.widevine.alpha", true) || unpacked.contains("com.microsoft.playready", true)) {
                return@withContext ExtractorResult.Unsupported("Page indicates Widevine/PlayReady DRM", drmDetected = true)
            }
            if (found.isNotEmpty()) {
                ExtractorResult.Success("HtmlPlayerExtractor", found)
            } else {
                ExtractorResult.Unsupported("No playable media URL found in HTML")
            }
        }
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
