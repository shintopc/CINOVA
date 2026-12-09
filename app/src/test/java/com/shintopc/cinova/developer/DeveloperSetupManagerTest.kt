/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.developer.DeveloperSetupManager.ItemStatus
import com.shintopc.cinova.developer.DeveloperSetupManager.SetupItem
import com.shintopc.cinova.developer.DeveloperSetupManager.SetupProgress
import com.shintopc.cinova.profiles.Profiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeveloperSetupManagerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeveloperMode.resetForTests(context)
        File(context.filesDir, "developer_setup.json").delete()
    }

    @Test
    fun normalUsersCannotRunDeveloperOperations() = runBlocking {
        assertFalse(DeveloperMode.isEnabled(context))
        val setup = DeveloperSetupManager.runOneTimeSetup(context)
        assertEquals("Developer Mode is locked.", setup.summaryError)

        val update = DeveloperSetupManager.runUpdateAll(context)
        assertEquals("Developer Mode is locked.", update.error)

        val repair = DeveloperSetupManager.runRepairSetup(context)
        assertEquals("Developer Mode is locked.", repair.error)
    }

    @Test
    fun setupProgressRoundTripAndInterruptedRecovery() = runBlocking {
        assertTrue(DeveloperMode.configureLocalPin(context, "135790"))
        assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "135790"))

        val progress = SetupProgress(
            profileId = Profiles.DEFAULT,
            inProgress = true,
            items = listOf(
                SetupItem("k1", "Ext1", "https://r.example/1", "Repo1", 1, 1, ItemStatus.INSTALLED),
                SetupItem("k2", "Ext2", "https://r.example/1", "Repo1", 2, 1, ItemStatus.ALREADY_INSTALLED),
                SetupItem("k3", "Ext3", "https://r.example/1", "Repo1", 1, 1, ItemStatus.FAILED, "Timeout"),
                SetupItem("k4", "Ext4", "https://r.example/1", "Repo1", 1, 1, ItemStatus.INSTALLING),
                SetupItem("k5", "Ext5", "https://r.example/1", "Repo1", 1, 1, ItemStatus.PENDING),
            ),
            lastUpdatedAt = 12345L,
        )
        assertEquals(5, progress.total)
        assertEquals(1, progress.installedCount)
        assertEquals(1, progress.alreadyInstalledCount)
        assertEquals(1, progress.failedCount)
        assertEquals(2, progress.remainingCount)

        SafeJsonFile.write(File(context.filesDir, "developer_setup.json"), DeveloperSetupManager.encodeSetup(progress))
        DeveloperSetupManager.loadForCurrentProfile(context)
        val restored = DeveloperSetupManager.setupProgress.value
        assertFalse(restored.inProgress)
        assertTrue(restored.interrupted)
        assertEquals(ItemStatus.INSTALLED, restored.items[0].status)
        assertEquals(ItemStatus.ALREADY_INSTALLED, restored.items[1].status)
        assertEquals(ItemStatus.FAILED, restored.items[2].status)
        assertEquals(ItemStatus.PENDING, restored.items[3].status)
        assertEquals(ItemStatus.PENDING, restored.items[4].status)
    }
}
