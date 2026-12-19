/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.util.Log
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Lightweight performance instrumentation for CINOVA Web Server operations
 * (Home loading, link extraction, stream resolution, and media proxy).
 */
object WebPerfMonitor {
    private const val TAG = "CinovaWebPerf"
    private const val MAX_RECORDS = 100

    data class Metric(
        val stage: String,
        val durationMs: Long,
        val detail: String = "",
        val atMs: Long = System.currentTimeMillis(),
    )

    private val records = ConcurrentLinkedDeque<Metric>()

    inline fun <T> measure(stage: String, detail: String = "", block: () -> T): T {
        val start = System.nanoTime()
        return try {
            block()
        } finally {
            val ms = (System.nanoTime() - start) / 1_000_000L
            record(stage, ms, detail)
        }
    }

    fun record(stage: String, durationMs: Long, detail: String = "") {
        records.addLast(Metric(stage, durationMs, detail))
        while (records.size > MAX_RECORDS) {
            records.pollFirst()
        }
        if (durationMs >= 100L) {
            runCatching { Log.d(TAG, "$stage took ${durationMs}ms ${if (detail.isNotEmpty()) "($detail)" else ""}") }
        }
    }

    fun recent(): List<Metric> = records.toList()

    fun clear() = records.clear()
}
