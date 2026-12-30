/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online.nexus

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Rich, non-blocking per-provider performance tracker for CINOVA NEXUS.
 *
 * Tracks average response time (EMA), recent rolling response time, success/failure/timeout rates,
 * consecutive failures, and temporary quarantine status — with dirty-flag debounced persistence
 * on `Dispatchers.IO` so provider answers never trigger synchronous JSON rewrites.
 */
object ProviderPerformanceTracker {
    const val QUARANTINE_FAILS = 3
    const val QUARANTINE_COOLDOWN_MS = 5 * 60_000L
    const val FAST_MS = 2_500L
    const val SLOW_MS = 6_000L
    const val MIN_ADAPTIVE_TIMEOUT_MS = 5_000L
    const val MAX_ADAPTIVE_TIMEOUT_MS = 25_000L

    private const val PREFS = "nexus_provider_perf"
    private const val KEY = "metrics"
    private const val MAX_SAVED = 200
    private const val SAVE_DEBOUNCE_MS = 3_000L
    private const val RECENT_WINDOW = 5

    data class Metrics(
        val avgMs: Long = 0L,
        val recentSamples: List<Long> = emptyList(),
        val successes: Long = 0L,
        val failures: Long = 0L,
        val timeouts: Long = 0L,
        val consecutiveFails: Int = 0,
        val lastFailAtMs: Long = 0L,
        val lastSuccessAtMs: Long = 0L,
        val lastResultCount: Int = 0,
    ) {
        val totalAttempts: Long get() = successes + failures
        val recentMs: Long get() = if (recentSamples.isEmpty()) avgMs else recentSamples.sum() / recentSamples.size
        val successRate: Double get() = if (totalAttempts == 0L) 0.5 else successes.toDouble() / totalAttempts.toDouble()
        val failureRate: Double get() = if (totalAttempts == 0L) 0.0 else failures.toDouble() / totalAttempts.toDouble()
        val timeoutRate: Double get() = if (totalAttempts == 0L) 0.0 else timeouts.toDouble() / totalAttempts.toDouble()

        fun isQuarantined(nowMs: Long = System.currentTimeMillis()): Boolean =
            consecutiveFails >= QUARANTINE_FAILS && (nowMs - lastFailAtMs) < QUARANTINE_COOLDOWN_MS

        /** Composite reliability score in [0.0, 1.0]. */
        fun reliabilityScore(nowMs: Long = System.currentTimeMillis()): Double {
            if (totalAttempts == 0L) return 0.55
            val penalty = if (isQuarantined(nowMs)) 0.45 else 0.0
            val timeoutPenalty = timeoutRate * 0.2
            return (successRate - penalty - timeoutPenalty).coerceIn(0.0, 1.0)
        }

        /** Adaptive search timeout: tighter on live search for known-fast or quarantined providers, full on Retry/unknown. */
        fun effectiveTimeoutMs(retry: Boolean, maxMs: Long = MAX_ADAPTIVE_TIMEOUT_MS, nowMs: Long = System.currentTimeMillis()): Long = when {
            retry || totalAttempts == 0L -> maxMs
            isQuarantined(nowMs) -> MIN_ADAPTIVE_TIMEOUT_MS
            recentMs > 0L -> (recentMs * 4L).coerceIn(MIN_ADAPTIVE_TIMEOUT_MS, maxMs)
            avgMs > 0L -> (avgMs * 4L).coerceIn(MIN_ADAPTIVE_TIMEOUT_MS, maxMs)
            else -> maxMs
        }
    }

    private val metrics = ConcurrentHashMap<String, Metrics>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dirty = AtomicBoolean(false)
    private val initLock = Any()
    @Volatile private var initialized = false
    @Volatile private var saveJob: Job? = null
    @Volatile private var ctx: Context? = null

