/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.player.HeatGuard
import java.net.URI

/**
 * Dynamic, fair provider scheduler for CINOVA NEXUS.
 *
 * Orders providers into five explicit priority tiers:
 *  1. User-pinned and healthy
 *  2. Fast and reliable
 *  3. Other healthy
 *  4. Unknown (never measured)
 *  5. Slow or temporarily quarantined (still fairly scheduled; never permanently excluded)
 *
 * Also tracks per-host concurrency so multiple extensions sharing one domain cannot saturate it,
 * and caps simultaneous slow/quarantined slots so they can never starve fast providers.
 */
object ProviderScheduler {
    enum class Tier(val rank: Int) {
        PINNED_HEALTHY(0),
        FAST_RELIABLE(1),
        HEALTHY(2),
        UNKNOWN(3),
        SLOW_OR_QUARANTINED(4),
    }

    data class ScheduledProvider(
        val api: MainAPI,
        val tier: Tier,
        val host: String,
        val priorityScore: Double,
    )

    data class ConcurrencyBudget(
        val totalSlots: Int,
        val maxSlowSlots: Int,
        val maxPerHost: Int,
    )

    /**
     * Adaptive execution budget for explicit foreground search.
     * Keeps active user search responsive on low battery / Power Saver (min 4 slots)
     * while background feeds remain throttled by [HeatGuard].
     */
    fun budget(level: HeatGuard.Level = HeatGuard.level.value): ConcurrencyBudget = when (level) {
        HeatGuard.Level.COOL -> ConcurrencyBudget(totalSlots = 6, maxSlowSlots = 2, maxPerHost = 2)
        HeatGuard.Level.WARM -> ConcurrencyBudget(totalSlots = 5, maxSlowSlots = 1, maxPerHost = 2)
        HeatGuard.Level.HOT -> ConcurrencyBudget(totalSlots = 4, maxSlowSlots = 1, maxPerHost = 1)
    }

    /** Extracts a normalized host key for per-host concurrency capping. */
    fun hostOf(api: MainAPI): String {
        val raw = runCatching { api.mainUrl }.getOrDefault("").trim()
        if (raw.isBlank()) return api.name.lowercase()
        val parsed = runCatching { URI(raw).host }.getOrNull()
        return parsed?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: api.name.lowercase()
    }

    /** Computes tier & priority score for a single provider (pure). */
    fun classify(
        name: String,
        isPinned: Boolean,
        metrics: ProviderPerformanceTracker.Metrics?,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Tier, Double> {
        val quarantined = metrics?.isQuarantined(nowMs) == true
        val reliability = metrics?.reliabilityScore(nowMs) ?: 0.55
        val effectiveMs = (metrics?.recentMs?.takeIf { it > 0L } ?: metrics?.avgMs?.takeIf { it > 0L } ?: 4_000L)
        val speedScore = (1.0 - (effectiveMs.coerceIn(0L, 25_000L).toDouble() / 25_000.0)).coerceIn(0.0, 1.0)
        val score = (reliability * 0.6) + (speedScore * 0.4) + (if (isPinned && !quarantined) 1.0 else 0.0)

        val tier = when {
            quarantined -> Tier.SLOW_OR_QUARANTINED
            isPinned -> Tier.PINNED_HEALTHY
            metrics == null || metrics.totalAttempts == 0L -> Tier.UNKNOWN
            effectiveMs <= ProviderPerformanceTracker.FAST_MS && metrics.successRate >= 0.75 -> Tier.FAST_RELIABLE
            effectiveMs > ProviderPerformanceTracker.SLOW_MS -> Tier.SLOW_OR_QUARANTINED
            else -> Tier.HEALTHY
        }
        return tier to score
    }

    /** Produces a deterministic, fair, priority-ordered schedule covering ALL eligible providers. */
    fun schedule(
        apis: List<MainAPI>,
        pinnedNames: List<String>,
        metricsLookup: (String) -> ProviderPerformanceTracker.Metrics? = ProviderPerformanceTracker::get,
        nowMs: Long = System.currentTimeMillis(),
    ): List<ScheduledProvider> {
        val pinIndex = pinnedNames.withIndex().associate { it.value to it.index }
        return apis.withIndex()
            .map { (idx, api) ->
                val isPinned = api.name in pinIndex
                val (tier, score) = classify(api.name, isPinned, metricsLookup(api.name), nowMs)
                Triple(
                    idx,
                    pinIndex[api.name] ?: Int.MAX_VALUE,
                    ScheduledProvider(api = api, tier = tier, host = hostOf(api), priorityScore = score),
                )
            }
            .sortedWith(
                compareBy<Triple<Int, Int, ScheduledProvider>>(
                    { it.third.tier.rank },
                    { it.second },
                    { -it.third.priorityScore },
                    { it.first },
                ),
            )
            .map { it.third }
    }

    /**
     * Thread-safe fair slot picker: selects the next runnable provider from [pending] respecting
     * total slots, reserved fast-lane capacity (`maxSlowSlots`), and per-host concurrency (`maxPerHost`).
     * Never permanently skips any provider — when only slow/quarantined providers remain, they run fairly.
     */
    fun pickNextIndex(
        pending: List<ScheduledProvider>,
        runningSlow: Int,
        runningByHost: Map<String, Int>,
        budget: ConcurrencyBudget,
    ): Int {
        if (pending.isEmpty()) return -1
        val hasFastPending = pending.any { it.tier != Tier.SLOW_OR_QUARANTINED }
        for (i in pending.indices) {
            val cand = pending[i]
            val isSlow = cand.tier == Tier.SLOW_OR_QUARANTINED
            if (isSlow && hasFastPending && runningSlow >= budget.maxSlowSlots) continue
            val hostCount = runningByHost[cand.host] ?: 0
            if (hostCount >= budget.maxPerHost) continue
            return i
        }
        // Fairness fallback: if every remaining provider is temporarily blocked only by host cap,
        // return -1 so caller waits for an in-flight request to finish.
        return -1
    }
}
