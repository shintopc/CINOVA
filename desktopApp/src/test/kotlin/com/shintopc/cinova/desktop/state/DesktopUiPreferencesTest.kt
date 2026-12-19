package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.storage.WindowsKeyValueStoreProvider
import com.shintopc.cinova.storage.AppPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopUiPreferencesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `persists sidebar collapsed animations density and default route across instances`() {
        val dataDir = File(temp.root, "CINOVA").apply { mkdirs() }
        val paths = AppPaths(dataDir = dataDir, cacheDir = File(dataDir, "cache")).ensureDirectories()
        val provider = WindowsKeyValueStoreProvider(paths)

        val first = DesktopUiPreferences(prefsProvider = { provider })
        first.load()
        assertFalse(first.sidebarCollapsed)
        assertTrue(first.animationsEnabled)
        assertFalse(first.compactDensity)
        assertEquals(DesktopRoute.HOME, first.defaultRoute)

        first.updateSidebarCollapsed(true)
        first.updateAnimationsEnabled(false)
        first.updateCompactDensity(true)
        first.updateDefaultRoute(DesktopRoute.LIVE_TV)

        val reloaded = DesktopUiPreferences(prefsProvider = { provider })
        reloaded.load()
        assertTrue(reloaded.sidebarCollapsed)
        assertFalse(reloaded.animationsEnabled)
        assertTrue(reloaded.compactDensity)
        assertEquals(DesktopRoute.LIVE_TV, reloaded.defaultRoute)
    }
}
