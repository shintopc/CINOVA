/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package dev.asfakul.yumeiro.sources.directory

import dev.asfakul.yumeiro.network.NetworkClient
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * URL and manifest download guard for the Universal Source Repository Directory.
 * Enforces HTTPS, blocks local/private network SSRF targets and path traversal,
 * re-checks redirect targets, and caps response sizes.
 */
object SourceUrlSecurity {
    const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
    private const val TIMEOUT_S = 25L

    sealed interface ValidationResult {
        data class Valid(val url: HttpUrl) : ValidationResult
        data class Invalid(val reason: String) : ValidationResult
    }

    fun validateRepoUrl(raw: String): ValidationResult {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ValidationResult.Invalid("Repository URL cannot be empty.")
        if (trimmed.length > 2048) return ValidationResult.Invalid("Repository URL is too long.")
        val lower = trimmed.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("data:") ||
            lower.startsWith("file:") || lower.startsWith("content:")
        ) {
            return ValidationResult.Invalid("Unsupported or unsafe URL scheme.")
        }
        if (trimmed.contains("..") || trimmed.contains("\\")) {
            return ValidationResult.Invalid("Repository URL contains unsafe path segments.")
        }
        val parsed = trimmed.toHttpUrlOrNull()
            ?: return ValidationResult.Invalid("Invalid URL format.")
        if (!parsed.isHttps) {
            return ValidationResult.Invalid("Only HTTPS repository URLs are allowed.")
        }
        if (parsed.pathSegments.any { it == ".." || it == "." }) {
            return ValidationResult.Invalid("Repository URL contains unsafe path segments.")
        }
        val host = parsed.host.lowercase()
        if (isBlockedHost(host)) {
            return ValidationResult.Invalid("Local or private network hosts are not allowed.")
        }
        return ValidationResult.Valid(parsed)
    }

    internal fun isBlockedHost(host: String): Boolean {
        val h = host.trim('[', ']').lowercase()
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".internal")) return true
        // Numeric IPv4/IPv6 check without triggering DNS in unit tests when literal IP.
        if (h == "::1" || h == "0.0.0.0" || h.startsWith("127.") || h.startsWith("10.") ||
            h.startsWith("192.168.") || h.startsWith("169.254.") || h.startsWith("fc") ||
            h.startsWith("fd") || h.startsWith("fe80:")
        ) {
            return true
        }
        if (h.startsWith("172.")) {
            val second = h.removePrefix("172.").substringBefore('.').toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        val ipLiteral = h.all { it.isDigit() || it == '.' } || h.contains(':')
        if (ipLiteral) {
            val addr = runCatching { InetAddress.getByName(h) }.getOrNull()
            if (addr != null && (addr.isLoopbackAddress || addr.isSiteLocalAddress ||
                    addr.isLinkLocalAddress || addr.isAnyLocalAddress || addr.isMulticastAddress)
            ) {
                return true
            }
        }
        return false
    }

    private val client by lazy {
        NetworkClient.get().newBuilder()
            .callTimeout(TIMEOUT_S, TimeUnit.SECONDS)
            .build()
    }

    fun fetchValidatedText(rawUrl: String, maxBytes: Long = MAX_MANIFEST_BYTES): String {
        val initial = when (val v = validateRepoUrl(rawUrl)) {
            is ValidationResult.Valid -> v.url
            is ValidationResult.Invalid -> throw IOException(v.reason)
        }
        val req = Request.Builder()
            .url(initial)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        client.newCall(req).execute().use { resp ->
            val finalUrl = resp.request.url
            if (validateRepoUrl(finalUrl.toString()) !is ValidationResult.Valid) {
                throw IOException("Blocked unsafe redirect to ${finalUrl.host}.")
            }
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} from ${finalUrl.host}.")
            }
            val body = resp.body ?: throw IOException("Empty response from ${finalUrl.host}.")
            val len = body.contentLength()
            if (len > maxBytes) {
                throw IOException("Manifest exceeds ${maxBytes / 1024} KB limit.")
            }
            val bytes = body.source().use { src ->
                src.request(maxBytes + 1)
                if (src.buffer.size > maxBytes) {
                    throw IOException("Manifest exceeds ${maxBytes / 1024} KB limit.")
                }
                src.buffer.readByteArray()
            }
            return bytes.decodeToString()
        }
    }
}
