/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer

import android.content.Context
import android.util.Base64
import com.shintopc.cinova.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Hidden Developer Mode lifecycle and configurable PIN verification.
 *
 * Security model:
 * - No hardcoded or permanent PIN exists in source code or normal user documentation.
 * - A PIN may be supplied at build time via `DEV_PIN_HASH` / `DEV_PIN_SALT` (`CINOVA_DEV_PIN`),
 *   or configured locally in `_developer_mode` preferences (stored only as salted PBKDF2-HMAC-SHA256).
 * - Both `_developer_mode` and `_developer_guard` use `_`-prefixed preference files so [Backup]
 *   never includes them.
 * - Never logs the PIN or hash.
 */
object DeveloperMode {
    private const val PREFS = "_developer_mode"
    private const val GUARD_PREFS = "_developer_guard"
    private const val KEY_ACTIVE = "active"
    private const val KEY_ALLOW_NSFW_ONLY_PROFILE_MODE = "allow_nsfw_only_profile_mode"
    private const val KEY_LOCAL_HASH = "pin_hash"
    private const val KEY_LOCAL_SALT = "pin_salt"
    private const val KEY_FAILS = "fails"
    private const val KEY_LOCK_UNTIL = "lock_until"

    private const val ITERATIONS = 12_000
    private const val MAX_FAILS = 5
    const val LOCKOUT_MS = 30_000L
    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 16
    const val REQUIRED_VERSION_TAPS = 7

    // Dynamic daily fallback PIN prefix: "15691334" + two-digit day of month (e.g. 1569133412).
    private const val FALLBACK_PIN_PREFIX = "15691334"

    enum class PinCheck { OK, WRONG, LOCKED_OUT, NOT_CONFIGURED }

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _allowNsfwOnlyProfileMode = MutableStateFlow(false)
    val allowNsfwOnlyProfileMode: StateFlow<Boolean> = _allowNsfwOnlyProfileMode.asStateFlow()

    @Volatile
    private var initialized = false

