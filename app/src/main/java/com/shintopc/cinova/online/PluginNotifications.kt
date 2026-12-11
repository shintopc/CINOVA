package com.shintopc.cinova.online

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Collects non-critical plugin/extension toast messages into a compact, collapsed-by-default
 * notification tray instead of interrupting playback or browsing with repeated popups.
 * Critical errors, security warnings, and playback failures bypass this tray and surface immediately.
 */
object PluginNotifications {
    private const val MAX_ENTRIES = 25

    data class Entry(
        val id: Long,
        val text: String,
        val timestampMs: Long = System.currentTimeMillis(),
    )

    private val seq = AtomicLong()
    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _expanded = MutableStateFlow(false)
    val expanded: StateFlow<Boolean> = _expanded.asStateFlow()

    private val criticalTerms = listOf(
        "error",
        "failed",
        "failure",
        "warning",
        "security",
        "ssl",
        "certificate",
        "blocked",
        "denied",
        "403",
        "404",
        "500",
        "502",
        "503",
        "timeout",
        "timed out",
        "unauthorized",
        "captcha",
        "login",
        "sign in",
        "playback",
        "cannot play",
        "can't play",
        "corrupt",
    )

    fun isCritical(message: String): Boolean {
        val lower = message.lowercase()
        return criticalTerms.any { it in lower }
    }

    @Synchronized
    fun record(text: String, nowMs: Long = System.currentTimeMillis()) {
        if (ExtensionPopups.mode.value == ExtensionPopups.Mode.BLOCK_ALL) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        val current = _entries.value
        if (current.firstOrNull()?.text == clean) return
        _entries.value = (listOf(Entry(seq.incrementAndGet(), clean.take(240), nowMs)) + current)
            .take(MAX_ENTRIES)
    }

    fun setExpanded(value: Boolean) {
        _expanded.value = value
    }

    fun toggleExpanded() {
        _expanded.value = !_expanded.value
    }

    @Synchronized
    fun clear() {
        _entries.value = emptyList()
        _expanded.value = false
    }

    @Synchronized
    fun resetForTests() {
        _entries.value = emptyList()
        _expanded.value = false
    }
}
