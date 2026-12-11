/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.sources.SourceHub
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Privacy-safe per-provider search diagnostics and operational health classification.
 * Never stores user queries, private URLs, tokens, or credentials.
 */
object SearchDiagnostics {
    enum class ProviderStatus(val label: String) {
        WORKING("Working"),
        SLOW("Slow"),
        TIMEOUT("Timeout"),
        FAILED("Failed"),
        DISABLED("Disabled"),
        NOT_INSTALLED("Not installed"),
        INCOMPATIBLE("Incompatible"),
        NOT_TESTED("Not tested"),
    }

    data class Entry(
        val provider: String,
        val ecosystem: String,
        val startedAtMs: Long,
        val completedAtMs: Long,
        val durationMs: Long,
        val resultCount: Int,
        val timedOut: Boolean,
        val error: String?,
        val cacheHit: Boolean,
        val cancelled: Boolean,
    )

    private const val MAX_PROVIDERS = 150
    private const val SLOW_THRESHOLD_MS = 6_000L

    private val latest = ConcurrentHashMap<String, Entry>()
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    fun record(
        api: MainAPI,
        startedAtMs: Long,
        completedAtMs: Long = System.currentTimeMillis(),
        resultCount: Int = 0,
        timedOut: Boolean = false,
        error: String? = null,
        cacheHit: Boolean = false,
        cancelled: Boolean = false,
    ) {
        val eco = SourceHub.ecosystemOf(api).label
        recordRaw(
            Entry(
                provider = api.name,
                ecosystem = eco,
                startedAtMs = startedAtMs,
                completedAtMs = completedAtMs,
                durationMs = (completedAtMs - startedAtMs).coerceAtLeast(0L),
                resultCount = resultCount,
                timedOut = timedOut,
                error = error?.take(120),
                cacheHit = cacheHit,
                cancelled = cancelled,
            ),
        )
    }

    internal fun recordRaw(entry: Entry) {
        if (latest.size >= MAX_PROVIDERS && !latest.containsKey(entry.provider)) {
            latest.keys.firstOrNull()?.let { latest.remove(it) }
        }
        latest[entry.provider] = entry
        _entries.value = latest.values.sortedByDescending { it.completedAtMs }
    }

    fun statusOf(
        provider: String,
        enabled: Boolean = true,
        installed: Boolean = true,
        incompatible: Boolean = false,
        speedStat: ExtensionSpeed.Stat? = ExtensionSpeed.stat("search|$provider"),
    ): ProviderStatus {
        if (!installed) return ProviderStatus.NOT_INSTALLED
        if (incompatible) return ProviderStatus.INCOMPATIBLE
        if (!enabled) return ProviderStatus.DISABLED
        val last = latest[provider]
        if (last != null) {
            if (last.timedOut) return ProviderStatus.TIMEOUT
            if (last.error != null) return ProviderStatus.FAILED
            if (last.durationMs >= SLOW_THRESHOLD_MS) return ProviderStatus.SLOW
            return ProviderStatus.WORKING
        }
        if (speedStat != null) {
            if (ExtensionSpeed.quarantined(speedStat)) return ProviderStatus.FAILED
            if (speedStat.avgMs >= SLOW_THRESHOLD_MS) return ProviderStatus.SLOW
            if (speedStat.avgMs > 0) return ProviderStatus.WORKING
        }
        return ProviderStatus.NOT_TESTED
    }

    fun clear() {
        latest.clear()
        _entries.value = emptyList()
    }
}
