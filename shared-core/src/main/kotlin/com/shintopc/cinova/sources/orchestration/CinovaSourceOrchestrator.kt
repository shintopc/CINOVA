package com.shintopc.cinova.sources.orchestration

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSearchResult
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.CinovaStreamIntelligence
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ProviderDiagnostic(
    val sourceId: String,
    val name: String,
    val ecosystem: CinovaEcosystem,
    val enabled: Boolean,
    val status: CinovaSourceStatus,
    val capabilities: CinovaSourceCapabilities,
    val lastSearchAtMs: Long? = null,
    val lastSuccessAtMs: Long? = null,
    val lastLatencyMs: Long? = null,
    val lastError: String? = null,
    val searchCount: Int = 0,
    val errorCount: Int = 0,
)

private class MutableProviderStats {
    val lastSearchAtMs = AtomicLong(0L)
    val lastSuccessAtMs = AtomicLong(0L)
    val lastLatencyMs = AtomicLong(-1L)
    val searchCount = AtomicInteger(0)
    val errorCount = AtomicInteger(0)

    @Volatile
    var lastError: String? = null
}

private data class CachedSearch(
    val createdAtMs: Long,
    val items: List<CinovaMedia>,
    val errors: List<CinovaSourceError>,
)

/**
 * Coordinates concurrent search, stream aggregation, failure isolation, bounded concurrency,
 * diagnostics, caching, and deduplication across all enabled [CinovaSource] instances.
 */
