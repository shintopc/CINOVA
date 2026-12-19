package com.shintopc.cinova.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PluginNotificationsTest {

    @Before
    fun setUp() {
        PluginNotifications.resetForTests()
    }

    @Test
    fun collectsNonCriticalMessagesCollapsedByDefault() {
        assertFalse(PluginNotifications.expanded.value)
        PluginNotifications.record("Loading source...")
        PluginNotifications.record("Loading source...") // deduplicated
        PluginNotifications.record("Switched mirror 2")

        assertEquals(2, PluginNotifications.entries.value.size)
        assertEquals("Switched mirror 2", PluginNotifications.entries.value.first().text)
        assertFalse(PluginNotifications.expanded.value)

        PluginNotifications.setExpanded(true)
        assertTrue(PluginNotifications.expanded.value)

        PluginNotifications.clear()
        assertTrue(PluginNotifications.entries.value.isEmpty())
        assertFalse(PluginNotifications.expanded.value)
    }

    @Test
    fun classifiesErrorsSecurityWarningsAndPlaybackFailuresAsCritical() {
        assertTrue(PluginNotifications.isCritical("Playback failed: HTTP 403"))
        assertTrue(PluginNotifications.isCritical("SSL certificate error"))
        assertTrue(PluginNotifications.isCritical("Security warning: untrusted source"))
        assertTrue(PluginNotifications.isCritical("Request timed out"))
        assertFalse(PluginNotifications.isCritical("Loading subtitles..."))
        assertFalse(PluginNotifications.isCritical("Join our Telegram"))
    }

    @Test
    fun blockAllModeSuppressesNonCriticalMessages() {
        val previous = ExtensionPopups.mode.value
        try {
            ExtensionPopups.setModeForTests(ExtensionPopups.Mode.BLOCK_ALL)
            PluginNotifications.record("Loading source...")
            assertTrue(PluginNotifications.entries.value.isEmpty())
        } finally {
            ExtensionPopups.setModeForTests(previous)
        }
    }
}
