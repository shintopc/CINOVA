package com.shintopc.cinova.stream

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkError
import com.shintopc.cinova.network.NetworkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Loads and parses M3U / M3U Plus playlists from remote HTTP(S) URLs or local files
 * using [HttpClientProvider] and [M3uParser].
 */
class IptvPlaylistLoader(
    private val httpClient: HttpClientProvider,
    private val maxPlaylistBytes: Long = DEFAULT_MAX_PLAYLIST_BYTES,
    private val logger: CoreLogger = NoopCoreLogger,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    init {
        require(maxPlaylistBytes > 0) { "maxPlaylistBytes must be positive" }
    }

    suspend fun load(
        source: PlaylistSource,
        playlistId: String,
        playlistName: String? = null,
    ): PlaylistLoadResult = withContext(Dispatchers.IO) {
        when (source) {
            is PlaylistSource.RemoteUrl -> loadRemote(source, playlistId, playlistName)
            is PlaylistSource.LocalFile -> loadLocal(source, playlistId, playlistName)
        }
    }

    private suspend fun loadRemote(
        source: PlaylistSource.RemoteUrl,
        playlistId: String,
        playlistName: String?,
    ): PlaylistLoadResult {
        val rawUrl = source.url.trim()
        val uri = runCatching { URI(rawUrl) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        if (uri == null || (scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.InvalidUrl(rawUrl, "Invalid playlist URL: must be http:// or https://"),
            )
        }

        val request = HttpRequest(
            url = rawUrl,
            headers = buildMap {
                put("Accept", "audio/x-mpegurl, application/vnd.apple.mpegurl, text/plain, */*")
                putAll(source.headers)
            },
        )

        return when (val result = httpClient.execute(request)) {
            is NetworkResult.Failure -> {
                val error = when (val err = result.error) {
                    is NetworkError.HttpError -> PlaylistLoadError.HttpError(err.code, "HTTP ${err.code}: ${err.message}")
                    is NetworkError.InvalidRequest -> PlaylistLoadError.InvalidUrl(rawUrl, err.message)
                    is NetworkError.Timeout -> PlaylistLoadError.NetworkFailure("Request timed out: ${err.message}", err.cause)
                    is NetworkError.ConnectionFailure -> PlaylistLoadError.NetworkFailure("Connection failed: ${err.message}", err.cause)
                    is NetworkError.Cancelled -> PlaylistLoadError.NetworkFailure("Playlist request cancelled", err.cause)
                    is NetworkError.Unknown -> PlaylistLoadError.NetworkFailure(err.message, err.cause)
                }
                PlaylistLoadResult.Failure(error)
            }

            is NetworkResult.Success -> {
                val response = result.value
                if (!response.isSuccessful) {
                    return PlaylistLoadResult.Failure(
                        PlaylistLoadError.HttpError(
                            response.code,
                            "HTTP ${response.code} ${response.message}".trim(),
                        ),
                    )
                }
                val bytes = response.body
                if (bytes.size.toLong() > maxPlaylistBytes) {
                    return PlaylistLoadResult.Failure(
                        PlaylistLoadError.TooLarge(
                            actualBytes = bytes.size.toLong(),
                            maxBytes = maxPlaylistBytes,
                            message = "Playlist exceeds max size (${bytes.size} > $maxPlaylistBytes bytes)",
                        ),
                    )
                }
                val contentType = response.header("Content-Type")
                val text = decodeText(bytes, extractCharset(contentType))
                parsePlaylistText(
                    text = text,
                    source = source,
                    playlistId = playlistId,
                    requestedName = playlistName,
                    baseUrl = response.url.ifBlank { rawUrl },
                )
            }
        }
    }

    private fun loadLocal(
        source: PlaylistSource.LocalFile,
        playlistId: String,
        playlistName: String?,
    ): PlaylistLoadResult {
        val file = File(source.path)
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.InvalidFile(source.path, "Playlist file not found or unreadable: ${source.path}"),
            )
        }
        val size = file.length()
        if (size > maxPlaylistBytes) {
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.TooLarge(
                    actualBytes = size,
                    maxBytes = maxPlaylistBytes,
                    message = "Playlist file exceeds max size ($size > $maxPlaylistBytes bytes)",
                ),
            )
        }
        val bytes = runCatching { file.readBytes() }.getOrElse { err ->
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.InvalidFile(source.path, "Failed to read playlist file: ${err.message}"),
            )
        }
        val text = decodeText(bytes, headerCharset = null)
        return parsePlaylistText(
            text = text,
            source = source,
            playlistId = playlistId,
            requestedName = playlistName ?: file.nameWithoutExtension.ifBlank { "Local Playlist" },
            baseUrl = null,
        )
    }

    internal fun parsePlaylistText(
        text: String,
        source: PlaylistSource,
        playlistId: String,
        requestedName: String?,
        baseUrl: String?,
    ): PlaylistLoadResult {
        val trimmed = text.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty()) {
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.EmptyPlaylist("Playlist is empty"),
            )
        }

        val report = M3uParser.parseLinesDetailed(text.lineSequence(), baseUrl = baseUrl)
        val seenUrls = HashSet<String>(report.entries.size)
        val deduped = ArrayList<IPTVChannel>(report.entries.size)
        var duplicates = 0

        for (entry in report.entries) {
            val channel = entry.stream.toIptvChannel(tvgName = entry.tvgName)
            if (!seenUrls.add(channel.streamUrl)) {
                duplicates++
                continue
            }
            deduped += channel
        }

        if (deduped.isEmpty()) {
            if (report.isHlsPlaylist) {
                return PlaylistLoadResult.Failure(
                    PlaylistLoadError.InvalidFormat("URL points to an HLS media stream, not an M3U channel playlist"),
                )
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("<!doctype html") || lower.startsWith("<html") || lower.startsWith("{")) {
                return PlaylistLoadResult.Failure(
                    PlaylistLoadError.InvalidFormat("Response is not a valid M3U playlist"),
                )
            }
            return PlaylistLoadResult.Failure(
                PlaylistLoadError.EmptyPlaylist("Playlist contains no playable channels"),
            )
        }

        val resolvedName = requestedName?.takeIf { it.isNotBlank() }
            ?: report.playlistName?.takeIf { it.isNotBlank() }
            ?: defaultPlaylistName(source)

        val warnings = buildList {
            if (report.skippedEntries > 0) {
                add("Skipped ${report.skippedEntries} malformed or unsupported entry(s)")
            }
            if (duplicates > 0) {
                add("Removed $duplicates duplicate channel URL(s)")
            }
        }

        logger.i(
            "IptvPlaylistLoader",
            "Loaded '$resolvedName': ${deduped.size} channels, ${report.skippedEntries} skipped, $duplicates duplicates",
        )

        return PlaylistLoadResult.Success(
            playlist = IPTVPlaylist(
                id = playlistId,
                name = resolvedName,
                source = source,
                channels = deduped,
                groups = IPTVPlaylist.buildGroups(deduped),
                epgUrl = report.epgUrl,
                lastUpdatedMillis = clock(),
                lastError = null,
            ),
            skippedEntries = report.skippedEntries,
            duplicateCount = duplicates,
            warnings = warnings,
        )
    }

    companion object {
        const val DEFAULT_MAX_PLAYLIST_BYTES: Long = 40L * 1024L * 1024L

        internal fun extractCharset(contentType: String?): Charset? {
            if (contentType.isNullOrBlank()) return null
            val match = Regex("""charset\s*=\s*"?([A-Za-z0-9._-]+)"?""", RegexOption.IGNORE_CASE)
                .find(contentType) ?: return null
            return runCatching { Charset.forName(match.groupValues[1].trim()) }.getOrNull()
        }

        internal fun decodeText(bytes: ByteArray, headerCharset: Charset?): String {
            if (bytes.isEmpty()) return ""
            // 1. BOM detection
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            }
            if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
                return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            }
            // 2. Explicit Content-Type charset
            if (headerCharset != null) {
                return String(bytes, headerCharset)
            }
            // 3. Strict UTF-8 check, falling back to Windows-1252 (superset of ISO-8859-1)
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return runCatching {
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrElse {
                String(bytes, Charset.forName("windows-1252"))
            }
        }

        private fun defaultPlaylistName(source: PlaylistSource): String = when (source) {
            is PlaylistSource.LocalFile -> File(source.path).nameWithoutExtension.ifBlank { "Local Playlist" }
            is PlaylistSource.RemoteUrl -> runCatching {
                val uri = URI(source.url)
                val last = uri.path.trimEnd('/').substringAfterLast('/').substringBeforeLast('.')
                last.ifBlank { uri.host ?: "Remote Playlist" }
            }.getOrDefault("Remote Playlist")
        }
    }
}