class CinovaSourceOrchestrator(
    private val defaultTimeoutMs: Long = 15_000L,
    private val maxConcurrentSources: Int = 8,
    private val searchCacheTtlMs: Long = 30_000L,
) {
    private val registeredSources = ConcurrentHashMap<String, CinovaSource>()
    private val disabledSources = ConcurrentHashMap.newKeySet<String>()
    private val disabledEcosystems = ConcurrentHashMap.newKeySet<CinovaEcosystem>()
    private val recentErrors = CopyOnWriteArrayList<CinovaSourceError>()
    private val stats = ConcurrentHashMap<String, MutableProviderStats>()
    private val searchCache = ConcurrentHashMap<String, CachedSearch>()
    private val concurrencySemaphore = Semaphore(maxConcurrentSources.coerceAtLeast(1))

    fun register(source: CinovaSource) {
        registeredSources[source.id] = source
        stats.computeIfAbsent(source.id) { MutableProviderStats() }
    }

    fun unregister(sourceId: String) {
        registeredSources.remove(sourceId)
        stats.remove(sourceId)
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        if (enabled) disabledSources.remove(sourceId) else disabledSources.add(sourceId)
    }

    fun isSourceEnabled(sourceId: String): Boolean = sourceId !in disabledSources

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

    fun clearCache() {
        searchCache.clear()
    }

    fun diagnostics(): List<ProviderDiagnostic> = registeredSources.values
        .sortedWith(compareBy<CinovaSource> { it.ecosystem.label }.thenBy { it.name.lowercase(Locale.ROOT) })
        .map { src ->
            val st = stats[src.id]
            val enabled = src.id !in disabledSources && src.ecosystem !in disabledEcosystems
            ProviderDiagnostic(
                sourceId = src.id,
                name = src.name,
                ecosystem = src.ecosystem,
                enabled = enabled,
                status = if (enabled) src.status else CinovaSourceStatus.DISABLED,
                capabilities = src.capabilities,
                lastSearchAtMs = st?.lastSearchAtMs?.get()?.takeIf { it > 0L },
                lastSuccessAtMs = st?.lastSuccessAtMs?.get()?.takeIf { it > 0L },
                lastLatencyMs = st?.lastLatencyMs?.get()?.takeIf { it >= 0L },
                lastError = st?.lastError,
                searchCount = st?.searchCount?.get() ?: 0,
                errorCount = st?.errorCount?.get() ?: 0,
            )
        }

    /**
     * Searches all active search-capable sources concurrently (bounded by [maxConcurrentSources])
     * and emits incremental [OrchestratedSearchEvent.PartialResult] values as each source responds,
     * followed by a deduplicated [OrchestratedSearchEvent.Completed] event.
     */
    fun search(
        query: CinovaSearchQuery,
        timeoutMs: Long = defaultTimeoutMs,
        bypassCache: Boolean = false,
    ): Flow<OrchestratedSearchEvent> = channelFlow {
        val cacheKey = buildCacheKey(query)
        val now = System.currentTimeMillis()
        if (!bypassCache && searchCacheTtlMs > 0L) {
            val hit = searchCache[cacheKey]
            if (hit != null && now - hit.createdAtMs <= searchCacheTtlMs) {
                send(OrchestratedSearchEvent.Completed(aggregated = hit.items, errors = hit.errors))
                return@channelFlow
            }
        }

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
                    val result = concurrencySemaphore.withPermit {
                        val start = System.currentTimeMillis()
                        val st = stats.computeIfAbsent(source.id) { MutableProviderStats() }
                        st.lastSearchAtMs.set(start)
                        st.searchCount.incrementAndGet()
                        try {
                            val items = withTimeoutOrNull(timeoutMs) {
                                source.search(query)
                            } ?: error("Timed out after ${timeoutMs}ms")
                            val elapsed = System.currentTimeMillis() - start
                            st.lastLatencyMs.set(elapsed)
                            st.lastSuccessAtMs.set(System.currentTimeMillis())
                            st.lastError = null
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
                                elapsedMs = elapsed,
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            val elapsed = System.currentTimeMillis() - start
                            val safeMsg = sanitizeMessage(t.message ?: "Source search failed")
                            st.lastLatencyMs.set(elapsed)
                            st.errorCount.incrementAndGet()
                            st.lastError = safeMsg
                            val err = CinovaSourceError(
                                sourceId = source.id,
                                ecosystem = source.ecosystem,
                                message = safeMsg,
                                causeClass = t.javaClass.simpleName,
                            )
                            errors += err
                            recordError(err)
                            CinovaSearchResult(
                                sourceId = source.id,
                                ecosystem = source.ecosystem,
                                items = emptyList(),
                                error = err,
                                elapsedMs = elapsed,
                            )
                        }
                    }
                    send(OrchestratedSearchEvent.PartialResult(result))
                }
            }.forEach { it.join() }
        }

        val deduped = deduplicateAndRank(collected, query)
        val errList = errors.toList()
        if (searchCacheTtlMs > 0L && deduped.isNotEmpty()) {
            searchCache[cacheKey] = CachedSearch(System.currentTimeMillis(), deduped, errList)
            if (searchCache.size > 64) {
                val oldestKey = searchCache.entries.minByOrNull { it.value.createdAtMs }?.key
                if (oldestKey != null) searchCache.remove(oldestKey)
            }
        }
        send(OrchestratedSearchEvent.Completed(aggregated = deduped, errors = errList))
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
                concurrencySemaphore.withPermit {
                    val start = System.currentTimeMillis()
                    val st = stats.computeIfAbsent(source.id) { MutableProviderStats() }
                    try {
                        val list = withTimeoutOrNull(timeoutMs) {
                            source.getStreams(id, type, season, episode)
                        } ?: error("Timed out after ${timeoutMs}ms")
                        st.lastLatencyMs.set(System.currentTimeMillis() - start)
                        st.lastSuccessAtMs.set(System.currentTimeMillis())
                        st.lastError = null
                        list
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        val safeMsg = sanitizeMessage(t.message ?: "Stream extraction failed")
                        st.lastLatencyMs.set(System.currentTimeMillis() - start)
                        st.errorCount.incrementAndGet()
                        st.lastError = safeMsg
                        val err = CinovaSourceError(
                            sourceId = source.id,
                            ecosystem = source.ecosystem,
                            message = safeMsg,
                            causeClass = t.javaClass.simpleName,
                        )
                        errors += err
                        recordError(err)
                        emptyList()
                    }
                }
            }
        }.awaitAll().flatten()

        CinovaStreamIntelligence.deduplicate(allStreams) to errors.toList()
    }

    fun deduplicateAndRank(items: List<CinovaMedia>, queryText: String): List<CinovaMedia> =
        deduplicateAndRank(items, CinovaSearchQuery(text = queryText))

    fun deduplicateAndRank(items: List<CinovaMedia>, query: CinovaSearchQuery): List<CinovaMedia> {
        val normalizedTargets = buildSet {
            add(normalizeTitle(query.text))
            query.originalTitle?.takeIf { it.isNotBlank() }?.let { add(normalizeTitle(it)) }
            query.alternativeTitles.filter { it.isNotBlank() }.forEach { add(normalizeTitle(it)) }
        }.filter { it.isNotEmpty() }.toSet()
        val primaryNorm = normalizeTitle(query.text)

        val grouped = linkedMapOf<String, CinovaMedia>()
        for (item in items) {
            val key = "${normalizeTitle(item.metadata.title)}|${item.metadata.year ?: ""}|${item.type.name}"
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
            compareByDescending<CinovaMedia> { normalizeTitle(it.metadata.title) in normalizedTargets }
                .thenByDescending { query.year != null && it.metadata.year == query.year }
                .thenByDescending { primaryNorm.isNotEmpty() && normalizeTitle(it.metadata.title).startsWith(primaryNorm) }
                .thenByDescending { it.alternateSources.size }
                .thenBy { it.metadata.title.lowercase(Locale.ROOT) },
        )
    }

    private fun buildCacheKey(query: CinovaSearchQuery): String = listOf(
        normalizeTitle(query.text),
        query.mediaType?.name.orEmpty(),
        query.language.orEmpty().lowercase(Locale.ROOT),
        query.year?.toString().orEmpty(),
        query.season?.toString().orEmpty(),
        query.episode?.toString().orEmpty(),
        query.tmdbId?.toString().orEmpty(),
        query.imdbId.orEmpty(),
    ).joinToString("|")

    private fun recordError(err: CinovaSourceError) {
        recentErrors.add(err)
        while (recentErrors.size > 100) {
            recentErrors.removeAt(0)
        }
    }

    companion object {
        private val NON_ALNUM_RX = Regex("""[^a-z0-9]+""")
        private val SENSITIVE_HEADER_RX = Regex("""(api_key|apikey|token|authorization|cookie|password)=[^&\s]+""", RegexOption.IGNORE_CASE)

        fun normalizeTitle(raw: String): String =
            raw.trim().lowercase(Locale.ROOT).replace(NON_ALNUM_RX, " ").trim()

        fun sanitizeMessage(raw: String): String =
            SENSITIVE_HEADER_RX.replace(raw) { "${it.groupValues[1]}=***" }
    }
}
