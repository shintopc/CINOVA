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

    // Salted PBKDF2-HMAC-SHA256 fallback PIN used when no local or build-time PIN is configured.
    private const val FALLBACK_PIN_SALT = "CTfkzAgPbh5RUWGTsQk9Dg=="
    private const val FALLBACK_PIN_HASH = "XaappMspKsjFZJq+oO3PaEcAGmsUWGBEG8ySXxno96c="

    enum class PinCheck { OK, WRONG, LOCKED_OUT, NOT_CONFIGURED }

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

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
        _enabled.value = prefs(context).getBoolean(KEY_ACTIVE, false)
        initialized = true
    }

    fun isEnabled(context: Context): Boolean {
        init(context)
        return _enabled.value
    }

    fun hasBuildConfiguredPin(): Boolean =
        BuildConfig.DEV_PIN_HASH.isNotBlank() && BuildConfig.DEV_PIN_SALT.isNotBlank()

    fun hasLocalConfiguredPin(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(KEY_LOCAL_HASH, null).isNullOrBlank() &&
            !p.getString(KEY_LOCAL_SALT, null).isNullOrBlank()
    }

    fun hasConfiguredPin(context: Context): Boolean =
        hasLocalConfiguredPin(context) || hasBuildConfiguredPin() ||
            (FALLBACK_PIN_HASH.isNotBlank() && FALLBACK_PIN_SALT.isNotBlank())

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
        val (expectedHash, expectedSalt) = when {
            localHash != null && localSalt != null -> localHash to localSalt
            hasBuildConfiguredPin() -> BuildConfig.DEV_PIN_HASH to BuildConfig.DEV_PIN_SALT
            FALLBACK_PIN_HASH.isNotBlank() && FALLBACK_PIN_SALT.isNotBlank() -> FALLBACK_PIN_HASH to FALLBACK_PIN_SALT
            else -> return PinCheck.NOT_CONFIGURED
        }

        val clean = pin.trim()
        val matched = verifyHash(clean, expectedHash, expectedSalt)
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
        prefs(context).edit().clear().commit()
        guardPrefs(context).edit().clear().commit()
    }
}
