/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.SyncStatus
import com.shintopc.cinova.sources.directory.TrustClassification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AutoSelectionEngineTest {

    @Before
    fun setUp() {
        AutoSelectionEngine.clearDiscoveryCache()
    }

    @Test
    fun indiaSafeRepoSelectionExcludesAdultIncompatibleAndReviewsUnverified() {
        val indiaRepo = repo("https://r.example/in", "India Cinema", SourceEcosystem.CLOUDSTREAM, languages = listOf("ml", "ta"), tags = listOf("indian"))
        val adultRepo = repo("https://r.example/18", "Adult Repo", SourceEcosystem.CLOUDSTREAM, adultOnly = true)
        val unverifiedRepo = repo("https://r.example/unv", "Unverified", SourceEcosystem.CLOUDSTREAM, trust = TrustClassification.UNVERIFIED)
        val incompatRepo = repo("https://r.example/inc", "Old Repo", SourceEcosystem.CLOUDSTREAM, compat = Compatibility.UNSUPPORTED)
        val unavailRepo = repo("https://r.example/err", "Down Repo", SourceEcosystem.CLOUDSTREAM, syncStatus = SyncStatus.ERROR, syncError = "HTTP 500")
        val addedRepo = repo("https://r.example/added", "Added Repo", SourceEcosystem.MANGAYOMI, isAdded = true)
        val jpRepo = repo("https://r.example/jp", "JP Only", SourceEcosystem.ANIYOMI, languages = listOf("ja"))

        val (summary, selectedUrls) = AutoSelectionEngine.autoSelectRepositories(
            repos = listOf(jpRepo, adultRepo, unverifiedRepo, incompatRepo, unavailRepo, addedRepo, indiaRepo),
            selectedEcosystems = emptySet(),
            profile = InstallerProfile.indiaSafe().copy(nsfwStrictMode = false),
        )

        assertEquals(listOf(indiaRepo), summary.autoSelected.map { it.repo })
        assertTrue(summary.autoSelected.first().indianRegionalPriority)
        assertEquals(listOf(unverifiedRepo), summary.requiresReview.map { it.repo })
        assertEquals(listOf(incompatRepo), summary.incompatible.map { it.repo })
        assertEquals(listOf(unavailRepo), summary.unavailable.map { it.repo })
        assertEquals(listOf(addedRepo), summary.alreadyAdded.map { it.repo })
        assertTrue(summary.excluded.any { it.repo == adultRepo })
        assertTrue(summary.excluded.any { it.repo == jpRepo })

        assertTrue(SmartInstallerEngine.normalizeUrl(indiaRepo.url) in selectedUrls)
        assertTrue(SmartInstallerEngine.normalizeUrl(addedRepo.url) in selectedUrls)
        assertFalse(SmartInstallerEngine.normalizeUrl(adultRepo.url) in selectedUrls)
        assertFalse(SmartInstallerEngine.normalizeUrl(unverifiedRepo.url) in selectedUrls)
    }

    @Test
    fun automaticMultiRepoDiscoveryIsolatesFailuresSupportsRetryAndCancellation() = runBlocking {
        val r1 = repo("https://r.example/1", "Repo1", SourceEcosystem.CLOUDSTREAM)
        val r2 = repo("https://r.example/2", "Repo2", SourceEcosystem.MANGAYOMI)
        val r3 = repo("https://r.example/3", "Repo3", SourceEcosystem.ANIYOMI)

        var failR2 = true
        val firstPass = AutoSelectionEngine.discoverExtensions(
            context = null,
            reposToScan = listOf(r1, r2, r3, r1), // duplicate r1 should be deduplicated
            force = true,
            maxConcurrency = 2,
            loader = { r ->
                when (r.url) {
                    r2.url -> if (failR2) Result.failure(IllegalStateException("Timeout")) else Result.success(listOf(ext(r, "e2", "Ext2", SafetyClassification.SAFE)))
                    r1.url -> Result.success(listOf(ext(r, "e1", "Ext1", SafetyClassification.SAFE)))
                    else -> Result.success(listOf(ext(r, "e3", "Ext3", SafetyClassification.SAFE)))
                }
            },
        )

        assertEquals(2, firstPass.size)
        assertEquals(1, AutoSelectionEngine.discoveryState.value.failedCount)
        assertEquals(2, AutoSelectionEngine.discoveryState.value.discoveredCount)

        // Retry failed repository while preserving r1 & r3
        failR2 = false
        val retried = AutoSelectionEngine.retryFailedDiscovery(
            context = null,
            allRepos = listOf(r1, r2, r3),
            existingResults = firstPass,
            loader = { r ->
                Result.success(listOf(ext(r, "e2", "Ext2", SafetyClassification.SAFE)))
            },
        )
        assertEquals(3, retried.size)
        assertEquals(0, AutoSelectionEngine.discoveryState.value.failedCount)
        assertEquals(3, AutoSelectionEngine.discoveryState.value.discoveredCount)

        // Cancellation test
        var threw = false
        try {
            AutoSelectionEngine.discoverExtensions(
                context = null,
                reposToScan = listOf(r1, r2),
                force = true,
                maxConcurrency = 1,
                loader = { r ->
                    if (r.url == r2.url) throw CancellationException("Cancelled")
                    Result.success(listOf(ext(r, "e1", "Ext1", SafetyClassification.SAFE)))
                },
            )
        } catch (_: CancellationException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(AutoSelectionEngine.discoveryState.value.cancelled)
    }

    @Test
    fun autoSelectExtensionsEnforcesSafeOnlyLanguageUpdatesAndManualPreservation() {
        val r = repo("https://r.example/cs", "CS Repo", SourceEcosystem.CLOUDSTREAM)
        val safeMl = ext(r, "ml1", "Malayalam TV", SafetyClassification.SAFE, lang = "ml")
        val safeJa = ext(r, "ja1", "Japanese Anime", SafetyClassification.SAFE, lang = "ja")
        val unknown = ext(r, "unk1", "Unknown Ext", SafetyClassification.UNKNOWN, lang = "en")
        val age18 = ext(r, "a18", "18+ Ext", SafetyClassification.EIGHTEEN_PLUS, lang = "en")
        val nsfw = ext(r, "nsfw1", "NSFW Ext", SafetyClassification.NSFW, lang = "en")
        val installedSame = ext(r, "inst1", "Installed Same", SafetyClassification.SAFE, lang = "en", installed = true, updateAvailable = false)
        val installedUpdate = ext(r, "upd1", "Installed Update", SafetyClassification.SAFE, lang = "en", installed = true, updateAvailable = true)
        val unverifiedItem = ext(r, "unv1", "Unverified Repo Ext", SafetyClassification.SAFE, lang = "en", trust = TrustClassification.UNVERIFIED)

        val result = AutoSelectionEngine.autoSelectExtensions(
            extensions = listOf(safeMl, safeJa, unknown, age18, nsfw, installedSame, installedUpdate, unverifiedItem, safeMl),
            profile = InstallerProfile.indiaSafe().copy(nsfwStrictMode = false),
            manualSelectedIdentities = setOf(safeJa.identity),
            manualDeselectedIdentities = setOf(installedUpdate.identity),
        )

        // Auto-selected: safeMl and installedUpdate (safeJa excluded by India Safe lang, unknown/18+/nsfw/unverified excluded)
        assertTrue(safeMl.identity in result.autoSelectedIdentities)
        assertTrue(installedUpdate.identity in result.autoSelectedIdentities)
        assertFalse(safeJa.identity in result.autoSelectedIdentities)
        assertFalse(unknown.identity in result.autoSelectedIdentities)
        assertFalse(age18.identity in result.autoSelectedIdentities)
        assertFalse(nsfw.identity in result.autoSelectedIdentities)
        assertFalse(unverifiedItem.identity in result.autoSelectedIdentities)

        // Manual preservation: safeJa kept selected, installedUpdate kept deselected
        assertTrue(safeJa.identity in result.finalSelectedIdentities)
        assertFalse(installedUpdate.identity in result.finalSelectedIdentities)

        // UNKNOWN & unverified remain in manual review queue
        assertTrue(unknown.identity in result.requiresReviewIdentities)
        assertTrue(unverifiedItem.identity in result.requiresReviewIdentities)
        assertEquals(1, result.alreadyInstalledCount)
        assertEquals(1, result.updatesAvailableCount)
    }

    @Test
    fun backendReviewCannotBeBypassedEvenIfUnsafeItemsManuallySelected() {
        val r = repo("https://r.example/cs", "CS Repo", SourceEcosystem.CLOUDSTREAM)
        val safeItem = ext(r, "s1", "Safe", SafetyClassification.SAFE, lang = "en")
        val unknownItem = ext(r, "u1", "Unknown", SafetyClassification.UNKNOWN, lang = "en")
        val nsfwItem = ext(r, "n1", "NSFW", SafetyClassification.NSFW, lang = "en")
        val age18Item = ext(r, "a1", "18+", SafetyClassification.EIGHTEEN_PLUS, lang = "en")

        val review = SmartInstallerEngine.buildReviewSummary(
            selectedItems = listOf(safeItem, unknownItem, nsfwItem, age18Item),
            approvedUnknownIdentities = emptySet(),
            policy = SafetyPolicy.STRICT_SAFE,
        )

        assertEquals(listOf(safeItem), review.approvedToInstall)
        assertEquals(listOf(unknownItem), review.requiresReview)
        assertEquals(listOf(nsfwItem), review.excludedNsfw)
        assertEquals(listOf(age18Item), review.excluded18Plus)
    }

    private fun repo(
        url: String,
        name: String,
        eco: SourceEcosystem,
        languages: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        adultOnly: Boolean = false,
        trust: TrustClassification = TrustClassification.COMMUNITY,
        compat: Compatibility = Compatibility.SUPPORTED,
        syncStatus: SyncStatus? = null,
        syncError: String? = null,
        isAdded: Boolean = false,
    ) = SmartRepoItem(
        url = url,
        name = name,
        ecosystem = eco,
        developer = "Dev",
        description = "Test repository description",
        extensionCount = 5,
        compatibility = compat,
        trust = trust,
        languages = languages,
        regionalTags = tags,
        adultOnly = adultOnly,
        isAdded = isAdded,
        syncStatus = syncStatus,
        syncError = syncError,
    )

    private fun ext(
        repo: SmartRepoItem,
        id: String,
        name: String,
        safety: SafetyClassification,
        lang: String = "en",
        installed: Boolean = false,
        updateAvailable: Boolean = false,
        trust: TrustClassification = repo.trust,
    ) = SmartExtensionItem(
        identity = SmartInstallerEngine.stableIdentity(repo.ecosystem, repo.url, id),
        rawId = id,
        name = name,
        ecosystem = repo.ecosystem,
        repoUrl = repo.url,
        repoName = repo.name,
        version = "1",
        language = lang,
        normalizedLanguage = SafetyClassifier.normalizeLanguage(lang),
        categories = listOf("Movies"),
        regionalTags = if (lang == "ml") listOf("Indian Regional") else emptyList(),
        safety = SafetyResult(safety, "Test"),
        compatibility = Compatibility.SUPPORTED,
        trust = trust,
        installed = installed,
        updateAvailable = updateAvailable,
    )
}