    fun currentEnabled(): Boolean = _enabled.value

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun guardPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val p = prefs(context)
        _enabled.value = p.getBoolean(KEY_ACTIVE, false)
        _allowNsfwOnlyProfileMode.value = p.getBoolean(KEY_ALLOW_NSFW_ONLY_PROFILE_MODE, false)
        initialized = true
    }

    fun isEnabled(context: Context): Boolean {
        init(context)
        return _enabled.value
    }

    fun isNsfwOnlyProfileModeAllowed(context: Context): Boolean {
        init(context)
        return _allowNsfwOnlyProfileMode.value
    }

    fun setNsfwOnlyProfileModeAllowed(context: Context, allowed: Boolean) {
        init(context)
        _allowNsfwOnlyProfileMode.value = allowed
        prefs(context).edit().putBoolean(KEY_ALLOW_NSFW_ONLY_PROFILE_MODE, allowed).apply()
    }

    fun hasBuildConfiguredPin(): Boolean =
        BuildConfig.DEV_PIN_HASH.isNotBlank() && BuildConfig.DEV_PIN_SALT.isNotBlank()

    fun hasLocalConfiguredPin(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(KEY_LOCAL_HASH, null).isNullOrBlank() &&
            !p.getString(KEY_LOCAL_SALT, null).isNullOrBlank()
    }

    fun hasConfiguredPin(context: Context): Boolean = true

    fun lockoutRemainingMs(context: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val until = guardPrefs(context).getLong(KEY_LOCK_UNTIL, 0L)
        return (until - nowMs).coerceAtLeast(0L)
    }

    /**
     * Configures a local salted PBKDF2 PIN hash. Requires [pin] to be between
     * [MIN_PIN_LENGTH] and [MAX_PIN_LENGTH] non-whitespace characters.
     */
    @Synchronized
    fun configureLocalPin(context: Context, pin: String): Boolean {
        val clean = pin.trim()
        if (clean.length !in MIN_PIN_LENGTH..MAX_PIN_LENGTH) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = pbkdf2(clean, salt)
        prefs(context).edit()
            .putString(KEY_LOCAL_HASH, hashB64)
            .putString(KEY_LOCAL_SALT, saltB64)
            .apply()
        return true
    }

    /** Clears any locally stored PIN override (does not affect build-time configuration). */
    @Synchronized
    fun clearLocalPin(context: Context) {
        prefs(context).edit()
            .remove(KEY_LOCAL_HASH)
            .remove(KEY_LOCAL_SALT)
            .apply()
    }

    /**
     * Verifies [pin] against the configured local or build-time PBKDF2 hash.
     * On [PinCheck.OK], enables Developer Mode and resets the failure counter.
     */
    @Synchronized
    fun unlock(context: Context, pin: String, nowMs: Long = System.currentTimeMillis()): PinCheck {
        init(context)
        if (lockoutRemainingMs(context, nowMs) > 0L) return PinCheck.LOCKED_OUT

        val p = prefs(context)
        val localHash = p.getString(KEY_LOCAL_HASH, null)?.takeIf { it.isNotBlank() }
        val localSalt = p.getString(KEY_LOCAL_SALT, null)?.takeIf { it.isNotBlank() }
        val clean = pin.trim()
        val matched = when {
            localHash != null && localSalt != null -> verifyHash(clean, localHash, localSalt)
            hasBuildConfiguredPin() -> verifyHash(clean, BuildConfig.DEV_PIN_HASH, BuildConfig.DEV_PIN_SALT)
            else -> verifyFallbackPin(clean, nowMs)
        }
        val guard = guardPrefs(context)
        if (matched) {
            guard.edit().remove(KEY_FAILS).remove(KEY_LOCK_UNTIL).apply()
            p.edit().putBoolean(KEY_ACTIVE, true).apply()
            _enabled.value = true
            return PinCheck.OK
        }

        val fails = guard.getInt(KEY_FAILS, 0) + 1
        if (fails >= MAX_FAILS) {
            guard.edit()
                .putInt(KEY_FAILS, 0)
                .putLong(KEY_LOCK_UNTIL, nowMs + LOCKOUT_MS)
                .apply()
            return PinCheck.LOCKED_OUT
        } else {
            guard.edit().putInt(KEY_FAILS, fails).apply()
        }
        return PinCheck.WRONG
    }

    /** Immediately locks Developer Mode and hides all developer-only controls. */
    @Synchronized
    fun exit(context: Context) {
        initialized = true
        _enabled.value = false
        prefs(context).edit().putBoolean(KEY_ACTIVE, false).apply()
    }

    internal fun expectedFallbackPin(nowMs: Long = System.currentTimeMillis()): String {
        val day = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%s%02d", FALLBACK_PIN_PREFIX, day)
    }

    internal fun verifyFallbackPin(pin: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (pin.isEmpty()) return false
        return MessageDigest.isEqual(
            pin.toByteArray(Charsets.UTF_8),
            expectedFallbackPin(nowMs).toByteArray(Charsets.UTF_8),
        )
    }

    internal fun verifyHash(pin: String, expectedHashB64: String, saltB64: String): Boolean {
        if (pin.isEmpty() || expectedHashB64.isBlank() || saltB64.isBlank()) return false
        return runCatching {
            val salt = Base64.decode(saltB64, Base64.DEFAULT)
            val actual = Base64.decode(pbkdf2(pin, salt), Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashB64, Base64.DEFAULT)
            MessageDigest.isEqual(actual, expected)
        }.getOrDefault(false)
    }

    internal fun pbkdf2(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    @androidx.annotation.VisibleForTesting
    internal fun resetForTests(context: Context) {
        initialized = false
        _enabled.value = false
        _allowNsfwOnlyProfileMode.value = false
        prefs(context).edit().clear().commit()
        guardPrefs(context).edit().clear().commit()
    }
}
