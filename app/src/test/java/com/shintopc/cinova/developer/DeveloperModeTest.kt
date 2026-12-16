/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeveloperModeTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeveloperMode.resetForTests(context)
    }

    @Test
    fun startsDisabledAndRequiresConfiguredPin() {
        assertFalse(DeveloperMode.isEnabled(context))
        assertTrue(DeveloperMode.hasConfiguredPin(context))
        if (!DeveloperMode.hasBuildConfiguredPin()) {
            val dec12 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 12, 10, 0, 0) }.timeInMillis
            val dec13 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 13, 10, 0, 0) }.timeInMillis
            val dec01 = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 1, 10, 0, 0) }.timeInMillis

            assertEquals(DeveloperMode.PinCheck.WRONG, DeveloperMode.unlock(context, "1234", nowMs = dec12))
            assertEquals(DeveloperMode.PinCheck.WRONG, DeveloperMode.unlock(context, "1569133413", nowMs = dec12))
            assertFalse(DeveloperMode.isEnabled(context))
            assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "1569133412", nowMs = dec12))
            assertTrue(DeveloperMode.isEnabled(context))

            DeveloperMode.exit(context)
            assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "1569133413", nowMs = dec13))

            DeveloperMode.exit(context)
            assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "1569133401", nowMs = dec01))
        }
    }

    @Test
    fun invalidPinRejectedAndValidPinUnlocksThenExitHides() {
        assertTrue(DeveloperMode.configureLocalPin(context, "987654"))
        assertEquals(DeveloperMode.PinCheck.WRONG, DeveloperMode.unlock(context, "000000"))
        assertFalse(DeveloperMode.isEnabled(context))

        assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "987654"))
        assertTrue(DeveloperMode.isEnabled(context))

        DeveloperMode.exit(context)
        assertFalse(DeveloperMode.isEnabled(context))
        assertFalse(DeveloperMode.currentEnabled())
    }

    @Test
    fun locksOutAfterFiveWrongAttempts() {
        assertTrue(DeveloperMode.configureLocalPin(context, "246810"))
        val t0 = 1_000_000L
        repeat(4) {
            assertEquals(DeveloperMode.PinCheck.WRONG, DeveloperMode.unlock(context, "111111", nowMs = t0))
        }
        assertEquals(DeveloperMode.PinCheck.LOCKED_OUT, DeveloperMode.unlock(context, "111111", nowMs = t0))
        // Even the correct PIN is rejected while locked out
        assertEquals(DeveloperMode.PinCheck.LOCKED_OUT, DeveloperMode.unlock(context, "246810", nowMs = t0 + 5_000L))
        // After lockout expires, valid PIN succeeds
        assertEquals(
            DeveloperMode.PinCheck.OK,
            DeveloperMode.unlock(context, "246810", nowMs = t0 + DeveloperMode.LOCKOUT_MS + 1L),
        )
        assertTrue(DeveloperMode.isEnabled(context))
    }

    @Test
    fun nsfwOnlyProfileModeToggleDefaultsOffAndPersists() {
        assertFalse(DeveloperMode.isNsfwOnlyProfileModeAllowed(context))
        DeveloperMode.setNsfwOnlyProfileModeAllowed(context, true)
        assertTrue(DeveloperMode.isNsfwOnlyProfileModeAllowed(context))
        assertTrue(DeveloperMode.allowNsfwOnlyProfileMode.value)

        DeveloperMode.setNsfwOnlyProfileModeAllowed(context, false)
        assertFalse(DeveloperMode.isNsfwOnlyProfileModeAllowed(context))
        assertFalse(DeveloperMode.allowNsfwOnlyProfileMode.value)
    }
}
