/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.cast

import android.content.Context
import android.util.Log
import com.shintopc.cinova.network.NetworkClient
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Local HTTP proxy for Chromecast playback when a stream requires custom HTTP headers
 * (Referer, Origin, User-Agent, Cookie) that Google's Default Media Receiver cannot send.
 *
 * Listens only on the phone's site-local Wi-Fi/Ethernet IPv4 address under unguessable
 * 128-bit tokens and stops when the Cast session ends.
 */
object CastMediaProxy {
    private const val TAG = "CastMediaProxy"
    private const val MAX_STREAMS = 8
    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024

    data class StreamSpec(
        val url: String,
        val headers: Map<String, String>,
    )

    private val streams = ConcurrentHashMap<String, StreamSpec>()
    private val order = ArrayDeque<String>()
    private val random = SecureRandom()
    @Volatile private var server: ServerSocket? = null
    @Volatile private var host: String? = null
    @Volatile private var appContext: Context? = null
    @Volatile private var cachedClient: OkHttpClient? = null
    private var pool = Executors.newCachedThreadPool { r -> Thread(r, "cinova-cast-proxy").apply { isDaemon = true } }

    @Synchronized
    fun register(
        ctx: Context,
        url: String,
        headers: Map<String, String>,
        address: InetAddress? = CastSubtitleServer.localAddress(),
    ): String? {
        appContext = ctx.applicationContext
        val s = ensureStarted(address ?: return null) ?: return null
        val token = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        streams[token] = StreamSpec(url, headers)
        order.addLast(token)
        while (order.size > MAX_STREAMS) streams.remove(order.removeFirst())
        return "http://$host:${s.localPort}/$token"
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        host = null
        streams.clear()
        order.clear()
        pool.shutdownNow()
        pool = Executors.newCachedThreadPool { r -> Thread(r, "cinova-cast-proxy").apply { isDaemon = true } }
    }

