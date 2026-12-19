package com.shintopc.cinova.sources.orchestration

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSearchResult
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Coordinates concurrent search, stream aggregation, failure isolation, and deduplication across
 * all enabled [CinovaSource] instances.
 */
class CinovaSourceOrchestrator(
    private val defaultTimeoutMs: Long = 15_000L,
) {
    private val registeredSources = ConcurrentHashMap<String, CinovaSource>()
    private val disabledSources = ConcurrentHashMap.newKeySet<String>()
    private val disabledEcosystems = ConcurrentHashMap.newKeySet<CinovaEcosystem>()
    private val recentErrors = CopyOnWriteArrayList<CinovaSourceError>()

    fun register(source: CinovaSource) {
        registeredSources[source.id] = source
    }

    fun unregister(sourceId: String) {
        registeredSources.remove(sourceId)
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        if (enabled) disabledSources.remove(sourceId) else disabledSources.add(sourceId)
    }

    fun setEcosystemEnabled(ecosystem: CinovaEcosystem, enabled: Boolean) {
        if (enabled) disabledEcosystems.remove(ecosystem) else disabledEcosystems.add(ecosystem)
    }

    fun isEcosystemEnabled(ecosystem: CinovaEcosystem): Boolean = ecosystem !in disabledEcosystems

    fun allSources(): List<CinovaSource> = registeredSources.values.toList()

    fun activeSources(): List<CinovaSource> = registeredSources.values.filter { src ->
        src.id !in disabledSources &&
            src.ecosystem !in disabledEcosystems &&
            src.status == CinovaSourceStatus.READY
    }

    fun errors(): List<CinovaSourceError> = recentErrors.toList()

    fun clearErrors() = recentErrors.clear()

    /**
     * Searches all active search-capable sources concurrently and emits incremental
     * [OrchestratedSearchEvent.PartialResult] values as each source responds, followed by a
     * deduplicated [OrchestratedSearchEvent.Completed] event.
     */
    fun search(
        query: CinovaSearchQuery,
        timeoutMs: Long = defaultTimeoutMs,
    ): Flow<OrchestratedSearchEvent> = channelFlow {
        val targets = activeSources().filter { src ->
            src.capabilities.supportsSearch &&
                (query.language.isNullOrBlank() || src.language.isNullOrBlank() ||
                    src.language.equals(query.language, ignoreCase = true))
        }
        val collected = CopyOnWriteArrayList<CinovaMedia>()
        val errors = CopyOnWriteArrayList<CinovaSourceError>()

        coroutineScope {
            targets.map { source ->
                launch {
                    val start = System.currentTimeMillis()
                    val result = try {
                        val items = withTimeoutOrNull(timeoutMs) {
                            source.search(query)
                        } ?: error("Timed out after ${timeoutMs}ms")
                        val filtered = if (query.mediaType != null) {
                            items.filter { it.type == query.mediaType }
                        } else {
                            items
                        }
                        collected += filtered
                        CinovaSearchResult(
                            sourceId = source.id,
                            ecosystem = source.ecosystem,
                            items = filtered,
                            elapsedMs = System.currentTimeMillis() - start,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        val err = CinovaSourceError(
                            sourceId = source.id,
                            ecosystem = source.ecosystem,
                            message = t.message ?: "Source search failed",
                            causeClass = t.javaClass.simpleName,
                        )
                        errors += err
                        recordError(err)
                        CinovaSearchResult(
                            sourceId = source.id,
                            ecosystem = source.ecosystem,
                            items = emptyList(),
                            error = err,
                            elapsedMs = System.currentTimeMillis() - start,
                        )
                    }
                    send(OrchestratedSearchEvent.PartialResult(result))
                }
            }.forEach { it.join() }
        }

        val deduped = deduplicateAndRank(collected, query.text)
        send(OrchestratedSearchEvent.Completed(aggregated = deduped, errors = errors.toList()))
    }

    /**
     * Collects streams from all active stream-capable sources without silently discarding
     * alternative providers or qualities.
     */
    suspend fun collectStreams(
        id: String,
        type: CinovaMediaType,
        season: Int? = null,
        episode: Int? = null,
        timeoutMs: Long = defaultTimeoutMs,
    ): Pair<List<CinovaStream>, List<CinovaSourceError>> = coroutineScope {
        val targets = activeSources().filter { it.capabilities.supportsStreams }
        val errors = CopyOnWriteArrayList<CinovaSourceError>()
        val allStreams = targets.map { source ->
            async {
                try {
                    withTimeoutOrNull(timeoutMs) {
                        source.getStreams(id, type, season, episode)
                    } ?: error("Timed out after ${timeoutMs}ms")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    val err = CinovaSourceError(
                        sourceId = source.id,
                        ecosystem = source.ecosystem,
                        message = t.message ?: "Stream extraction failed",
                        causeClass = t.javaClass.simpleName,
                    )
                    errors += err
                    recordError(err)
                    emptyList()
                }
            }
        }.awaitAll().flatten()

        allStreams to errors.toList()
    }

    fun deduplicateAndRank(items: List<CinovaMedia>, queryText: String): List<CinovaMedia> {
        val q = queryText.trim().lowercase(Locale.ROOT)
        val grouped = linkedMapOf<String, CinovaMedia>()
        for (item in items) {
            val key = "${item.metadata.title.trim().lowercase(Locale.ROOT)}|${item.metadata.year ?: ""}|${item.type.name}"
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = item.copy(
                    alternateSources = listOf(item.sourceId to item.url),
                )
            } else {
                val mergedAlts = (existing.alternateSources + (item.sourceId to item.url)).distinct()
                grouped[key] = existing.copy(
                    alternateSources = mergedAlts,
                    metadata = existing.metadata.copy(
                        posterUrl = existing.metadata.posterUrl ?: item.metadata.posterUrl,
                        backdropUrl = existing.metadata.backdropUrl ?: item.metadata.backdropUrl,
                        description = existing.metadata.description.ifBlank { item.metadata.description },
                        rating = existing.metadata.rating ?: item.metadata.rating,
                    ),
                )
            }
        }
        return grouped.values.sortedWith(
            compareByDescending<CinovaMedia> { it.metadata.title.equals(queryText.trim(), ignoreCase = true) }
                .thenByDescending { q.isNotEmpty() && it.metadata.title.lowercase(Locale.ROOT).startsWith(q) }
                .thenByDescending { it.alternateSources.size }
                .thenBy { it.metadata.title.lowercase(Locale.ROOT) },
        )
    }

    private fun recordError(err: CinovaSourceError) {
        recentErrors.add(err)
        while (recentErrors.size > 100) {
            recentErrors.removeAt(0)
        }
    }
}
