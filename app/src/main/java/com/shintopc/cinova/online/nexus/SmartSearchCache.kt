/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import com.shintopc.cinova.online.OnlineItem
import java.util.LinkedHashMap

/**
 * Bounded, query-normalized search result cache with stale-while-revalidate support
 * and provider-level invalidation. Eliminates unnecessary disk reads on cache misses.
 */
object SmartSearchCache {
    const val DEFAULT_FRESH_TTL_MS = 10 * 60_000L
    const val DEFAULT_STALE_TTL_MS = 60 * 60_000L
    private const val MAX_ENTRIES = 512

    enum class Status { FRESH, STALE, MISS }

    data class Entry(
        val provider: String,
        val normalizedQuery: String,
        val items: List<OnlineItem>,
        val storedAtMs: Long,
        val freshTtlMs: Long = DEFAULT_FRESH_TTL_MS,
        val staleTtlMs: Long = DEFAULT_STALE_TTL_MS,
    )

    data class Lookup(
        val status: Status,
        val items: List<OnlineItem> = emptyList(),
    )

    private val lock = Any()
    private val map = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    /** Normalizes a search query consistently across memory cache, disk cache, and debouncer. */
    fun normalizeQuery(raw: String): String =
        raw.trim().lowercase().replace(WHITESPACE_RX, " ")

    private val WHITESPACE_RX = Regex("""\s+""")

    private fun cacheKey(provider: String, normalizedQuery: String): String =
        "$provider|$normalizedQuery"

    fun lookup(provider: String, rawQuery: String, nowMs: Long = System.currentTimeMillis()): Lookup {
        val q = normalizeQuery(rawQuery)
        if (q.isEmpty()) return Lookup(Status.MISS)
        val key = cacheKey(provider, q)
        synchronized(lock) {
            val entry = map[key] ?: return Lookup(Status.MISS)
            val age = (nowMs - entry.storedAtMs).coerceAtLeast(0L)
            return when {
                age <= entry.freshTtlMs -> Lookup(Status.FRESH, entry.items)
                age <= entry.staleTtlMs -> Lookup(Status.STALE, entry.items)
                else -> {
                    map.remove(key)
                    Lookup(Status.MISS)
                }
            }
        }
    }

    fun put(
        provider: String,
        rawQuery: String,
        items: List<OnlineItem>,
        nowMs: Long = System.currentTimeMillis(),
        freshTtlMs: Long = DEFAULT_FRESH_TTL_MS,
        staleTtlMs: Long = DEFAULT_STALE_TTL_MS,
    ) {
        val q = normalizeQuery(rawQuery)
        if (q.isEmpty()) return
        synchronized(lock) {
            map[cacheKey(provider, q)] = Entry(
                provider = provider,
                normalizedQuery = q,
                items = items,
                storedAtMs = nowMs,
                freshTtlMs = freshTtlMs,
                staleTtlMs = staleTtlMs,
            )
        }
    }

    /** Searches all currently cached entries matching [rawQuery] (exact or prefix match) for Stage A instant results. */
    fun searchLocal(rawQuery: String, limit: Int = 60, nowMs: Long = System.currentTimeMillis()): List<OnlineItem> {
        val q = normalizeQuery(rawQuery)
        if (q.length < 2) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<OnlineItem>()
        synchronized(lock) {
            for (entry in map.values) {
                val age = (nowMs - entry.storedAtMs).coerceAtLeast(0L)
                if (age > entry.staleTtlMs) continue
                if (entry.normalizedQuery == q) {
                    for (item in entry.items) {
                        if (seen.add(item.key)) {
                            out.add(item)
                            if (out.size >= limit) return out
                        }
                    }
                } else if (q.startsWith(entry.normalizedQuery) || entry.normalizedQuery.startsWith(q)) {
                    for (item in entry.items) {
                        if (item.name.contains(q, ignoreCase = true) && seen.add(item.key)) {
                            out.add(item)
                            if (out.size >= limit) return out
                        }
                    }
                }
            }
        }
        return out
    }

    /** Invalidates every cached entry belonging to a disabled or removed provider. */
    fun invalidateProvider(provider: String) {
        synchronized(lock) {
            val iter = map.entries.iterator()
            while (iter.hasNext()) {
                if (iter.next().value.provider == provider) iter.remove()
            }
        }
    }

    fun size(): Int = synchronized(lock) { map.size }

    fun clear() {
        synchronized(lock) { map.clear() }
    }
}
