/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom

/**
 * Persisted configuration for the Android-hosted local CINOVA Web Server.
 */
object WebServerSettings {
    private const val PREFS_NAME = "cinova_web_server"
    private const val KEY_PORT = "port"
    private const val KEY_AUTO_FALLBACK_PORT = "auto_fallback_port"
    private const val KEY_REQUIRE_PIN = "require_pin"
    private const val KEY_PIN = "pin"
    private const val KEY_SESSION_TTL_MIN = "session_ttl_min"
    private const val KEY_ALLOW_LOCAL_LIBRARY = "allow_local_library"
    private const val KEY_ENABLED_DESIRED = "enabled_desired"

    const val DEFAULT_PORT = 8080
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val DEFAULT_SESSION_TTL_MIN = 480

    private val random = SecureRandom()
    @Volatile private var initialized = false

    private val _port = MutableStateFlow(DEFAULT_PORT)
    val port: StateFlow<Int> = _port.asStateFlow()

    private val _autoFallbackPort = MutableStateFlow(true)
    val autoFallbackPort: StateFlow<Boolean> = _autoFallbackPort.asStateFlow()

    private val _requirePin = MutableStateFlow(true)
    val requirePin: StateFlow<Boolean> = _requirePin.asStateFlow()

    private val _pin = MutableStateFlow("000000")
    val pin: StateFlow<String> = _pin.asStateFlow()

    private val _sessionTtlMinutes = MutableStateFlow(DEFAULT_SESSION_TTL_MIN)
    val sessionTtlMinutes: StateFlow<Int> = _sessionTtlMinutes.asStateFlow()

    private val _allowLocalLibrary = MutableStateFlow(true)
    val allowLocalLibrary: StateFlow<Boolean> = _allowLocalLibrary.asStateFlow()

    private val _desiredRunning = MutableStateFlow(false)
    val desiredRunning: StateFlow<Boolean> = _desiredRunning.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _port.value = prefs.getInt(KEY_PORT, DEFAULT_PORT).coerceIn(MIN_PORT, MAX_PORT)
            _autoFallbackPort.value = prefs.getBoolean(KEY_AUTO_FALLBACK_PORT, true)
            _requirePin.value = prefs.getBoolean(KEY_REQUIRE_PIN, true)
            val savedPin = prefs.getString(KEY_PIN, null)?.takeIf { it.length == 6 && it.all(Char::isDigit) }
            _pin.value = savedPin ?: generatePin().also { generated ->
                prefs.edit().putString(KEY_PIN, generated).apply()
            }
            _sessionTtlMinutes.value = prefs.getInt(KEY_SESSION_TTL_MIN, DEFAULT_SESSION_TTL_MIN).coerceIn(15, 10080)
            _allowLocalLibrary.value = prefs.getBoolean(KEY_ALLOW_LOCAL_LIBRARY, true)
            _desiredRunning.value = prefs.getBoolean(KEY_ENABLED_DESIRED, false)
            initialized = true
        }
    }

    fun setPort(context: Context, port: Int) {
        init(context)
        val clamped = port.coerceIn(MIN_PORT, MAX_PORT)
        _port.value = clamped
        prefs(context).edit().putInt(KEY_PORT, clamped).apply()
    }

    fun setAutoFallbackPort(context: Context, enabled: Boolean) {
        init(context)
        _autoFallbackPort.value = enabled
        prefs(context).edit().putBoolean(KEY_AUTO_FALLBACK_PORT, enabled).apply()
    }

    fun setRequirePin(context: Context, required: Boolean) {
        init(context)
        _requirePin.value = required
        prefs(context).edit().putBoolean(KEY_REQUIRE_PIN, required).apply()
    }

    fun regeneratePin(context: Context): String {
        init(context)
        val next = generatePin()
        _pin.value = next
        prefs(context).edit().putString(KEY_PIN, next).apply()
        return next
    }

    fun setSessionTtlMinutes(context: Context, minutes: Int) {
        init(context)
        val clamped = minutes.coerceIn(15, 10080)
        _sessionTtlMinutes.value = clamped
        prefs(context).edit().putInt(KEY_SESSION_TTL_MIN, clamped).apply()
    }

    fun setAllowLocalLibrary(context: Context, allow: Boolean) {
        init(context)
        _allowLocalLibrary.value = allow
        prefs(context).edit().putBoolean(KEY_ALLOW_LOCAL_LIBRARY, allow).apply()
    }

    fun setDesiredRunning(context: Context, desired: Boolean) {
        init(context)
        _desiredRunning.value = desired
        prefs(context).edit().putBoolean(KEY_ENABLED_DESIRED, desired).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun generatePin(): String {
        val n = random.nextInt(1_000_000)
        return "%06d".format(n)
    }
}
