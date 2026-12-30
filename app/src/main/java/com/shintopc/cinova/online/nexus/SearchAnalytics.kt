/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Privacy-safe live telemetry for CINOVA NEXUS.
 * Tracks pipeline latencies, cache efficiency, incremental reuse savings, Details load speed,
 * and automatic fallback timing. Never stores user query strings, private URLs, or credentials.
 */
object SearchAnalytics {
    data class Snapshot(
        val queriesMeasured: Long = 0L,
        val queryToFirstLocalMs: Long? = null,
        val queryToFirstProviderMs: Long? = null,
        val queryToFirstLiveMs: Long? = null,
        val queryToFirstGroupedMs: Long? = null,
        val totalCompletionMs: Long? = null,
        val lastGroupingMs: Long = 0L,
        val totalGroupingMs: Long = 0L,
        val lastRankingMs: Long = 0L,
        val totalRankingMs: Long = 0L,
        val cacheHits: Long = 0L,
        val staleHits: Long = 0L,
        val cacheMisses: Long = 0L,
        val parsedItemsCount: Long = 0L,
        val reusedParsedCount: Long = 0L,
        val skippedProviderOps: Long = 0L,
        val detailsLoadMs: Long? = null,
        val detailsCacheHit: Boolean? = null,
        val lastFallbackDurationMs: Long? = null,
        val completedProviders: Int = 0,
        val totalProviders: Int = 0,
        val providerDurationsMs: Map<String, Long> = emptyMap(),
    ) {
        val cacheHitRatio: Double
            get() {
                val total = cacheHits + staleHits + cacheMisses
                return if (total == 0L) 0.0 else (cacheHits + staleHits).toDouble() / total.toDouble()
            }
    }

    private const val MAX_PROVIDER_TIMINGS = 80
    private val lock = Any()
    private val querySeq = AtomicLong(0L)
    private var activeQueryId: Long = 0L
    private var activeQueryStartNs: Long = 0L

    private var snap = Snapshot()
    private val providerDurations = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean =
            size > MAX_PROVIDER_TIMINGS
    }

    private val _snapshot = MutableStateFlow(snap)
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    /** Begins timing a new search query; returns its opaque query session id. */
    fun beginQuery(nowNs: Long = System.nanoTime()): Long {
        val qid = querySeq.incrementAndGet()
        synchronized(lock) {
            activeQueryId = qid
            activeQueryStartNs = nowNs
            snap = snap.copy(
                queriesMeasured = snap.queriesMeasured + 1L,
                queryToFirstLocalMs = null,
                queryToFirstProviderMs = null,
                queryToFirstLiveMs = null,
                queryToFirstGroupedMs = null,
                totalCompletionMs = null,
                lastGroupingMs = 0L,
                lastRankingMs = 0L,
                completedProviders = 0,
                totalProviders = 0,
            )
            publishLocked()
        }
        return qid
    }

    fun markFirstLocal(qid: Long, nowNs: Long = System.nanoTime()) {
        synchronized(lock) {
            if (qid != activeQueryId || snap.queryToFirstLocalMs != null) return
            snap = snap.copy(queryToFirstLocalMs = elapsedMs(nowNs))
            publishLocked()
        }
    }

    fun markProviderFinished(qid: Long, provider: String, durationMs: Long, fromCache: Boolean, hasItems: Boolean, nowNs: Long = System.nanoTime()) {
        synchronized(lock) {
            providerDurations[provider] = durationMs.coerceAtLeast(0L)
            if (qid == activeQueryId) {
                val e = elapsedMs(nowNs)
                val firstProv = snap.queryToFirstProviderMs ?: e
                val firstLive = if (!fromCache && hasItems) (snap.queryToFirstLiveMs ?: e) else snap.queryToFirstLiveMs
                snap = snap.copy(
                    queryToFirstProviderMs = firstProv,
                    queryToFirstLiveMs = firstLive,
                    providerDurationsMs = LinkedHashMap(providerDurations),
                )
                publishLocked()
            }
        }
    }

    fun markFirstGrouped(qid: Long, nowNs: Long = System.nanoTime()) {
        synchronized(lock) {
            if (qid != activeQueryId || snap.queryToFirstGroupedMs != null) return
            snap = snap.copy(queryToFirstGroupedMs = elapsedMs(nowNs))
            publishLocked()
        }
    }

    fun markQueryComplete(qid: Long, nowNs: Long = System.nanoTime()) {
        synchronized(lock) {
            if (qid != activeQueryId || snap.totalCompletionMs != null) return
            snap = snap.copy(totalCompletionMs = elapsedMs(nowNs))
            publishLocked()
        }
    }

    fun updateProgress(qid: Long, completed: Int, total: Int) {
        synchronized(lock) {
            if (qid != activeQueryId) return
            snap = snap.copy(completedProviders = completed.coerceAtLeast(0), totalProviders = total.coerceAtLeast(0))
            publishLocked()
        }
    }

    fun recordAggregation(groupingMs: Long, rankingMs: Long, parsed: Int, reused: Int, skippedOps: Int) {
        synchronized(lock) {
            snap = snap.copy(
                lastGroupingMs = groupingMs.coerceAtLeast(0L),
                totalGroupingMs = snap.totalGroupingMs + groupingMs.coerceAtLeast(0L),
                lastRankingMs = rankingMs.coerceAtLeast(0L),
                totalRankingMs = snap.totalRankingMs + rankingMs.coerceAtLeast(0L),
                parsedItemsCount = snap.parsedItemsCount + parsed.coerceAtLeast(0),
                reusedParsedCount = snap.reusedParsedCount + reused.coerceAtLeast(0),
                skippedProviderOps = snap.skippedProviderOps + skippedOps.coerceAtLeast(0),
            )
            publishLocked()
        }
    }

    fun recordCacheHit(stale: Boolean) {
        synchronized(lock) {
            snap = if (stale) snap.copy(staleHits = snap.staleHits + 1L)
            else snap.copy(cacheHits = snap.cacheHits + 1L)
            publishLocked()
        }
    }

    fun recordCacheMiss() {
        synchronized(lock) {
            snap = snap.copy(cacheMisses = snap.cacheMisses + 1L)
            publishLocked()
        }
    }

    fun recordDetailsLoad(durationMs: Long, cacheHit: Boolean) {
        synchronized(lock) {
            snap = snap.copy(
                detailsLoadMs = durationMs.coerceAtLeast(0L),
                detailsCacheHit = cacheHit,
            )
            publishLocked()
        }
    }

    fun recordFallbackDuration(durationMs: Long) {
        synchronized(lock) {
            snap = snap.copy(lastFallbackDurationMs = durationMs.coerceAtLeast(0L))
            publishLocked()
        }
    }

    fun reset() {
        synchronized(lock) {
            activeQueryId = 0L
            activeQueryStartNs = 0L
            providerDurations.clear()
            snap = Snapshot()
            publishLocked()
        }
    }

    private fun elapsedMs(nowNs: Long): Long =
        ((nowNs - activeQueryStartNs).coerceAtLeast(0L)) / 1_000_000L

    private fun publishLocked() {
        _snapshot.value = snap
    }
}
