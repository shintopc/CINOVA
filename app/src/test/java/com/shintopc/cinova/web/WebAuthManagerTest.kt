/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebAuthManagerTest {

    @Before
    fun setUp() {
        WebAuthManager.invalidateAll()
    }

    @After
    fun tearDown() {
        WebAuthManager.invalidateAll()
    }

    @Test
    fun pinAuthIssuesSessionAndValidatesUntilExpiry() {
        val now = 1_000_000L
        val res = WebAuthManager.authenticateWithPin(
            pinAttempt = "123456",
            expectedPin = "123456",
            requirePin = true,
            clientIp = "192.168.1.40",
            userAgent = "Chrome",
            ttlMinutes = 60,
            now = now,
        )
        assertTrue(res is WebAuthManager.AuthResult.Success)
        val session = (res as WebAuthManager.AuthResult.Success).session
        assertNotNull(WebAuthManager.validateSession(session.token, now + 10_000L))
        assertNull(WebAuthManager.validateSession(session.token, now + 60 * 60_000L + 1L))
    }

    @Test
    fun pinAuthLocksOutAfterFiveFailures() {
        val now = 2_000_000L
        repeat(4) {
            val r = WebAuthManager.authenticateWithPin("000000", "654321", true, "192.168.1.50", "Edge", 60, now + it)
            assertTrue(r is WebAuthManager.AuthResult.InvalidCredentials)
        }
        val fifth = WebAuthManager.authenticateWithPin("000000", "654321", true, "192.168.1.50", "Edge", 60, now + 10)
        assertTrue(fifth is WebAuthManager.AuthResult.LockedOut)

        val evenCorrect = WebAuthManager.authenticateWithPin("654321", "654321", true, "192.168.1.50", "Edge", 60, now + 1000)
        assertTrue(evenCorrect is WebAuthManager.AuthResult.LockedOut)
    }

    @Test
    fun pairCodeAuthAndInvalidateAllWork() {
        val code = WebAuthManager.rotatePairingCode()
        val res = WebAuthManager.authenticateWithPairCode(code, "192.168.1.60", "TVBrowser", 60, 10_000L)
        assertTrue(res is WebAuthManager.AuthResult.Success)
        val token = (res as WebAuthManager.AuthResult.Success).session.token
        assertNotNull(WebAuthManager.validateSession(token, 11_000L))

        WebAuthManager.invalidateAll()
        assertNull(WebAuthManager.validateSession(token, 11_000L))
    }

    @Test
    fun corsAllowsOnlySameOriginLan() {
        assertTrue(WebAuthManager.isAllowedOrigin(null, "192.168.1.10", 8080))
        assertTrue(WebAuthManager.isAllowedOrigin("http://192.168.1.10:8080", "192.168.1.10", 8080))
        assertFalse(WebAuthManager.isAllowedOrigin("https://evil.example.com", "192.168.1.10", 8080))
        assertFalse(WebAuthManager.isAllowedOrigin("http://192.168.1.10:9999", "192.168.1.10", 8080))
    }

    @Test
    fun localLanClientCheckRejectsPublicIps() {
        assertTrue(WebAuthManager.isLocalLanClient("192.168.1.25"))
        assertTrue(WebAuthManager.isLocalLanClient("10.0.0.5"))
        assertTrue(WebAuthManager.isLocalLanClient("127.0.0.1"))
        assertFalse(WebAuthManager.isLocalLanClient("8.8.8.8"))
    }
}
