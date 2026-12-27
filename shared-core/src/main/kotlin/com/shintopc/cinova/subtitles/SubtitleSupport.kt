package com.shintopc.cinova.subtitles

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class SubtitleFormat(val extensions: Set<String>) {
    SRT(setOf("srt")),
    ASS(setOf("ass")),
    SSA(setOf("ssa")),
    VTT(setOf("vtt"));

    companion object {
        fun fromFileName(name: String): SubtitleFormat? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

object SubtitleValidator {
    const val MAX_SUBTITLE_BYTES: Long = 10L * 1024L * 1024L // 10 MB

    /** Returns `null` if valid, or a user-facing error message if rejected. */
    fun validateLocalFile(file: File, maxBytes: Long = MAX_SUBTITLE_BYTES): String? {
        if (!file.exists()) return "Subtitle file was not found."
        if (!file.isFile) return "Selected subtitle path is not a file."
        if (SubtitleFormat.fromFileName(file.name) == null) {
            return "Unsupported subtitle format. Supported: SRT, ASS, SSA, VTT."
        }
        val size = file.length()
        if (size <= 0L) return "Subtitle file is empty."
        if (size > maxBytes) return "Subtitle file exceeds size limit (${maxBytes / (1024 * 1024)} MB)."
        return null
    }

    fun validateBytes(fileName: String, bytes: ByteArray, maxBytes: Long = MAX_SUBTITLE_BYTES): String? {
        if (SubtitleFormat.fromFileName(fileName) == null) {
            return "Unsupported subtitle format. Supported: SRT, ASS, SSA, VTT."
        }
        if (bytes.isEmpty()) return "Subtitle content is empty."
        if (bytes.size.toLong() > maxBytes) return "Subtitle content exceeds size limit."
        return null
    }
}

data class SubtitleSearchQuery(
    val title: String,
    val year: Int? = null,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val language: String? = null,
)

data class SubtitleSearchResult(
    val id: String,
    val providerId: String,
    val providerName: String,
    val title: String,
    val language: String,
    val format: SubtitleFormat,
    val downloadUrl: String,
    val rating: Double? = null,
    val hearingImpaired: Boolean = false,
)

interface CoreSubtitleProvider {
    val id: String
    val name: String
    suspend fun search(query: SubtitleSearchQuery): List<SubtitleSearchResult>
}

/**
 * Coordinates modular subtitle discovery across registered [CoreSubtitleProvider] implementations
 * with per-provider timeouts and failure isolation.
 */
class SubtitleSearchService(
    private val providers: List<CoreSubtitleProvider> = emptyList(),
    private val timeoutMs: Long = 10_000L,
) {
    suspend fun searchAll(query: SubtitleSearchQuery): Pair<List<SubtitleSearchResult>, List<String>> = coroutineScope {
        val errors = mutableListOf<String>()
        val results = providers.map { provider ->
            async {
                try {
                    withTimeoutOrNull(timeoutMs) {
                        provider.search(query)
                    } ?: run {
                        synchronized(errors) { errors += "${provider.name}: timed out" }
                        emptyList()
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    synchronized(errors) { errors += "${provider.name}: ${t.message ?: "search failed"}" }
                    emptyList()
                }
            }
        }.awaitAll().flatten()

        val filtered = if (!query.language.isNullOrBlank()) {
            results.filter { it.language.equals(query.language, ignoreCase = true) }
        } else {
            results
        }
        filtered to errors
    }
}
