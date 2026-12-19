/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.util

import com.shintopc.cinova.torrenthub.model.SearchProviderId
import java.security.MessageDigest

object TorrentUtils {
    private val PublicTrackers = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.demonoid.ch:6969/announce",
        "udp://open.demonii.com:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://explodie.org:6969/announce",
        "udp://tracker2.dler.org:80/announce",
        "udp://tracker.qu.ax:6969/announce",
        "udp://tracker.filemail.com:6969/announce",
        "udp://tracker.dler.org:6969/announce",
        "udp://p4p.arenabg.com:1337/announce",
        "udp://opentracker.io:6969/announce",
        "udp://open.tracker.cl:1337/announce",
    )

    private val PublicTrackersParams = PublicTrackers.joinToString(separator = "&") { "tr=$it" }
    private const val MAGNET_URI_PREFIX = "magnet:?xt=urn:btih:"
    private val BTIH_REGEX = Regex("xt=urn:btih:([a-zA-Z0-9]{32,40})", RegexOption.IGNORE_CASE)

    fun isValidMagnetUri(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return false
        return uri.startsWith("magnet:?", ignoreCase = true) && BTIH_REGEX.containsMatchIn(uri)
    }

    fun extractInfoHashOrNull(magnetUri: String?): String? {
        if (magnetUri.isNullOrBlank()) return null
        return BTIH_REGEX.find(magnetUri)?.groupValues?.getOrNull(1)?.lowercase()?.trim()
    }

    fun getInfoHashFromMagnetUri(magnetUri: String): String {
        return extractInfoHashOrNull(magnetUri)
            ?: throw IllegalArgumentException("Can't extract info hash from '$magnetUri'")
    }

    fun createMagnetUri(infoHash: String): String {
        val clean = infoHash.trim().lowercase()
        return if (clean.startsWith("magnet:?", ignoreCase = true)) {
            clean
        } else {
            "$MAGNET_URI_PREFIX$clean&$PublicTrackersParams"
        }
    }

    fun createTorrentId(providerId: SearchProviderId, sourceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(sourceId.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "$providerId:$digest"
    }
}
