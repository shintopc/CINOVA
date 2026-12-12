/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.shintopc.cinova.network.NetworkClient
import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// Precompiled regexes (see docs/STABILITY-R15.md)
private val RX_HLS_URI_ATTR = Regex("""URI="([^"]+)"""")
private val RX_SRT_TIMECODE = Regex("""(\d{2}:\d{2}:\d{2}),(\d{3})""")
private val RX_ASS_EVENT = Regex("""^Dialogue:\s*[^,]*,([^,]+),([^,]+),[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,[^,]*,(.*)$""")
private val RX_ASS_TAG = Regex("""\{[^}]*\}""")
private val RX_BYTE_RANGE = Regex("""^bytes=(\d*)-(\d*)$""", RegexOption.IGNORE_CASE)

/**
 * Server-side media, HLS playlist, subtitle, image, and local-MediaStore proxy for the
 * CINOVA Web Client. Preserves required upstream HTTP headers (Referer, Origin, User-Agent,
 * Cookie) on the Android host without exposing them to browser clients.
 */
object WebMediaProxy {
    private const val MAX_STREAMS = 64
    private const val MAX_SUBTITLES = 64
    private const val MAX_IMAGES = 256
    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024

    data class TargetSpec(
        val url: String,
        val headers: Map<String, String>,
        val mimeHint: String? = null,
    )

    private val random = SecureRandom()
    private val streams = ConcurrentHashMap<String, TargetSpec>()
    private val streamOrder = ArrayDeque<String>()

    private val subtitles = ConcurrentHashMap<String, TargetSpec>()
    private val subtitleOrder = ArrayDeque<String>()

    private val images = ConcurrentHashMap<String, TargetSpec>()
    private val imageOrder = ArrayDeque<String>()

    @Volatile private var cachedClient: OkHttpClient? = null

    private fun client(context: Context): OkHttpClient {
        cachedClient?.let { return it }
        return synchronized(this) {
            cachedClient ?: NetworkClient.get(context).newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
                .also { cachedClient = it }
        }
    }

    @Synchronized
    fun registerStream(url: String, headers: Map<String, String>, mimeHint: String? = null): String {
        val token = nextToken()
        streams[token] = TargetSpec(url, headers, mimeHint)
        streamOrder.addLast(token)
        while (streamOrder.size > MAX_STREAMS) {
            streams.remove(streamOrder.removeFirst())
        }
        return token
    }

    @Synchronized
    fun registerSubtitle(url: String, headers: Map<String, String>): String {
        val token = nextToken()
        subtitles[token] = TargetSpec(url, headers)
        subtitleOrder.addLast(token)
        while (subtitleOrder.size > MAX_SUBTITLES) {
            subtitles.remove(subtitleOrder.removeFirst())
        }
        return token
    }

    @Synchronized
    fun registerImage(url: String, headers: Map<String, String>): String {
        val token = nextToken()
        images[token] = TargetSpec(url, headers)
        imageOrder.addLast(token)
        while (imageOrder.size > MAX_IMAGES) {
            images.remove(imageOrder.removeFirst())
        }
        return token
    }

    @Synchronized
    fun clear() {
        streams.clear()
        streamOrder.clear()
        subtitles.clear()
        subtitleOrder.clear()
        images.clear()
        imageOrder.clear()
    }

    fun serveStream(
        context: Context,
        token: String,
        overrideUrl: String?,
        sessionToken: String?,
        rangeHeader: String?,
        isHead: Boolean,
    ): NanoHTTPD.Response {
        val spec = streams[token] ?: return jsonError(NanoHTTPD.Response.Status.NOT_FOUND, "STREAM_NOT_FOUND", "Stream token expired or unknown")
        val targetUrl = overrideUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: spec.url
        val reqBuilder = Request.Builder().url(targetUrl)
        applyHeaders(reqBuilder, spec.headers)
        if (!rangeHeader.isNullOrBlank()) reqBuilder.header("Range", rangeHeader)
        if (isHead) reqBuilder.head() else reqBuilder.get()

        val t0 = System.nanoTime()
        val response = runCatching { client(context).newCall(reqBuilder.build()).execute() }
            .getOrElse { e ->
                return jsonError(NanoHTTPD.Response.Status.INTERNAL_ERROR, "UPSTREAM_ERROR", e.message ?: "Upstream request failed")
            }
        WebPerfMonitor.record("proxy_upstream_headers", (System.nanoTime() - t0) / 1_000_000L, targetUrl.substringAfterLast('/').take(24))

        val code = response.code
        val contentType = response.header("Content-Type").orEmpty()
        val isHls = contentType.contains("mpegurl", ignoreCase = true) ||
            targetUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)

        if (isHls && code in 200..299 && !isHead) {
            val bodyBytes = response.body?.use { b ->
                val len = b.contentLength()
                if (len > MAX_PLAYLIST_BYTES) {
                    return jsonError(NanoHTTPD.Response.Status.BAD_REQUEST, "PLAYLIST_TOO_LARGE", "HLS playlist exceeds limit")
                }
                b.bytes()
            } ?: ByteArray(0)
            val finalUrl = response.request.url.toString()
            val rewritten = rewriteHlsPlaylist(
                playlist = bodyBytes.toString(Charsets.UTF_8),
                baseUrl = finalUrl,
                token = token,
                sessionToken = sessionToken,
            )
            val bytes = rewritten.toByteArray(Charsets.UTF_8)
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.OK,
                "application/vnd.apple.mpegurl",
                ByteArrayInputStream(bytes),
                bytes.size.toLong(),
            ).apply {
                addHeader("Cache-Control", "no-store")
            }
        }

        val body = response.body
        if (isHead || body == null) {
            response.close()
            return NanoHTTPD.newFixedLengthResponse(
                statusForCode(code),
                contentType.ifBlank { spec.mimeHint ?: "application/octet-stream" },
                "",
            ).apply {
                response.header("Content-Range")?.let { addHeader("Content-Range", it) }
                response.header("Accept-Ranges")?.let { addHeader("Accept-Ranges", it) }
                response.header("Content-Length")?.let { addHeader("Content-Length", it) }
            }
        }

        val contentLength = body.contentLength()
        val mime = contentType.ifBlank { spec.mimeHint ?: guessMime(targetUrl) }
        val stream = object : FilterInputStream(body.byteStream()) {
            override fun close() {
                runCatching { super.close() }
                runCatching { response.close() }
            }
        }
        val nanoResp = if (contentLength >= 0) {
            NanoHTTPD.newFixedLengthResponse(statusForCode(code), mime, stream, contentLength)
        } else {
            NanoHTTPD.newChunkedResponse(statusForCode(code), mime, stream)
        }
        response.header("Content-Range")?.let { nanoResp.addHeader("Content-Range", it) }
        nanoResp.addHeader("Accept-Ranges", response.header("Accept-Ranges") ?: "bytes")
        nanoResp.addHeader("Cache-Control", "no-store")
        return nanoResp
    }

    fun serveSubtitle(context: Context, token: String): NanoHTTPD.Response {
        val spec = subtitles[token] ?: return jsonError(NanoHTTPD.Response.Status.NOT_FOUND, "SUBTITLE_NOT_FOUND", "Subtitle not found")
        val reqBuilder = Request.Builder().url(spec.url).get()
        applyHeaders(reqBuilder, spec.headers)
        val response = runCatching { client(context).newCall(reqBuilder.build()).execute() }
            .getOrElse { e ->
                return jsonError(NanoHTTPD.Response.Status.INTERNAL_ERROR, "SUBTITLE_FETCH_FAILED", e.message ?: "Failed to fetch subtitle")
            }
        response.use { res ->
            if (!res.isSuccessful) {
                return jsonError(NanoHTTPD.Response.Status.BAD_REQUEST, "SUBTITLE_HTTP_${res.code}", "Subtitle returned HTTP ${res.code}")
            }
            val raw = res.body?.string().orEmpty()
            val vtt = convertToWebVtt(raw)
            val bytes = vtt.toByteArray(Charsets.UTF_8)
            return NanoHTTPD.newFixedLengthResponse(
                NanoHTTPD.Response.Status.OK,
                "text/vtt; charset=utf-8",
                ByteArrayInputStream(bytes),
                bytes.size.toLong(),
            ).apply {
                addHeader("Cache-Control", "no-store")
            }
        }
    }

    fun serveImage(context: Context, token: String): NanoHTTPD.Response {
        val spec = images[token] ?: return jsonError(NanoHTTPD.Response.Status.NOT_FOUND, "IMAGE_NOT_FOUND", "Image not found")
        val reqBuilder = Request.Builder().url(spec.url).get()
        applyHeaders(reqBuilder, spec.headers)
        val response = runCatching { client(context).newCall(reqBuilder.build()).execute() }
            .getOrElse { e ->
                return jsonError(NanoHTTPD.Response.Status.INTERNAL_ERROR, "IMAGE_FETCH_FAILED", e.message ?: "Failed to fetch image")
            }
        val body = response.body
        if (!response.isSuccessful || body == null) {
            val code = response.code
            response.close()
            return jsonError(NanoHTTPD.Response.Status.BAD_REQUEST, "IMAGE_HTTP_$code", "Image returned HTTP $code")
        }
        val mime = response.header("Content-Type")?.substringBefore(';')?.ifBlank { "image/jpeg" } ?: "image/jpeg"
        val len = body.contentLength()
        val stream = object : FilterInputStream(body.byteStream()) {
            override fun close() {
                runCatching { super.close() }
                runCatching { response.close() }
            }
        }
        return if (len >= 0) {
            NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, stream, len)
        } else {
            NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, mime, stream)
        }.apply {
            addHeader("Cache-Control", "public, max-age=3600")
        }
    }

    fun serveLocalVideo(context: Context, mediaId: Long, rangeHeader: String?, isHead: Boolean): NanoHTTPD.Response {
        val contentUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, mediaId.toString())
        val cr = context.contentResolver
        val mime = cr.getType(contentUri) ?: "video/mp4"
        val afd = runCatching { cr.openAssetFileDescriptor(contentUri, "r") }.getOrNull()
            ?: return jsonError(NanoHTTPD.Response.Status.NOT_FOUND, "LOCAL_MEDIA_NOT_FOUND", "Local video not accessible")
        val totalLen = afd.length
        if (totalLen <= 0L) {
            afd.close()
            return jsonError(NanoHTTPD.Response.Status.NOT_FOUND, "LOCAL_MEDIA_EMPTY", "Empty media file")
        }
        if (isHead) {
            afd.close()
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, "").apply {
                addHeader("Accept-Ranges", "bytes")
                addHeader("Content-Length", totalLen.toString())
            }
        }

        val match = rangeHeader?.let { RX_BYTE_RANGE.matchEntire(it.trim()) }
        if (match == null) {
            val input = afd.createInputStream()
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime, input, totalLen).apply {
                addHeader("Accept-Ranges", "bytes")
            }
        }

        val startStr = match.groupValues[1]
        val endStr = match.groupValues[2]
        val start = startStr.toLongOrNull() ?: 0L
        val end = endStr.toLongOrNull()?.coerceAtMost(totalLen - 1) ?: (totalLen - 1)
        if (start < 0 || start > end || start >= totalLen) {
            afd.close()
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE, NanoHTTPD.MIME_PLAINTEXT, "").apply {
                addHeader("Content-Range", "bytes */$totalLen")
            }
        }
        val sliceLen = end - start + 1
        val rawStream = afd.createInputStream()
        var toSkip = start
        while (toSkip > 0) {
            val skipped = rawStream.skip(toSkip)
            if (skipped <= 0) {
                if (rawStream.read() == -1) break
                toSkip--
            } else {
                toSkip -= skipped
            }
        }
        val bounded = BoundedInputStream(rawStream, sliceLen)
        return NanoHTTPD.newFixedLengthResponse(
            NanoHTTPD.Response.Status.PARTIAL_CONTENT,
            mime,
            bounded,
            sliceLen,
        ).apply {
            addHeader("Accept-Ranges", "bytes")
            addHeader("Content-Range", "bytes $start-$end/$totalLen")
        }
    }

    internal fun rewriteHlsPlaylist(
        playlist: String,
        baseUrl: String,
        token: String,
        sessionToken: String?,
    ): String {
        val base = runCatching { URI(baseUrl) }.getOrNull() ?: return playlist
        val out = StringBuilder(playlist.length + 256)
        for (rawLine in playlist.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                out.append('\n')
                continue
            }
            if (trimmed.startsWith("#")) {
                val replaced = RX_HLS_URI_ATTR.replace(line) { m ->
                    val resolved = resolveUri(base, m.groupValues[1])
                    """URI="${proxyPath(token, resolved, sessionToken)}""""
                }
                out.append(replaced).append('\n')
            } else {
                val resolved = resolveUri(base, trimmed)
                out.append(proxyPath(token, resolved, sessionToken)).append('\n')
            }
        }
        return out.toString()
    }

    internal fun convertToWebVtt(raw: String): String {
        val clean = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
        if (clean.startsWith("WEBVTT")) return "$clean\n"
        if (clean.contains("[Events]") && clean.contains("Dialogue:")) {
            val sb = StringBuilder("WEBVTT\n\n")
            for (line in clean.lineSequence()) {
                val m = RX_ASS_EVENT.matchEntire(line.trim()) ?: continue
                val start = normalizeAssTime(m.groupValues[1].trim())
                val end = normalizeAssTime(m.groupValues[2].trim())
                val text = RX_ASS_TAG.replace(m.groupValues[3], "")
                    .replace("\\N", "\n")
                    .replace("\\n", "\n")
                    .trim()
                if (text.isNotEmpty()) {
                    sb.append(start).append(" --> ").append(end).append('\n')
                    sb.append(text).append("\n\n")
                }
            }
            return sb.toString()
        }
        // Assume SRT
        val body = RX_SRT_TIMECODE.replace(clean, "$1.$2")
        return "WEBVTT\n\n$body\n"
    }

    private fun normalizeAssTime(t: String): String {
        // ASS time is H:MM:SS.cc -> WebVTT is HH:MM:SS.cc0
        val parts = t.split(':')
        if (parts.size != 3) return t
        val h = parts[0].padStart(2, '0')
        val m = parts[1].padStart(2, '0')
        val secParts = parts[2].split('.')
        val s = secParts.getOrElse(0) { "00" }.padStart(2, '0')
        val ms = secParts.getOrElse(1) { "00" }.padEnd(3, '0').take(3)
        return "$h:$m:$s.$ms"
    }

    private fun proxyPath(token: String, targetUrl: String, sessionToken: String?): String {
        val enc = URLEncoder.encode(targetUrl, "UTF-8")
        val auth = if (!sessionToken.isNullOrBlank()) "&token=${URLEncoder.encode(sessionToken, "UTF-8")}" else ""
        return "/api/v1/proxy/stream/$token?u=$enc$auth"
    }

    private fun resolveUri(base: URI, ref: String): String =
        runCatching { base.resolve(ref).toString() }.getOrDefault(ref)

    private fun applyHeaders(builder: Request.Builder, headers: Map<String, String>) {
        for ((k, v) in headers) {
            if (k.isNotBlank() && v.isNotBlank() && !k.equals("Host", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
    }

    private fun guessMime(url: String): String {
        val clean = url.substringBefore('?').lowercase()
        return when {
            clean.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            clean.endsWith(".mpd") -> "application/dash+xml"
            clean.endsWith(".mp4") || clean.endsWith(".m4v") -> "video/mp4"
            clean.endsWith(".webm") -> "video/webm"
            clean.endsWith(".mkv") -> "video/x-matroska"
            clean.endsWith(".ts") -> "video/mp2t"
            clean.endsWith(".m4s") -> "video/iso.segment"
            else -> "application/octet-stream"
        }
    }

    private fun statusForCode(code: Int): NanoHTTPD.Response.IStatus = when (code) {
        200 -> NanoHTTPD.Response.Status.OK
        206 -> NanoHTTPD.Response.Status.PARTIAL_CONTENT
        403 -> NanoHTTPD.Response.Status.FORBIDDEN
        404 -> NanoHTTPD.Response.Status.NOT_FOUND
        416 -> NanoHTTPD.Response.Status.RANGE_NOT_SATISFIABLE
        else -> NanoHTTPD.Response.Status.lookup(code) ?: NanoHTTPD.Response.Status.OK
    }

    private fun jsonError(status: NanoHTTPD.Response.Status, code: String, message: String): NanoHTTPD.Response {
        val json = """{"error":{"code":"$code","message":"${message.replace("\"", "\\\"")}"}}"""
        return NanoHTTPD.newFixedLengthResponse(status, "application/json; charset=utf-8", json)
    }

    private fun nextToken(): String {
        val buf = ByteArray(16)
        random.nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
    ) : FilterInputStream(delegate) {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = delegate.read()
            if (b != -1) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = delegate.read(b, off, toRead)
            if (n > 0) remaining -= n
            return n
        }
    }
}