    private fun ensureStarted(address: InetAddress): ServerSocket? {
        server?.takeIf { !it.isClosed && host == address.hostAddress }?.let { return it }
        runCatching { server?.close() }
        return runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(address, 0), 16)
            }
        }.onFailure { Log.w(TAG, "bind", it) }.getOrNull()?.also { s ->
            server = s
            host = address.hostAddress
            Thread({ acceptLoop(s) }, "cinova-cast-proxy-accept").apply { isDaemon = true }.start()
        }
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = runCatching { s.accept() }.getOrNull() ?: break
            runCatching { pool.execute { serve(c) } }.onFailure { runCatching { c.close() } }
        }
    }

    private fun serve(c: Socket) = c.use { sock ->
        runCatching {
            sock.soTimeout = 30_000
            val input = BufferedInputStream(sock.getInputStream())
            val head = readHead(input) ?: return@runCatching
            val lines = head.lineSequence().toList()
            val requestLine = lines.firstOrNull().orEmpty().split(' ')
            val method = requestLine.getOrNull(0)?.uppercase().orEmpty()
            val rawTarget = requestLine.getOrNull(1).orEmpty()
            val path = rawTarget.substringBefore('?').trim('/')
            val query = rawTarget.substringAfter('?', "")
            val spec = streams[path]
            val out = sock.getOutputStream()
            val cors = "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET, HEAD, OPTIONS\r\nAccess-Control-Allow-Headers: *\r\n"

            if (spec == null) {
                writeEmpty(out, 404, "Not Found", cors)
                return@runCatching
            }
            if (method == "OPTIONS") {
                writeEmpty(out, 204, "No Content", cors)
                return@runCatching
            }
            if (method != "GET" && method != "HEAD") {
                writeEmpty(out, 405, "Method Not Allowed", cors)
                return@runCatching
            }

            val overrideUrl = extractQueryParam(query, "u")?.takeIf { isHttpUrl(it) }
            val targetUrl = overrideUrl ?: spec.url
            val ctx = appContext ?: return@runCatching
            val client = streamClient(ctx)

            val rangeHeader = lines.drop(1)
                .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter(':', "")?.trim()?.takeIf { it.isNotEmpty() }

            val reqBuilder = Request.Builder().url(targetUrl)
            if (method == "HEAD") reqBuilder.head()
            spec.headers.forEach { (k, v) ->
                if (!k.equals("Host", ignoreCase = true) && !k.equals("Range", ignoreCase = true)) {
                    reqBuilder.header(k, v)
                }
            }
            if (rangeHeader != null) reqBuilder.header("Range", rangeHeader)
            reqBuilder.header("Accept-Encoding", "identity")

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val contentType = resp.header("Content-Type").orEmpty()
                val looksHls = contentType.contains("mpegurl", ignoreCase = true) ||
                    targetUrl.substringBefore('?').lowercase().endsWith(".m3u8")

                if (looksHls && resp.isSuccessful) {
                    val rawBytes = resp.body.bytes()
                    if (rawBytes.size > MAX_PLAYLIST_BYTES) {
                        writeEmpty(out, 502, "Bad Gateway", cors)
                        return@use
                    }
                    val rewritten = rewriteHlsPlaylist(
                        playlist = rawBytes.toString(Charsets.UTF_8),
                        baseUrl = resp.request.url.toString(),
                        proxyBase = "http://$host:${server?.localPort ?: return@use}/$path",
                    ).toByteArray(Charsets.UTF_8)
                    val headers = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: application/vnd.apple.mpegurl\r\n")
                        append(cors)
                        append("Cache-Control: no-store\r\n")
                        append("Content-Length: ${rewritten.size}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(headers.toByteArray(Charsets.UTF_8))
                    if (method == "GET") out.write(rewritten)
                    out.flush()
                    return@use
                }

                val status = resp.code
                val msg = resp.message.ifBlank { if (status == 206) "Partial Content" else "OK" }
                val body = resp.body
                val len = body.contentLength().takeIf { it >= 0L }
                val contentRange = resp.header("Content-Range")
                val acceptRanges = resp.header("Accept-Ranges") ?: "bytes"
                val respType = contentType.ifBlank { "application/octet-stream" }

                val headers = buildString {
                    append("HTTP/1.1 $status $msg\r\n")
                    append("Content-Type: $respType\r\n")
                    append(cors)
                    append("Accept-Ranges: $acceptRanges\r\n")
                    if (contentRange != null) append("Content-Range: $contentRange\r\n")
                    if (len != null) append("Content-Length: $len\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headers.toByteArray(Charsets.UTF_8))
                if (method == "GET") {
                    body.byteStream().use { stream ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                    }
                }
                out.flush()
            }
        }.onFailure { err ->
            val msg = err.message.orEmpty()
            if (msg.contains("Broken pipe", ignoreCase = true) || msg.contains("Connection reset", ignoreCase = true)) {
                Log.d(TAG, "proxy client closed socket cleanly ($msg)")
            } else {
                Log.w(TAG, "proxy serve error: $msg", err)
            }
        }
    }

    private fun streamClient(ctx: Context): OkHttpClient {
        cachedClient?.let { return it }
        return synchronized(this) {
            cachedClient ?: NetworkClient.get(ctx).newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build()
                .also { cachedClient = it }
        }
    }

    private fun writeEmpty(out: OutputStream, code: Int, reason: String, cors: String) {
        out.write("HTTP/1.1 $code $reason\r\n${cors}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun readHead(input: BufferedInputStream): String? {
        val buf = StringBuilder()
        while (buf.length < 8192) {
            val b = input.read()
            if (b < 0) break
            buf.append(b.toChar())
            if (buf.endsWith("\r\n\r\n") || buf.endsWith("\n\n")) return buf.toString()
        }
        return if (buf.isNotEmpty() && buf.length < 8192) buf.toString() else null
    }

    private fun extractQueryParam(query: String, key: String): String? {
        if (query.isBlank()) return null
        return query.split('&').firstNotNullOfOrNull { pair ->
            val k = pair.substringBefore('=')
            if (k == key) runCatching { URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull() else null
        }
    }

    private fun isHttpUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    /** Rewrites URI lines and URI="..." attributes in an HLS playlist to route through [proxyBase]. */
    internal fun rewriteHlsPlaylist(playlist: String, baseUrl: String, proxyBase: String): String {
        val base = runCatching { URI(baseUrl) }.getOrNull()
        fun proxied(rawUri: String): String {
            val resolved = runCatching {
                val trimmed = rawUri.trim()
                if (isHttpUrl(trimmed)) trimmed else base?.resolve(trimmed)?.toString() ?: trimmed
            }.getOrDefault(rawUri)
            val encoded = URLEncoder.encode(resolved, "UTF-8")
            return "$proxyBase?u=$encoded"
        }

        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        return playlist.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> uriAttrRegex.replace(line) { m ->
                    """URI="${proxied(m.groupValues[1])}""""
                }
                else -> proxied(trimmed)
            }
        }
    }
}
