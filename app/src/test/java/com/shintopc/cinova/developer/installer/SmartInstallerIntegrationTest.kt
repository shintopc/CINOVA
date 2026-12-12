/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shintopc.cinova.developer.DeveloperMode
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
class SmartInstallerIntegrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DeveloperMode.resetForTests(context)
        SmartInstallerProfilesStore.resetForTests()
    }

    @Test
    fun normalUsersCannotAccessSmartInstallerOperations() = runBlocking {
        assertFalse(DeveloperMode.isEnabled(context))
        assertTrue(SmartInstallerEngine.loadRepositories(context).isEmpty())

        val result = SmartInstallerEngine.installSelection(
            context = context,
            selectedItems = emptyList(),
            approvedUnknownIdentities = emptySet(),
            profile = InstallerProfile.indiaSafe(),
        )
        assertEquals("Developer Mode is locked.", result.summaryError)
    }

    @Test
    fun multiEcosystemPartialFailureAndCancellation() = runBlocking {
        assertTrue(DeveloperMode.configureLocalPin(context, "246810"))
        assertEquals(DeveloperMode.PinCheck.OK, DeveloperMode.unlock(context, "246810"))

        val csItem = makeItem(SourceEcosystem.CLOUDSTREAM, "cs1", "CS Ok", SafetyClassification.SAFE)
        val jsItem = makeItem(SourceEcosystem.MANGAYOMI, "js1", "JS Fail", SafetyClassification.SAFE)
        val nsfwItem = makeItem(SourceEcosystem.ANIYOMI, "ani1", "Adult Blocked", SafetyClassification.NSFW)

        val state = SmartInstallerEngine.installSelection(
            context = context,
            selectedItems = listOf(csItem, jsItem, nsfwItem),
            approvedUnknownIdentities = emptySet(),
            profile = InstallerProfile.indiaSafe(),
            onInstallItem = { item ->
                if (item.rawId == "js1") Result.failure(IllegalStateException("Network timeout"))
                else Result.success(Unit)
            },
        )

        assertEquals(1, state.installedCount)
        assertEquals(1, state.failedCount)
        assertEquals(1, state.skippedCount) // nsfwItem excluded by India Safe
        assertFalse(state.inProgress)

        // Cancellation test
        var threwCancel = false
        try {
            SmartInstallerEngine.installSelection(
                context = context,
                selectedItems = listOf(csItem, jsItem),
                approvedUnknownIdentities = emptySet(),
                profile = InstallerProfile.indiaSafe(),
                onInstallItem = { throw CancellationException("User cancelled") },
            )
        } catch (_: CancellationException) {
            threwCancel = true
        }
        assertTrue(threwCancel)
        assertTrue(SmartInstallerEngine.installState.value.cancelled)
    }

    @Test
    fun profilePersistenceAndIsolationAcrossProfiles() {
        SmartInstallerProfilesStore.loadForProfile(context, "0")
        val custom = SmartInstallerProfilesStore.saveCustomProfile(
            context,
            InstallerProfile(id = "", name = "Profile0 Custom", preferredLanguages = listOf("ml")),
            appProfileId = "0",
        )
        assertEquals(3, SmartInstallerProfilesStore.state.value.profiles.size)

        // Profile "1" should not see Profile "0"'s custom profile.
        val p1State = SmartInstallerProfilesStore.loadForProfile(context, "1")
        assertEquals(2, p1State.profiles.size)
        assertFalse(p1State.profiles.any { it.id == custom.id })

        // Reloading Profile "0" restores its custom profile.
        val p0State = SmartInstallerProfilesStore.loadForProfile(context, "0")
        assertEquals(3, p0State.profiles.size)
        assertTrue(p0State.profiles.any { it.name == "Profile0 Custom" })
    }

    @Test
    fun repoRemovalWarningDistinguishesScriptVsOtherEcosystems() {
        val csWarning = SmartInstallerEngine.repoRemovalWarning("https://cs.example/repo.json", SourceEcosystem.CLOUDSTREAM)
        assertTrue(csWarning.contains("will remain installed"))

        val vegaWarning = SmartInstallerEngine.repoRemovalWarning("https://vega.example/manifest.json", SourceEcosystem.VEGA)
        assertTrue(vegaWarning.contains("will also uninstall"))
    }

    private fun makeItem(
        eco: SourceEcosystem,
        id: String,
        name: String,
        safety: SafetyClassification,
    ) = SmartExtensionItem(
        identity = SmartInstallerEngine.stableIdentity(eco, "https://repo.example/$id", id),
        rawId = id,
        name = name,
        ecosystem = eco,
        repoUrl = "https://repo.example/$id",
        repoName = "Repo",
        version = "1",
        language = "ml",
        normalizedLanguage = "ml",
        categories = listOf("Movies"),
        safety = SafetyResult(safety, "Test"),
        compatibility = Compatibility.SUPPORTED,
    )
}
