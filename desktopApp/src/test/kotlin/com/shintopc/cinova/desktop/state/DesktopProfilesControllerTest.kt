package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.desktop.storage.WindowsKeyValueStoreProvider
import com.shintopc.cinova.profiles.ProfilesStore
import com.shintopc.cinova.storage.AppPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopProfilesControllerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun newController(): Pair<DesktopProfilesController, MutableList<Int>> {
        val dataDir = File(temp.root, "CINOVA").apply { mkdirs() }
        val cacheDir = File(dataDir, "cache").apply { mkdirs() }
        val paths = AppPaths(dataDir = dataDir, cacheDir = cacheDir).ensureDirectories()
        val prefs = WindowsKeyValueStoreProvider(paths)
        val store = ProfilesStore()
        val switchCount = mutableListOf(0)
        val controller = DesktopProfilesController(
            storeProvider = { store },
            prefsProvider = { prefs },
            onProfileSwitched = { switchCount[0] = switchCount[0] + 1 },
        )
        controller.refresh()
        return controller to switchCount
    }

    @Test
    fun `creates switches updates content mode and deletes non-default profile`() {
        val (controller, switches) = newController()
        assertEquals(1, controller.profiles.size)
        assertEquals(ProfilesStore.DEFAULT, controller.activeProfileId)

        assertTrue(controller.addProfile("Kids"))
        assertEquals(2, controller.profiles.size)
        val kids = controller.profiles.last()
        assertEquals("Kids", kids.name)

        assertTrue(controller.setContentMode(kids.id, ProfilesStore.ContentMode.STRICT_BLOCK))
        assertEquals(
            ProfilesStore.ContentMode.STRICT_BLOCK,
            controller.profiles.first { it.id == kids.id }.contentMode,
        )

        assertEquals(ProfilesStore.PinCheck.OK, controller.switchProfile(kids.id))
        assertEquals(kids.id, controller.activeProfileId)
        assertEquals(1, switches[0])

        assertFalse(controller.deleteProfile(ProfilesStore.DEFAULT))
        assertTrue(controller.deleteProfile(kids.id))
        assertEquals(ProfilesStore.DEFAULT, controller.activeProfileId)
    }

    @Test
    fun `enforces PIN when switching to locked profile`() {
        val (controller, _) = newController()
        assertTrue(controller.addProfile("Private"))
        val privateId = controller.profiles.last().id

        assertFalse(controller.setPin(privateId, "12"))
        assertTrue(controller.setPin(privateId, "2580"))
        assertTrue(controller.profiles.first { it.id == privateId }.hasPin)

        assertEquals(ProfilesStore.PinCheck.WRONG, controller.switchProfile(privateId, "9999"))
        assertEquals(ProfilesStore.DEFAULT, controller.activeProfileId)

        assertEquals(ProfilesStore.PinCheck.OK, controller.switchProfile(privateId, "2580"))
        assertEquals(privateId, controller.activeProfileId)
    }
}
