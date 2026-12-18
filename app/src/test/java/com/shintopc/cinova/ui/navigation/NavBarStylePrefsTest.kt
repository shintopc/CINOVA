/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarStylePrefsTest {
    @Test
    fun defaultConfigMatchesGlassGlow() {
        val cfg = NavBarStyleConfig()
        assertTrue(cfg.customEnabled)
        assertEquals(NavBarStyle.GLASS_GLOW, cfg.style)
        assertTrue(cfg.rotatingEdgeGlow)
        assertTrue(cfg.clickRipple)
        assertTrue(cfg.activePulseGlow)
        assertEquals(NavAccentColor.RED, cfg.accentColor)
        assertEquals(NavGlowIntensity.MEDIUM, cfg.glowIntensity)
        assertEquals(NavAnimSpeed.NORMAL, cfg.animationSpeed)
        assertEquals(30f, cfg.cornerRadiusDp)
        assertEquals(0.65f, cfg.glowStrength)
        assertEquals(0.56f, cfg.bgTransparency)
    }

    @Test
    fun presetsAndSpeedsAreComplete() {
        assertEquals(3, NavBarStyle.entries.size)
        assertEquals(5, NavAccentColor.entries.size)
        assertEquals(3, NavGlowIntensity.entries.size)
        assertEquals(3, NavAnimSpeed.entries.size)
        assertTrue(NavAnimSpeed.SLOW.rotationDurationMs > NavAnimSpeed.NORMAL.rotationDurationMs)
        assertTrue(NavAnimSpeed.NORMAL.rotationDurationMs > NavAnimSpeed.FAST.rotationDurationMs)
    }
}
