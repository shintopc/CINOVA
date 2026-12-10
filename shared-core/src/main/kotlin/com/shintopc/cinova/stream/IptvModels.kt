package com.shintopc.cinova.stream

import java.security.MessageDigest

/** Where an IPTV playlist is loaded from. */
sealed interface PlaylistSource {
    val displayLocation: String

    data class RemoteUrl(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : PlaylistSource {
        override val displayLocation: String get() = url
    }

    data class LocalFile(
        val path: String,
    ) : PlaylistSource {
        override val displayLocation: String get() = path
    }
}

/** A channel group/category inside an [IPTVPlaylist] with its channel count. */
data class IPTVGroup(
    val name: String,
    val channelCount: Int,
)

/**
 * Shared IPTV channel model compatible with [StreamRequest] and [M3uParser].
 */
data class IPTVChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String = LiveChannelFeed.OTHER,
    val groups: List<String> = listOf(group),
    val country: String? = null,
    val language: String? = null,
    val tvgId: String? = null,
    val tvgName: String? = null,
    val userAgent: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val format: StreamFormat = StreamFormat.AUTO,
    val drmScheme: DrmScheme = DrmScheme.NONE,
    val drmLicenseUrl: String? = null,
    val clearKeys: String? = null,
) {
    fun toStreamRequest(): StreamRequest {
        val normalizedHeaders = LinkedHashMap<String, String>()
        var referer: String? = null
        var origin: String? = null
        var cookie: String? = null
        for ((k, v) in headers) {
            when (k.trim().lowercase()) {
                "referer", "referrer" -> referer = v
                "origin" -> origin = v
                "cookie" -> cookie = v
                else -> if (k.isNotBlank()) normalizedHeaders[k] = v
            }
        }
        return StreamRequest(
            url = streamUrl,
            title = name,
            format = format,
            userAgent = userAgent,
            referer = referer,
            origin = origin,
            cookie = cookie,
            headers = normalizedHeaders,
            drmScheme = drmScheme,
            drmLicenseUrl = drmLicenseUrl,
            clearKeys = clearKeys,
            logoUrl = logoUrl,
            group = group.takeUnless { it == LiveChannelFeed.OTHER },
            tvgId = tvgId,
            country = country,
            language = language,
        )
    }

    companion object {
        fun stableId(streamUrl: String, tvgId: String? = null): String {
            val raw = if (!tvgId.isNullOrBlank()) "$tvgId|$streamUrl" else streamUrl
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }
    }
}

/**
 * Converts an existing [StreamRequest] parsed by [M3uParser] into an [IPTVChannel].
 */
fun StreamRequest.toIptvChannel(tvgName: String? = null): IPTVChannel {
    val parsedGroups = group
        ?.split(';')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.ifEmpty { null }
        ?: listOf(LiveChannelFeed.OTHER)
    val primaryGroup = parsedGroups.first()
    val mergedHeaders = buildMap {
        putAll(headers.filterKeys { it.isNotBlank() })
        referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        origin?.takeIf { it.isNotBlank() }?.let { put("Origin", it) }
        cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
    }
    return IPTVChannel(
        id = IPTVChannel.stableId(url, tvgId),
        name = displayTitle,
        streamUrl = url,
        logoUrl = logoUrl,
        group = primaryGroup,
        groups = parsedGroups,
        country = country,
        language = language,
        tvgId = tvgId,
        tvgName = tvgName,
        userAgent = userAgent,
        headers = mergedHeaders,
        format = format,
        drmScheme = drmScheme,
        drmLicenseUrl = drmLicenseUrl,
        clearKeys = clearKeys,
    )
}

/**
 * Shared IPTV playlist metadata + parsed channels.
 */
data class IPTVPlaylist(
    val id: String,
    val name: String,
    val source: PlaylistSource,
    val channels: List<IPTVChannel> = emptyList(),
    val groups: List<IPTVGroup> = buildGroups(channels),
    val epgUrl: String? = null,
    val lastUpdatedMillis: Long = 0L,
    val lastError: String? = null,
    val enabled: Boolean = true,
    val autoUpdate: Boolean = true,
) {
    val channelCount: Int get() = channels.size

    fun toStreamRequests(): List<StreamRequest> = channels.map { it.toStreamRequest() }

    companion object {
        fun buildGroups(channels: List<IPTVChannel>): List<IPTVGroup> {
            val counts = LinkedHashMap<String, Int>()
            val display = LinkedHashMap<String, String>()
            for (ch in channels) {
                val g = ch.group.ifBlank { LiveChannelFeed.OTHER }
                val key = g.lowercase()
                display.putIfAbsent(key, if (key == LiveChannelFeed.OTHER.lowercase()) LiveChannelFeed.OTHER else g)
                counts[key] = (counts[key] ?: 0) + 1
            }
            val otherKey = LiveChannelFeed.OTHER.lowercase()
            return display.keys
                .sortedWith(compareBy<String>({ it == otherKey }, { -(counts[it] ?: 0) }))
                .map { IPTVGroup(display.getValue(it), counts[it] ?: 0) }
        }
    }
}

sealed class PlaylistLoadError(open val message: String) {
    data class InvalidUrl(val url: String, override val message: String) : PlaylistLoadError(message)
    data class InvalidFile(val path: String, override val message: String) : PlaylistLoadError(message)
    data class NetworkFailure(override val message: String, val cause: Throwable? = null) : PlaylistLoadError(message)
    data class HttpError(val statusCode: Int, override val message: String) : PlaylistLoadError(message)
    data class TooLarge(val actualBytes: Long, val maxBytes: Long, override val message: String) : PlaylistLoadError(message)
    data class EmptyPlaylist(override val message: String) : PlaylistLoadError(message)
    data class InvalidFormat(override val message: String) : PlaylistLoadError(message)
}

sealed interface PlaylistLoadResult {
    data class Success(
        val playlist: IPTVPlaylist,
        val skippedEntries: Int = 0,
        val duplicateCount: Int = 0,
        val warnings: List<String> = emptyList(),
    ) : PlaylistLoadResult

    data class Failure(
        val error: PlaylistLoadError,
    ) : PlaylistLoadResult
}