    fun init(context: Context) {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return
            val appCtx = context.applicationContext
            runCatching {
                val raw = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.getString(KEY, null)
                if (raw != null) {
                    val root = JSONObject(raw)
                    for (name in root.keys()) {
                        val arr = root.optJSONArray(name) ?: continue
                        val samples = ArrayList<Long>()
                        arr.optJSONArray(8)?.let { sa ->
                            for (i in 0 until sa.length()) samples.add(sa.optLong(i))
                        }
                        metrics.putIfAbsent(
                            name,
                            Metrics(
                                avgMs = arr.optLong(0),
                                recentSamples = samples,
                                successes = arr.optLong(1),
                                failures = arr.optLong(2),
                                timeouts = arr.optLong(3),
                                consecutiveFails = arr.optInt(4),
                                lastFailAtMs = arr.optLong(5),
                                lastSuccessAtMs = arr.optLong(6),
                                lastResultCount = arr.optInt(7),
                            ),
                        )
                    }
                }
            }
            ctx = appCtx
            initialized = true
        }
    }

    fun get(provider: String): Metrics? = metrics[provider]

    fun record(
        provider: String,
        durationMs: Long,
        ok: Boolean,
        timedOut: Boolean = false,
        resultCount: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        metrics.compute(provider) { _, prev -> next(prev, durationMs, ok, timedOut, resultCount, nowMs) }
        scheduleSave()
    }

    /** Pure state transition (unit-tested). */
    fun next(
        prev: Metrics?,
        durationMs: Long,
        ok: Boolean,
        timedOut: Boolean,
        resultCount: Int,
        nowMs: Long,
    ): Metrics {
        val base = prev ?: Metrics()
        val clamped = durationMs.coerceIn(0L, 120_000L)
        return if (ok) {
            val newAvg = if (base.avgMs <= 0L) clamped else (base.avgMs * 7L + clamped * 3L) / 10L
            val samples = (base.recentSamples + clamped).takeLast(RECENT_WINDOW)
            base.copy(
                avgMs = newAvg,
                recentSamples = samples,
                successes = base.successes + 1L,
                consecutiveFails = 0,
                lastSuccessAtMs = nowMs,
                lastResultCount = resultCount,
            )
        } else {
            val samples = if (timedOut) (base.recentSamples + clamped).takeLast(RECENT_WINDOW) else base.recentSamples
            base.copy(
                recentSamples = samples,
                failures = base.failures + 1L,
                timeouts = base.timeouts + (if (timedOut) 1L else 0L),
                consecutiveFails = base.consecutiveFails + 1,
                lastFailAtMs = nowMs,
            )
        }
    }

    private fun scheduleSave() {
        if (ctx == null) return
        dirty.set(true)
        if (saveJob?.isActive == true) return
        saveJob = ioScope.launch {
            delay(SAVE_DEBOUNCE_MS)
            flushNow()
        }
    }

    /** Flushes pending dirty metrics immediately (safe from lifecycle hooks / IO). */
    fun flushNow() {
        val c = ctx ?: return
        if (!dirty.compareAndSet(true, false)) return
        runCatching {
            val root = JSONObject()
            metrics.entries
                .sortedByDescending { maxOf(it.value.lastSuccessAtMs, it.value.lastFailAtMs) }
                .take(MAX_SAVED)
                .forEach { (name, m) ->
                    val samplesArr = JSONArray().apply { m.recentSamples.forEach { put(it) } }
                    val arr = JSONArray()
                        .put(m.avgMs)
                        .put(m.successes)
                        .put(m.failures)
                        .put(m.timeouts)
                        .put(m.consecutiveFails)
                        .put(m.lastFailAtMs)
                        .put(m.lastSuccessAtMs)
                        .put(m.lastResultCount)
                        .put(samplesArr)
                    root.put(name, arr)
                }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, root.toString()).apply()
        }.onFailure { dirty.set(true) }
    }

    internal fun resetForTest() {
        synchronized(initLock) {
            saveJob?.cancel()
            saveJob = null
            dirty.set(false)
            metrics.clear()
            ctx = null
            initialized = false
        }
    }
}
