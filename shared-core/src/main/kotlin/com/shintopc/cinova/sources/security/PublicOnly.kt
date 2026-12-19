package com.shintopc.cinova.sources.security

import okhttp3.Dns
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

/**
 * SSRF & DNS-rebinding protection for untrusted third-party scripts and extractors.
 */
object PublicOnly {
    const val MESSAGE = "Blocked private, loopback, or link-local network address"

    fun isPrivate(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) return true
        val bytes = addr.address
        // IPv4 CGNAT (100.64.0.0/10)
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 == 0) return true
        }
        // IPv6 ULA (fc00::/7)
        if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }

    fun requirePublicUrl(url: String, allowHttp: Boolean = true) {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: error("Malformed URL")
        val scheme = uri.scheme?.lowercase() ?: error("Missing URL scheme")
        if (allowHttp) {
            require(scheme == "https" || scheme == "http") { "Unsupported URL scheme: $scheme" }
        } else {
            require(scheme == "https") { "HTTPS is required for this endpoint" }
        }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: error("Missing URL host")
        val addrs = InetAddress.getAllByName(host)
        require(addrs.isNotEmpty() && addrs.none(::isPrivate)) { MESSAGE }
    }

    /**
     * OkHttp [Dns] wrapper that rejects private/loopback/link-local addresses at resolution time,
     * mitigating DNS rebinding between pre-flight checks and socket connection.
     */
    val dns: Dns = Dns { hostname ->
        val resolved = Dns.SYSTEM.lookup(hostname)
        if (resolved.any(::isPrivate)) {
            throw UnknownHostException("$MESSAGE: $hostname")
        }
        resolved
    }
}
