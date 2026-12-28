package com.shintopc.cinova.sources.orchestration

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaHomeResult
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaIdentity
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSearchResult
import com.shintopc.cinova.sources.model.CinovaSeason
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.CinovaStreamIntelligence
import com.shintopc.cinova.sources.model.HomeCatalogSection
import com.shintopc.cinova.sources.model.OrchestratedHomeEvent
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

private data class CachedHome(
    val createdAtMs: Long,
    val sections: List<HomeCatalogSection>,
    val allItems: List<CinovaMedia>,
    val errors: List<CinovaSourceError>,
)

/**
 * Coordinates concurrent home catalog discovery, search, media details, episodes, stream
 * aggregation, failure isolation, bounded concurrency, diagnostics, caching, and deduplication
 * across all enabled [CinovaSource] instances.
 */
class CinovaSourceOrchestrator(
    private val defaultTimeoutMs: Long = 15_000L,
    private val maxConcurrentSources: Int = 8,
    private val searchCacheTtlMs: Long = 30_000L,
    private val homeCacheTtlMs: Long = 60_000L,
) {
    private val registeredSources = ConcurrentHashMap<String, CinovaSource>()
    private val disabledSources = ConcurrentHashMap.newKeySet<String>()
    private val disabledEcosystems = ConcurrentHashMap.newKeySet<CinovaEcosystem>()
    private val recentErrors = CopyOnWriteArrayList<CinovaSourceError>()
    private val stats = ConcurrentHashMap<String, MutableProviderStats>()
    private val searchCache = ConcurrentHashMap<String, CachedSearch>()
    private val homeCache = ConcurrentHashMap<Int, CachedHome>()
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
        homeCache.clear()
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
     * Loads home catalogs concurrently from all active catalog-capable sources (bounded by
     * [maxConcurrentSources]), emitting progressive [OrchestratedHomeEvent.PartialResult] updates
     * as each provider responds, followed by [OrchestratedHomeEvent.Completed].
     *
     * Search-only and stream-only providers are excluded rather than fabricating catalog rows.
     */
    fun loadHome(
        page: Int = 1,
        timeoutMs: Long = defaultTimeoutMs,
        bypassCache: Boolean = false,
    ): Flow<OrchestratedHomeEvent> = channelFlow {
        val now = System.currentTimeMillis()
        if (!bypassCache && homeCacheTtlMs > 0L) {
            val hit = homeCache[page]
            if (hit != null && now - hit.createdAtMs <= homeCacheTtlMs) {
                send(OrchestratedHomeEvent.Completed(hit.sections, hit.allItems, hit.errors))
                return@channelFlow
            }
        }

        val targets = activeSources().filter { it.capabilities.supportsCatalog }
        if (targets.isEmpty()) {
            send(OrchestratedHomeEvent.Completed(emptyList(), emptyList(), emptyList()))
            return@channelFlow
        }

        val collectedRows = CopyOnWriteArrayList<Triple<String, String, List<CinovaMedia>>>()
        val errors = CopyOnWriteArrayList<CinovaSourceError>()

        coroutineScope {
            targets.map { source ->
                launch {
                    val result = concurrencySemaphore.withPermit {
                        val start = System.currentTimeMillis()
                        val st = stats.computeIfAbsent(source.id) { MutableProviderStats() }
                        st.lastSearchAtMs.set(start)
                        try {
                            val rows = withTimeoutOrNull(timeoutMs) {
                                source.getHome(page)
                            } ?: error("Timed out after ${timeoutMs}ms")
                            val elapsed = System.currentTimeMillis() - start
                            st.lastLatencyMs.set(elapsed)
                            st.lastSuccessAtMs.set(System.currentTimeMillis())
                            st.lastError = null
                            val nonEmptyRows = rows.filterValues { it.isNotEmpty() }
                            nonEmptyRows.forEach { (rowTitle, items) ->
                                collectedRows += Triple(source.name, rowTitle, items)
                            }
                            CinovaHomeResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                ecosystem = source.ecosystem,
                                rows = nonEmptyRows,
                                elapsedMs = elapsed,
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            val elapsed = System.currentTimeMillis() - start
                            val safeMsg = sanitizeMessage(t.message ?: "Catalog load failed")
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
                            CinovaHomeResult(
                                sourceId = source.id,
                                sourceName = source.name,
                                ecosystem = source.ecosystem,
                                rows = emptyMap(),
                                error = err,
                                elapsedMs = elapsed,
                            )
                        }
                    }
                    val snapshotSections = buildHomeSections(collectedRows.toList())
                    send(OrchestratedHomeEvent.PartialResult(result, snapshotSections))
                }
            }.forEach { it.join() }
        }

        val finalRows = collectedRows.toList()
        val finalSections = buildHomeSections(finalRows)
        val allDeduped = deduplicateMedia(finalRows.flatMap { it.third })
        val errList = errors.toList()
        if (homeCacheTtlMs > 0L && allDeduped.isNotEmpty()) {
            homeCache[page] = CachedHome(System.currentTimeMillis(), finalSections, allDeduped, errList)
        }
        send(OrchestratedHomeEvent.Completed(finalSections, allDeduped, errList))
    }

    /**
     * Fetches enriched media details from the owning provider (or any active details-capable
     * provider matching the item). Never requires TMDB.
     */
    suspend fun collectMediaDetails(
        media: CinovaMedia,
        timeoutMs: Long = defaultTimeoutMs,
    ): CinovaMedia {
        val owner = registeredSources[media.sourceId]?.takeIf {
            it.id !in disabledSources &&
                it.ecosystem !in disabledEcosystems &&
                it.status == CinovaSourceStatus.READY &&
                it.capabilities.supportsDetails
        } ?: return media
        return try {
            concurrencySemaphore.withPermit {
                withTimeoutOrNull(timeoutMs) { owner.getDetails(media) } ?: media
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safeMsg = sanitizeMessage(t.message ?: "Details lookup failed")
            recordError(CinovaSourceError(owner.id, owner.ecosystem, safeMsg, t.javaClass.simpleName))
            media
        }
    }

    /**
     * Fetches seasons and episodes from the owning episode-capable provider (or alternate sources
     * registered on the aggregated [media] item).
     */
    suspend fun collectSeasons(
        media: CinovaMedia,
        timeoutMs: Long = defaultTimeoutMs,
    ): List<CinovaSeason> {
        val candidates = buildList {
            add(media.sourceId to media.url)
            addAll(media.alternateSources)
        }.distinct()
        for ((srcId, url) in candidates) {
            val src = registeredSources[srcId]?.takeIf {
                it.id !in disabledSources &&
                    it.ecosystem !in disabledEcosystems &&
                    it.status == CinovaSourceStatus.READY &&
                    it.capabilities.supportsEpisodes
            } ?: continue
            val seasons = try {
                concurrencySemaphore.withPermit {
                    withTimeoutOrNull(timeoutMs) { src.getSeasons(media.copy(sourceId = srcId, url = url)) }.orEmpty()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val safeMsg = sanitizeMessage(t.message ?: "Episodes lookup failed")
                recordError(CinovaSourceError(src.id, src.ecosystem, safeMsg, t.javaClass.simpleName))
                emptyList()
            }
            if (seasons.isNotEmpty()) return seasons
        }
        return emptyList()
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

    fun deduplicateMedia(items: List<CinovaMedia>): List<CinovaMedia> {
        val merged = mutableListOf<CinovaMedia>()
        val keyToIndex = mutableMapOf<String, Int>()
        for (item in items) {
            val year = item.metadata.year?.toString().orEmpty()
            val candidateKeys = CinovaMediaIdentity.titleKeys(item.metadata).map { "$it|$year|${item.type.name}" }
            val existingIdx = candidateKeys.firstNotNullOfOrNull { keyToIndex[it] }
            if (existingIdx == null) {
                val idx = merged.size
                merged += item.copy(
                    alternateSources = (item.alternateSources + (item.sourceId to item.url)).distinct(),
                )
                candidateKeys.forEach { keyToIndex[it] = idx }
            } else {
                val existing = merged[existingIdx]
                val combined = existing.copy(
                    alternateSources = (existing.alternateSources + item.alternateSources + (item.sourceId to item.url)).distinct(),
                    metadata = existing.metadata.copy(
                        posterUrl = existing.metadata.posterUrl ?: item.metadata.posterUrl,
                        backdropUrl = existing.metadata.backdropUrl ?: item.metadata.backdropUrl,
                        description = existing.metadata.description.ifBlank { item.metadata.description },
                        rating = existing.metadata.rating ?: item.metadata.rating,
                        year = existing.metadata.year ?: item.metadata.year,
                        language = existing.metadata.language ?: item.metadata.language,
                        genres = (existing.metadata.genres + item.metadata.genres).distinct(),
                        cast = (existing.metadata.cast + item.metadata.cast).distinct(),
                        originalTitle = existing.metadata.originalTitle ?: item.metadata.originalTitle,
                        alternativeTitles = (existing.metadata.alternativeTitles + item.metadata.alternativeTitles).distinct(),
                    ),
                )
                merged[existingIdx] = combined
                CinovaMediaIdentity.titleKeys(combined.metadata)
                    .map { "$it|${combined.metadata.year?.toString().orEmpty()}|${combined.type.name}" }
                    .forEach { keyToIndex[it] = existingIdx }
            }
        }
        return merged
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

        return deduplicateMedia(items).sortedWith(
            compareByDescending<CinovaMedia> { media ->
                CinovaMediaIdentity.titleKeys(media.metadata).any { it in normalizedTargets }
            }
                .thenByDescending { query.year != null && it.metadata.year == query.year }
                .thenByDescending { media ->
                    primaryNorm.isNotEmpty() && CinovaMediaIdentity.titleKeys(media.metadata).any { it.startsWith(primaryNorm) }
                }
                .thenByDescending { it.alternateSources.size }
                .thenBy { it.metadata.title.lowercase(Locale.ROOT) },
        )
    }

    /**
     * Groups real provider-returned catalog rows into Home sections without fabricating rankings.
     */
    fun buildHomeSections(rows: List<Triple<String, String, List<CinovaMedia>>>): List<HomeCatalogSection> {
        data class Bucket(
            val key: String,
            val title: String,
            val subtitle: String,
            val order: Int,
            val items: MutableList<CinovaMedia> = mutableListOf(),
            val sources: MutableSet<String> = linkedSetOf(),
        )

        val buckets = linkedMapOf<String, Bucket>()
        fun addToBucket(key: String, title: String, subtitle: String, order: Int, sourceName: String, items: List<CinovaMedia>) {
            if (items.isEmpty()) return
            val b = buckets.getOrPut(key) { Bucket(key, title, subtitle, order) }
            b.sources += sourceName
            b.items += items
        }

        val knownLanguages = listOf(
            "english" to ("lang_english" to "English Movies"),
            "malayalam" to ("lang_malayalam" to "Malayalam Movies"),
            "hindi" to ("lang_hindi" to "Hindi Movies"),
            "tamil" to ("lang_tamil" to "Tamil Movies"),
        )
        val knownGenres = listOf("Action", "Drama", "Comedy", "Sci-Fi", "Thriller", "Horror", "Romance", "Documentary", "Animation")

        for ((sourceName, rowTitle, items) in rows) {
            if (items.isEmpty()) continue
            val lower = rowTitle.lowercase(Locale.ROOT)
            val movies = items.filter { it.type == CinovaMediaType.MOVIE }
            val series = items.filter { it.type == CinovaMediaType.SERIES }
            val anime = items.filter { it.type == CinovaMediaType.ANIME }

            when {
                lower.contains("recently added") && (movies.isNotEmpty() || lower.contains("movie")) ->
                    addToBucket("recently_added_movies", "Recently Added Movies", "From enabled providers", 20, sourceName, movies.ifEmpty { items })
                (lower.contains("latest") || lower.contains("new") || lower.contains("now playing")) && (series.isNotEmpty() && movies.isEmpty()) ->
                    addToBucket("latest_series", "Latest Series", "From enabled providers", 30, sourceName, series)
                (lower.contains("latest") || lower.contains("new") || lower.contains("now playing")) && (movies.isNotEmpty() || lower.contains("movie")) ->
                    addToBucket("latest_movies", "Latest Available Movies", "From enabled providers", 10, sourceName, movies.ifEmpty { items })
                (lower.contains("popular") || lower.contains("top") || lower.contains("trending")) && (series.isNotEmpty() && movies.isEmpty()) ->
                    addToBucket("popular_series", "Popular Series", "Reported by providers", 50, sourceName, series)
                (lower.contains("popular") || lower.contains("top") || lower.contains("trending")) && (movies.isNotEmpty() || lower.contains("movie")) ->
                    addToBucket("popular_movies", "Popular Movies", "Reported by providers", 40, sourceName, movies.ifEmpty { items })
                else -> {
                    val slug = normalizeTitle(rowTitle).replace(' ', '_').ifBlank { "provider" }
                    addToBucket("provider_$slug", rowTitle, "From $sourceName", 200, sourceName, items)
                }
            }

            // Real language sections when row title or item metadata specifies the language.
            knownLanguages.forEachIndexed { idx, (langKey, pair) ->
                val (bucketKey, bucketTitle) = pair
                val langMovies = movies.filter { m ->
                    lower.contains(langKey) || m.metadata.language.orEmpty().lowercase(Locale.ROOT).contains(langKey)
                }
                if (langMovies.isNotEmpty()) {
                    addToBucket(bucketKey, bucketTitle, "From enabled providers", 60 + idx, sourceName, langMovies)
                }
            }

            // Real genre sections when item metadata actually carries the genre.
            knownGenres.forEachIndexed { idx, genre ->
                val genreItems = items.filter { m ->
                    m.metadata.genres.any { g -> g.equals(genre, ignoreCase = true) }
                }
                if (genreItems.isNotEmpty()) {
                    addToBucket("genre_${genre.lowercase(Locale.ROOT)}", genre, "From enabled providers", 100 + idx, sourceName, genreItems)
                }
            }

            // Anime only from non-Mangayomi integrations that report ANIME type.
            if (anime.isNotEmpty()) {
                addToBucket("anime", "Anime", "From enabled providers", 150, sourceName, anime)
            }
        }

        return buckets.values
            .sortedWith(compareBy<Bucket> { it.order }.thenBy { it.title.lowercase(Locale.ROOT) })
            .map { b ->
                val deduped = deduplicateMedia(b.items)
                val sourceList = b.sources.joinToString(", ")
                HomeCatalogSection(
                    key = b.key,
                    title = b.title,
                    subtitle = if (b.sources.size > 1) "${deduped.size} titles · $sourceList" else "${deduped.size} titles · $sourceList",
                    items = deduped,
                    sourceNames = b.sources.toSet(),
                )
            }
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
