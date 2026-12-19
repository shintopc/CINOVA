/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages PIN / QR-pairing authentication, session tokens, expiration, rate limiting,
 * and restricted CORS validation for the local CINOVA Web Server.
 */
object WebAuthManager {
    private const val MAX_FAILED_ATTEMPTS = 5
    private const val LOCKOUT_MS = 60_000L
    private const val MAX_SESSIONS = 32

    data class Session(
        val token: String,
        val clientIp: String,
        val userAgent: String,
        val createdAt: Long,
        val expiresAt: Long,
        @Volatile var lastSeenAt: Long,
    )

    private data class FailureRecord(
        val count: Int,
        val lockoutUntil: Long,
    )

    sealed interface AuthResult {
        data class Success(val session: Session) : AuthResult
        data class LockedOut(val retryAfterSec: Int) : AuthResult
        data object InvalidCredentials : AuthResult
    }

    private val random = SecureRandom()
    private val sessions = ConcurrentHashMap<String, Session>()
    private val failures = ConcurrentHashMap<String, FailureRecord>()

    private val _pairingCode = MutableStateFlow(generateRandomHex(12))
    val pairingCode: StateFlow<String> = _pairingCode.asStateFlow()

    private val _activeSessions = MutableStateFlow<List<Session>>(emptyList())
    val activeSessions: StateFlow<List<Session>> = _activeSessions.asStateFlow()

    fun rotatePairingCode(): String {
        val next = generateRandomHex(12)
        _pairingCode.value = next
        return next
    }

    fun authenticateWithPin(
        pinAttempt: String,
        expectedPin: String,
        requirePin: Boolean,
        clientIp: String,
        userAgent: String,
        ttlMinutes: Int,
        now: Long = System.currentTimeMillis(),
    ): AuthResult {
        if (!requirePin) {
            return AuthResult.Success(issueSession(clientIp, userAgent, ttlMinutes, now))
        }
        val lock = failures[clientIp]
        if (lock != null && lock.lockoutUntil > now) {
            val sec = ((lock.lockoutUntil - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            return AuthResult.LockedOut(sec)
        }
        val ok = pinAttempt.length == expectedPin.length &&
            MessageDigest.isEqual(pinAttempt.toByteArray(Charsets.UTF_8), expectedPin.toByteArray(Charsets.UTF_8))
        if (!ok) {
            val prevCount = if (lock != null && lock.lockoutUntil <= now && lock.count >= MAX_FAILED_ATTEMPTS) 0 else (lock?.count ?: 0)
            val nextCount = prevCount + 1
            val lockoutUntil = if (nextCount >= MAX_FAILED_ATTEMPTS) now + LOCKOUT_MS else 0L
            failures[clientIp] = FailureRecord(nextCount, lockoutUntil)
            return if (lockoutUntil > now) {
                AuthResult.LockedOut((LOCKOUT_MS / 1000L).toInt())
            } else {
                AuthResult.InvalidCredentials
            }
        }
        failures.remove(clientIp)
        return AuthResult.Success(issueSession(clientIp, userAgent, ttlMinutes, now))
    }

    fun authenticateWithPairCode(
        codeAttempt: String,
        clientIp: String,
        userAgent: String,
        ttlMinutes: Int,
        now: Long = System.currentTimeMillis(),
    ): AuthResult {
        val lock = failures[clientIp]
        if (lock != null && lock.lockoutUntil > now) {
            val sec = ((lock.lockoutUntil - now + 999L) / 1000L).toInt().coerceAtLeast(1)
            return AuthResult.LockedOut(sec)
        }
        val expected = _pairingCode.value
        val ok = codeAttempt.isNotBlank() &&
            codeAttempt.length == expected.length &&
            MessageDigest.isEqual(codeAttempt.toByteArray(Charsets.UTF_8), expected.toByteArray(Charsets.UTF_8))
        if (!ok) {
            val nextCount = (lock?.count ?: 0) + 1
            val lockoutUntil = if (nextCount >= MAX_FAILED_ATTEMPTS) now + LOCKOUT_MS else 0L
            failures[clientIp] = FailureRecord(nextCount, lockoutUntil)
            return AuthResult.InvalidCredentials
        }
        failures.remove(clientIp)
        return AuthResult.Success(issueSession(clientIp, userAgent, ttlMinutes, now))
    }

    fun validateSession(token: String?, now: Long = System.currentTimeMillis()): Session? {
        if (token.isNullOrBlank()) return null
        val s = sessions[token] ?: return null
        if (s.expiresAt <= now) {
            sessions.remove(token)
            publishSessions(now)
            return null
        }
        s.lastSeenAt = now
        return s
    }

    fun revokeSession(token: String?) {
        if (token.isNullOrBlank()) return
        if (sessions.remove(token) != null) {
            publishSessions()
        }
    }

    fun invalidateAll() {
        sessions.clear()
        failures.clear()
        publishSessions()
    }

    fun pruneExpired(now: Long = System.currentTimeMillis()) {
        var changed = false
        val it = sessions.entries.iterator()
        while (it.hasNext()) {
            if (it.next().value.expiresAt <= now) {
                it.remove()
                changed = true
            }
        }
        if (changed) publishSessions(now)
    }

    /**
     * Restricted CORS policy: permits only same-origin LAN requests matching the active server host/port.
     */
    fun isAllowedOrigin(
        origin: String?,
        serverHost: String?,
        serverPort: Int,
        alternateHosts: List<String> = emptyList(),
    ): Boolean {
        if (origin.isNullOrBlank()) return true // Same-origin / non-CORS browser navigation or curl
        if (serverHost.isNullOrBlank() || serverPort <= 0) return false
        val normalized = origin.trim().trimEnd('/').lowercase()
        val expectedLocal = "http://127.0.0.1:$serverPort"
        val expectedLocalhost = "http://localhost:$serverPort"
        if (normalized == expectedLocal || normalized == expectedLocalhost) return true
        val hosts = (listOf(serverHost) + alternateHosts).map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return hosts.any { h -> normalized == "http://$h:$serverPort" }
    }

    fun isLocalLanClient(remoteIp: String?): Boolean {
        if (remoteIp.isNullOrBlank()) return false
        return runCatching {
            val addr = InetAddress.getByName(remoteIp)
            val bytes = addr.address
            val isIpv6Ula = bytes.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
            addr.isSiteLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress || isIpv6Ula
        }.getOrDefault(false)
    }

    private fun issueSession(clientIp: String, userAgent: String, ttlMinutes: Int, now: Long): Session {
        pruneExpired(now)
        while (sessions.size >= MAX_SESSIONS) {
            val oldest = sessions.values.minByOrNull { it.lastSeenAt } ?: break
            sessions.remove(oldest.token)
        }
        val token = generateRandomHex(32)
        val ttlMs = ttlMinutes.coerceIn(15, 10080) * 60_000L
        val session = Session(
            token = token,
            clientIp = clientIp,
            userAgent = userAgent.take(120),
            createdAt = now,
            expiresAt = now + ttlMs,
            lastSeenAt = now,
        )
        sessions[token] = session
        publishSessions(now)
        return session
    }

    private fun publishSessions(now: Long = System.currentTimeMillis()) {
        _activeSessions.value = sessions.values
            .filter { it.expiresAt > now }
            .sortedByDescending { it.lastSeenAt }
    }

    private fun generateRandomHex(bytes: Int): String {
        val buf = ByteArray(bytes)
        random.nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }
}
