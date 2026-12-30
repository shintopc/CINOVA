/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import com.shintopc.cinova.online.ExternalIds
import com.shintopc.cinova.online.MatchConfidence
import com.shintopc.cinova.online.MediaBucket
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.SearchRanker
import com.shintopc.cinova.online.UnifiedSearchGrouper
import com.shintopc.cinova.online.UnifiedTitleGroup
import java.util.LinkedHashMap
import kotlin.math.abs

/**
 * Incremental search aggregator for CINOVA NEXUS.
 *
 * Key optimizations over full batch regrouping:
 *  - Caches [UnifiedSearchGrouper.ParsedEntry] per item so Unicode NFD normalization and regexes
 *    never re-run on previously ingested items.
 *  - Skips unchanged provider payloads (`lastProviderSignature`).
 *  - Indexes entries by title/season bucket and external ID so ingestion updates only affected buckets.
 *  - Detects newly introduced remake ambiguity and re-clusters ONLY the affected title bucket.
 *  - Preserves every strict matching rule from [UnifiedSearchGrouper] (years, seasons, media buckets,
 *    external ID conflicts, numeric titles, standalone Sub/Dub, same-provider distinct URLs).
 */
class IncrementalSearchAggregator(
    private val maxParsedCache: Int = 2_000,
    private val speedStats: (String) -> Pair<Int, Long>? = { api ->
        ProviderPerformanceTracker.get(api)?.let { it.consecutiveFails to it.avgMs }
    },
) {
    private val lock = Any()
    private var activeQid: Long = 0L
    private var query: String = ""
    private var sourceRank: Map<String, Int> = emptyMap()
    private var pinRank: Map<String, Int> = emptyMap()
    private var externalIdsByKey: Map<String, ExternalIds> = emptyMap()

    // Bounded LRU cache of parsed title metadata (avoids repeated regex + NFD work).
    private val parsedCache = object : LinkedHashMap<String, UnifiedSearchGrouper.ParsedEntry>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, UnifiedSearchGrouper.ParsedEntry>?): Boolean =
            size > maxParsedCache
    }

    // Per-provider ingested entries (normalizedUrl-deduplicated).
    private val entriesByProvider = HashMap<String, List<UnifiedSearchGrouper.ParsedEntry>>()
    private val lastProviderSig = HashMap<String, Int>()

    // Bucket index: titleKey -> entries across all providers sharing that normalized title+season.
    private val entriesByTitleBucket = HashMap<String, MutableList<UnifiedSearchGrouper.ParsedEntry>>()
    // Group cache: titleKey -> currently computed groups + cached bestScore (recomputed ONLY when bucket changes).
    private data class CachedGroup(val group: UnifiedTitleGroup, val bestScore: Int)
    private val groupsByTitleBucket = HashMap<String, List<CachedGroup>>()
    // Optional external-ID merge tracking (only populated when externalIdsByKey is non-empty).
    private var cachedDisplayGroups: List<UnifiedTitleGroup> = emptyList()
    private var dirtyDisplayOrder: Boolean = false

    data class UpdateStats(
        val parsedNew: Int,
        val reusedCached: Int,
        val skippedUnchanged: Boolean,
        val groupingMs: Long,
        val rankingMs: Long,
    )

    /**
     * Advances the aggregator's minimum accepted query generation under [lock].
     * Called atomically when a newer query starts or cancels so stale coroutines can never
     * reset or ingest into the aggregator after the query has been superseded.
     */
    fun advanceQid(minQid: Long) {
        synchronized(lock) {
            if (minQid > activeQid) activeQid = minQid
        }
    }

    /**
     * Resets state only if [qid] is still current (>= [activeQid]).
     * Returns false without mutating state when a newer query has already claimed ownership.
     */
    fun resetForQid(
        qid: Long,
        query: String,
        sourceOrder: List<String> = emptyList(),
        pinnedNames: List<String> = emptyList(),
        externalIdsByKey: Map<String, ExternalIds> = emptyMap(),
    ): Boolean {
        synchronized(lock) {
            if (qid < activeQid) return false
            activeQid = qid
            resetLocked(query, sourceOrder, pinnedNames, externalIdsByKey)
            return true
        }
    }

    fun reset(
        query: String,
        sourceOrder: List<String> = emptyList(),
        pinnedNames: List<String> = emptyList(),
        externalIdsByKey: Map<String, ExternalIds> = emptyMap(),
    ) {
        synchronized(lock) {
            resetLocked(query, sourceOrder, pinnedNames, externalIdsByKey)
        }
    }

    private fun resetLocked(
        query: String,
        sourceOrder: List<String>,
        pinnedNames: List<String>,
        externalIdsByKey: Map<String, ExternalIds>,
    ) {
        this.query = query
        this.sourceRank = sourceOrder.withIndex().associate { it.value to it.index }
        this.pinRank = pinnedNames.withIndex().associate { it.value to it.index }
        this.externalIdsByKey = externalIdsByKey
        entriesByProvider.clear()
        lastProviderSig.clear()
        entriesByTitleBucket.clear()
        groupsByTitleBucket.clear()
        cachedDisplayGroups = emptyList()
        dirtyDisplayOrder = false
    }

    /** Updates ranking preferences without clearing already-ingested entries. */
    fun updatePreferences(sourceOrder: List<String>, pinnedNames: List<String>) {
        synchronized(lock) {
            val newSource = sourceOrder.withIndex().associate { it.value to it.index }
            val newPin = pinnedNames.withIndex().associate { it.value to it.index }
            if (newSource == sourceRank && newPin == pinRank) return
            sourceRank = newSource
            pinRank = newPin
            // Re-rank each bucket's primary variant without re-parsing any item!
            for (bucketKey in entriesByTitleBucket.keys.toList()) {
                rebuildBucketLocked(bucketKey)
            }
            dirtyDisplayOrder = true
        }
    }

    /** Query-guarded [ingestProviderDeferred]; returns null if [qid] is no longer active. */
    fun ingestProviderDeferredForQid(api: String, items: List<OnlineItem>, qid: Long): UpdateStats? {
        val t0 = System.nanoTime()
        synchronized(lock) {
            if (qid != activeQid) return null
            return ingestLocked(api, items, t0)
        }
    }

    /**
     * Ingests results from one provider without forcing an immediate full display re-sort.
     * Call [snapshot] on a coalesced UI cadence for massive savings at 100-600+ provider scale.
     */
    fun ingestProviderDeferred(api: String, items: List<OnlineItem>): UpdateStats {
        val t0 = System.nanoTime()
        synchronized(lock) {
            return ingestLocked(api, items, t0)
        }
    }

    /** Query-guarded [ingestProvider]; returns null if [qid] is no longer active. */
    fun ingestProviderForQid(api: String, items: List<OnlineItem>, qid: Long): Pair<List<UnifiedTitleGroup>, UpdateStats>? {
        val t0 = System.nanoTime()
        synchronized(lock) {
            if (qid != activeQid) return null
            val stats = ingestLocked(api, items, t0)
            return snapshotLocked() to stats
        }
    }

    /** Ingests results from one provider incrementally; returns stats + current display groups. */
    fun ingestProvider(api: String, items: List<OnlineItem>): Pair<List<UnifiedTitleGroup>, UpdateStats> {
        val t0 = System.nanoTime()
        synchronized(lock) {
            val stats = ingestLocked(api, items, t0)
            return snapshotLocked() to stats
        }
    }

    private fun ingestLocked(api: String, items: List<OnlineItem>, t0: Long): UpdateStats {
        val sig = computePayloadSignature(items)
        if (lastProviderSig[api] == sig && entriesByProvider.containsKey(api)) {
            return UpdateStats(parsedNew = 0, reusedCached = items.size, skippedUnchanged = true, groupingMs = 0L, rankingMs = 0L)
        }

        // Drop any previous entries for this provider from affected buckets.
        val affectedBuckets = HashSet<String>()
        entriesByProvider.remove(api)?.forEach { old ->
            val bk = bucketKeyOf(old)
            affectedBuckets.add(bk)
            entriesByTitleBucket[bk]?.removeAll { it.item.api == api }
            if (entriesByTitleBucket[bk]?.isEmpty() == true) {
                entriesByTitleBucket.remove(bk)
                groupsByTitleBucket.remove(bk)
            }
        }

        // Parse ONLY new/changed items; reuse cached ParsedEntry everywhere else.
        var parsedNew = 0
        var reused = 0
        val seenUrls = HashSet<String>()
        val freshEntries = ArrayList<UnifiedSearchGrouper.ParsedEntry>(items.size)
        val tRankStart = System.nanoTime()
        for (item in items) {
            val score = SearchRanker.score(query, item.name)
            val cacheId = "${item.key}|${item.name.hashCode()}|${item.year ?: -1}|${item.type.orEmpty()}"
            val cached = parsedCache[cacheId]
            val entry = if (cached != null) {
                reused++
                val extIds = externalIdsByKey[item.key] ?: cached.externalIds
                if (cached.searchScore == score && cached.externalIds == extIds && cached.item == item) cached
                else cached.copy(item = item, searchScore = score, externalIds = extIds)
            } else {
                parsedNew++
                val parsed = UnifiedSearchGrouper.parse(
                    SearchRanker.Ranked(item = item, score = score, alsoOn = 0),
                    externalIds = externalIdsByKey[item.key] ?: ExternalIds(),
                )
                parsedCache[cacheId] = parsed
                parsed
            }
            val dedupeKey = entry.normalizedUrl
            if (seenUrls.add(dedupeKey)) {
                freshEntries.add(entry)
            }
        }
        val rankingMs = ((System.nanoTime() - tRankStart).coerceAtLeast(0L)) / 1_000_000L

        entriesByProvider[api] = freshEntries
        lastProviderSig[api] = sig

        for (e in freshEntries) {
            val bk = bucketKeyOf(e)
            affectedBuckets.add(bk)
            entriesByTitleBucket.getOrPut(bk) { ArrayList(3) }.add(e)
        }

        // Rebuild ONLY the buckets touched by this provider (or all if external IDs could bridge buckets).
        if (externalIdsByKey.isNotEmpty()) {
            rebuildAllWithExternalIdsLocked()
        } else {
            for (bk in affectedBuckets) {
                if (entriesByTitleBucket.containsKey(bk)) {
                    rebuildBucketLocked(bk)
                }
            }
        }

        dirtyDisplayOrder = true
        val groupingMs = ((System.nanoTime() - t0).coerceAtLeast(0L)) / 1_000_000L
        return UpdateStats(parsedNew, reused, skippedUnchanged = false, groupingMs = groupingMs, rankingMs = rankingMs)
    }

    /** Query-guarded [removeProvider]; returns null if [qid] is no longer active. */
    fun removeProviderForQid(api: String, qid: Long): List<UnifiedTitleGroup>? {
        synchronized(lock) {
            if (qid != activeQid) return null
            return removeProviderLocked(api)
        }
    }

    /** Removes a dropped or disabled provider and updates only affected groups. */
    fun removeProvider(api: String): List<UnifiedTitleGroup> =
        synchronized(lock) { removeProviderLocked(api) }

    private fun removeProviderLocked(api: String): List<UnifiedTitleGroup> {
        val removed = entriesByProvider.remove(api) ?: return snapshotLocked()
        lastProviderSig.remove(api)
        val affected = HashSet<String>()
        for (old in removed) {
            val bk = bucketKeyOf(old)
            affected.add(bk)
            entriesByTitleBucket[bk]?.removeAll { it.item.api == api }
            if (entriesByTitleBucket[bk]?.isEmpty() == true) {
                entriesByTitleBucket.remove(bk)
                groupsByTitleBucket.remove(bk)
            }
        }
        if (externalIdsByKey.isNotEmpty()) {
            rebuildAllWithExternalIdsLocked()
        } else {
            for (bk in affected) {
                if (entriesByTitleBucket.containsKey(bk)) {
                    rebuildBucketLocked(bk)
                }
            }
        }
        dirtyDisplayOrder = true
        return snapshotLocked()
    }

    /** Query-guarded [snapshot]; returns null if [qid] is no longer active. */
    fun snapshotForQid(qid: Long): List<UnifiedTitleGroup>? =
        synchronized(lock) { if (qid != activeQid) null else snapshotLocked() }

    fun snapshot(): List<UnifiedTitleGroup> = synchronized(lock) { snapshotLocked() }

    private fun snapshotLocked(): List<UnifiedTitleGroup> {
        if (!dirtyDisplayOrder) return cachedDisplayGroups
        val flat = ArrayList<CachedGroup>()
        for (list in groupsByTitleBucket.values) flat.addAll(list)
        val usedIds = HashSet<String>(flat.size * 2)
        val unique = flat.map { cg ->
            val g = cg.group
            val uniqueId = if (usedIds.add(g.groupId)) g.groupId else {
                val withKey = "${g.groupId}|${g.primary.key}"
                if (usedIds.add(withKey)) withKey else {
                    var n = 2
                    while (!usedIds.add("$withKey#$n")) n++
                    "$withKey#$n"
                }
            }
            if (uniqueId == g.groupId) cg else cg.copy(group = g.copy(groupId = uniqueId))
        }
        val sorted = unique.sortedWith(
            compareByDescending<CachedGroup> { it.bestScore }
                .thenBy { pinRank[it.group.primary.api] ?: Int.MAX_VALUE }
                .thenBy { sourceRank[it.group.primary.api] ?: Int.MAX_VALUE }
                .thenByDescending { it.group.sourceCount }
                .thenBy { it.group.groupId },
        ).map { it.group }
        cachedDisplayGroups = sorted
        dirtyDisplayOrder = false
        return sorted
    }

    private fun bucketKeyOf(e: UnifiedSearchGrouper.ParsedEntry): String {
        val base = if (e.compact.length >= 4) e.compact else e.articleStripped
        return "$base|s:${e.season ?: 0}"
    }

    /** Re-clusters a single title/season bucket deterministically (handles remake splitting locally). */
    private fun rebuildBucketLocked(bucketKey: String) {
        val entries = entriesByTitleBucket[bucketKey].orEmpty()
        if (entries.isEmpty()) {
            groupsByTitleBucket.remove(bucketKey)
            return
        }

        // Fast path: 1 entry -> no clustering overhead.
        if (entries.size == 1) {
            val e = entries[0]
            val groupId = computeSingletonId(e)
            groupsByTitleBucket[bucketKey] = listOf(
                CachedGroup(UnifiedTitleGroup(groupId, e.item, listOf(e.item), MatchConfidence.NO_MATCH), e.searchScore),
            )
            return
        }

        // Remake ambiguity per media family inside this bucket.
        val yearsByFamily = HashMap<String, MutableSet<Int>>()
        for (e in entries) {
            if (e.year != null) {
                yearsByFamily.getOrPut(e.bucket.familyKey()) { HashSet() }.add(e.year)
            }
        }
        fun isAmbiguous(e: UnifiedSearchGrouper.ParsedEntry): Boolean {
            val ys = yearsByFamily[e.bucket.familyKey()] ?: return false
            return ys.size >= 2 && (ys.max() - ys.min()) > 1
        }

        // Canonical sort so output is independent of provider arrival order.
        val ordered = entries.sortedWith(
            compareByDescending<UnifiedSearchGrouper.ParsedEntry> { !it.externalIds.isEmpty() }
                .thenByDescending { it.year != null }
                .thenBy { it.year ?: Int.MAX_VALUE }
                .thenBy { it.canonicalTitle }
                .thenBy { it.bucket.ordinal }
                .thenBy { sourceRank[it.item.api] ?: Int.MAX_VALUE }
                .thenBy { it.item.api }
                .thenBy { it.normalizedUrl },
        )

        val clusters = ArrayList<LocalCluster>()
        for (entry in ordered) {
            val ambiguous = isAmbiguous(entry)
            var best: LocalCluster? = null
            var bestConf = MatchConfidence.NO_MATCH
            for (c in clusters) {
                val conf = c.matchAgainst(entry, ambiguous)
                if (conf.rank > bestConf.rank) {
                    bestConf = conf
                    best = c
                    if (bestConf == MatchConfidence.EXACT_ID) break
                }
            }
            if (best != null && bestConf != MatchConfidence.NO_MATCH) {
                best.add(entry, bestConf)
            } else {
                clusters.add(LocalCluster(mutableListOf(entry)))
            }
        }

        val variantCmp = variantComparator()
        groupsByTitleBucket[bucketKey] = clusters.map { c ->
            val sorted = c.entries.sortedWith(variantCmp)
            val primary = sorted.first()
            val conf = if (sorted.size == 1) MatchConfidence.NO_MATCH else c.bestConfidence
            val gid = computeGroupId(c, primary, sorted.size)
            val bestScore = sorted.maxOfOrNull { it.searchScore } ?: 0
            CachedGroup(UnifiedTitleGroup(gid, primary.item, sorted.map { it.item }, conf), bestScore)
        }
    }

    /** Fallback path when external IDs are supplied (allows ID-based merging across different localized titles). */
    private fun rebuildAllWithExternalIdsLocked() {
        val allRanked = entriesByProvider.values.flatten().map {
            SearchRanker.Ranked(it.item, it.searchScore, 0)
        }
        val scoreByKey = allRanked.associate { it.item.key to it.score }
        val grouped = UnifiedSearchGrouper.group(
            ranked = allRanked,
            sourceOrder = sourceRank.entries.sortedBy { it.value }.map { it.key },
            pinnedNames = pinRank.entries.sortedBy { it.value }.map { it.key },
            externalIdsByKey = externalIdsByKey,
        )
        groupsByTitleBucket.clear()
        groupsByTitleBucket["__ext__"] = grouped.map { g ->
            CachedGroup(g, g.variants.maxOfOrNull { scoreByKey[it.key] ?: 0 } ?: 0)
        }
    }

    private fun variantComparator(): Comparator<UnifiedSearchGrouper.ParsedEntry> =
        compareBy(
            { pinRank[it.item.api] ?: Int.MAX_VALUE },
            { -it.searchScore },
            { speedStats(it.item.api)?.first ?: 0 },
            { speedStats(it.item.api)?.second ?: (Long.MAX_VALUE / 2) },
            { sourceRank[it.item.api] ?: Int.MAX_VALUE },
            { it.item.api },
            { it.normalizedUrl },
        )

    private fun computeSingletonId(e: UnifiedSearchGrouper.ParsedEntry): String {
        val idKey = e.externalIds.stableIdKey()
        if (idKey != null) return idKey
        val titlePart = if (e.compact.length >= 4) e.compact else e.articleStripped
        val yearPart = e.year?.toString() ?: "ny"
        val seasonPart = e.season?.toString() ?: "ns"
        val bucketPart = e.bucket.familyKey()
        return if (e.year == null) "t:$titlePart|$yearPart|$seasonPart|$bucketPart|${e.item.key}"
        else "t:$titlePart|$yearPart|$seasonPart|$bucketPart"
    }

    private fun computeGroupId(
        c: LocalCluster,
        primary: UnifiedSearchGrouper.ParsedEntry,
        size: Int,
    ): String {
        val idKey = c.ids.firstNotNullOfOrNull { it.stableIdKey() }
        if (idKey != null) return idKey
        val titlePart = if (primary.compact.length >= 4) primary.compact else primary.articleStripped
        val yearPart = c.knownYears.minOrNull()?.toString() ?: "ny"
        val seasonPart = primary.season?.toString() ?: "ns"
        val bucketPart = primary.bucket.familyKey()
        return if (size == 1 && primary.year == null) "t:$titlePart|$yearPart|$seasonPart|$bucketPart|${primary.item.key}"
        else "t:$titlePart|$yearPart|$seasonPart|$bucketPart"
    }

    private fun computePayloadSignature(items: List<OnlineItem>): Int {
        var h = items.size
        for (it in items) {
            h = 31 * h + it.key.hashCode()
            h = 31 * h + it.name.hashCode()
            h = 31 * h + (it.year ?: 0)
        }
        return h
    }

    private class LocalCluster(
        val entries: MutableList<UnifiedSearchGrouper.ParsedEntry>,
        var bestConfidence: MatchConfidence = MatchConfidence.NO_MATCH,
    ) {
        val apis: MutableSet<String> = entries.mapTo(HashSet()) { it.item.api }
        val knownYears: MutableSet<Int> = entries.mapNotNullTo(HashSet()) { it.year }
        val ids: MutableList<ExternalIds> = entries.mapNotNullTo(ArrayList()) { it.externalIds.takeUnless { id -> id.isEmpty() } }

        fun matchAgainst(cand: UnifiedSearchGrouper.ParsedEntry, ambiguous: Boolean): MatchConfidence {
            if (cand.item.api in apis) return MatchConfidence.NO_MATCH
            var idMatched = false
            if (!cand.externalIds.isEmpty()) {
                for (ex in ids) {
                    when (cand.externalIds.compareWith(ex)) {
                        false -> return MatchConfidence.NO_MATCH
                        true -> idMatched = true
                        null -> Unit
                    }
                }
            }
            if (idMatched) return MatchConfidence.EXACT_ID

            val rep = entries.first()
            if (!rep.bucket.isCompatibleWith(cand.bucket)) return MatchConfidence.NO_MATCH
            if (rep.season != cand.season) return MatchConfidence.NO_MATCH
            if (!UnifiedSearchGrouper.titlesMatch(rep, cand)) return MatchConfidence.NO_MATCH

            if (cand.year != null && knownYears.isNotEmpty()) {
                if (knownYears.any { abs(it - cand.year) > 1 }) return MatchConfidence.NO_MATCH
                return MatchConfidence.TITLE_YEAR_TYPE
            }
            if (rep.bucket == MediaBucket.UNKNOWN || cand.bucket == MediaBucket.UNKNOWN) {
                if (rep.bucket != cand.bucket) return MatchConfidence.NO_MATCH
            }
            if (ambiguous) return MatchConfidence.NO_MATCH
            return MatchConfidence.TITLE_TYPE_ONLY
        }

        fun add(e: UnifiedSearchGrouper.ParsedEntry, conf: MatchConfidence) {
            entries.add(e)
            apis.add(e.item.api)
            e.year?.let { knownYears.add(it) }
            if (!e.externalIds.isEmpty()) ids.add(e.externalIds)
            if (conf.rank > bestConfidence.rank) bestConfidence = conf
        }
    }
}
