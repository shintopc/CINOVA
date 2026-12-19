/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Mandatory security tests for CINOVA Smart Installer NSFW Strict Mode.
 * Covers all 15 required fail-closed enforcement scenarios.
 */
class NsfwStrictModeSecurityTest {

    private val strictProfile = InstallerProfile.indiaSafe().copy(
        id = "strict_profile",
        name = "Strict Safe",
        isBuiltIn = false,
        adultContentPolicy = AdultContentPolicy.COMPLETE, // Even if misconfigured, nsfwStrictMode must enforce SAFE_ONLY
        nsfwStrictMode = true,
    ).let { NsfwStrictPolicyEngine.validateImportedProfile(it) }

    @Before
    fun setUp() {
        SmartInstallerProfilesStore.resetForTests()
        NsfwStrictPolicyEngine.clearBlockedReport()
        NsfwStrictPolicyEngine.invalidateCache()
    }

    private fun safeRepo(url: String = "https://example.com/safe/repo.json", name: String = "Safe Repo") = SmartRepoItem(
        url = url,
        name = name,
        ecosystem = SourceEcosystem.CLOUDSTREAM,
        developer = "Dev",
        description = "General movies and anime repository",
        extensionCount = 10,
        trust = TrustClassification.COMMUNITY,
        adultOnly = false,
    )

    private fun makeExt(
        id: String,
        name: String,
        safety: SafetyResult,
        repoUrl: String = "https://example.com/safe/repo.json",
        repoName: String = "Safe Repo",
        categories: List<String> = listOf("Movies"),
        tags: List<String> = emptyList(),
        dependencies: List<String> = emptyList(),
        trust: TrustClassification = TrustClassification.COMMUNITY,
    ) = SmartExtensionItem(
        identity = "${SourceEcosystem.CLOUDSTREAM.name}|$repoUrl|$id",
        rawId = id,
        name = name,
        ecosystem = SourceEcosystem.CLOUDSTREAM,
        repoUrl = repoUrl,
        repoName = repoName,
        language = "en",
        normalizedLanguage = "en",
        categories = categories,
        regionalTags = tags,
        safety = safety,
        compatibility = Compatibility.SUPPORTED,
        dependencies = dependencies,
        trust = trust,
    )

    @Test
    fun `01 known NSFW repository installation attempt is blocked`() {
        val nsfwRepo = SmartRepoItem(
            url = AdultContent.STURDYFISHSTICK_REPO,
            name = "Sturdyfishstick",
            ecosystem = SourceEcosystem.CLOUDSTREAM,
            developer = "Unknown",
            description = "18+ adult repository",
            extensionCount = 20,
            trust = TrustClassification.COMMUNITY,
            adultOnly = true,
        )
        val classification = NsfwStrictPolicyEngine.classifyRepository(nsfwRepo, strictMode = true)
        assertFalse(classification.allowed)
        val eval = AutoSelectionEngine.evaluateRepositories(
            repos = listOf(nsfwRepo),
            selectedEcosystems = emptySet(),
            profile = strictProfile,
        )
        assertEquals(RepoEligibilityCategory.EXCLUDED, eval.single().category)
    }

    @Test
    fun `02 NSFW extension inside general-purpose repository is blocked`() {
        val generalRepo = safeRepo()
        val nsfwExt = makeExt(
            id = "ext_nsfw",
            name = "AdultStream",
            safety = SafetyResult(SafetyClassification.NSFW, "Native NSFW"),
            repoUrl = generalRepo.url,
            repoName = generalRepo.name,
        )
        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(listOf(nsfwExt), strictProfile)
        assertTrue(gate.allowedItems.isEmpty())
        assertEquals(1, gate.blockedItems.size)
    }

    @Test
    fun `03 NSFW extension disguised with generic metadata is blocked`() {
        val disguised = makeExt(
            id = "hentai_hidden",
            name = "CinemaHub",
            safety = SafetyResult(SafetyClassification.SAFE, "Claimed safe"),
            categories = listOf("Movies", "TV", "Anime", "Entertainment"),
            tags = listOf("hentai", "uncensored"),
        )
        val eval = NsfwStrictPolicyEngine.classifyExtension(disguised, strictMode = true)
        assertFalse(eval.allowed)
        assertEquals(SafetyClassification.NSFW, eval.safety.classification)

        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(listOf(disguised), strictProfile)
        assertTrue(gate.allowedItems.isEmpty())
        assertEquals(1, gate.blockedItems.size)
    }

    @Test
    fun `04 indirect NSFW dependency installation rejects entire transaction`() {
        val depNsfw = makeExt(
            id = "dep_nsfw_core",
            name = "CoreLib",
            safety = SafetyResult(SafetyClassification.NSFW, "NSFW dependency"),
        )
        val midDep = makeExt(
            id = "dep_mid",
            name = "MidHelper",
            safety = SafetyResult(SafetyClassification.SAFE, "Safe"),
            dependencies = listOf("dep_nsfw_core"),
        )
        val rootSafe = makeExt(
            id = "root_movies",
            name = "MoviesApp",
            safety = SafetyResult(SafetyClassification.SAFE, "Safe"),
            dependencies = listOf("dep_mid"),
        )
        val byId = listOf(depNsfw, midDep, rootSafe).associateBy { it.rawId }
        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(
            items = listOf(rootSafe),
            profile = strictProfile,
            resolveDependency = { byId[it] },
        )
        assertTrue(gate.allowedItems.isEmpty())
        assertEquals(1, gate.blockedItems.size)
        assertTrue(gate.blockedItems.single().reason.contains("Blocked dependency chain"))
    }

    @Test
    fun `05 manual repository addition with adult or unverified metadata is blocked`() {
        val adultRes = NsfwStrictPolicyEngine.classifyRepositoryMetadata(
            url = "https://example.com/porn-repo.json",
            name = "Custom Repo",
            trust = TrustClassification.COMMUNITY,
            strictMode = true,
        )
        assertFalse(adultRes.allowed)

        val unverifiedManual = NsfwStrictPolicyEngine.classifyRepositoryMetadata(
            url = "https://unknown-mirror.example.org/repo.json",
            name = "Manual Mirror",
            trust = TrustClassification.UNVERIFIED,
            strictMode = true,
        )
        assertFalse(unverifiedManual.allowed)
        assertEquals(SafetyClassification.UNKNOWN, unverifiedManual.classification)
    }

    @Test
    fun `06 manual extension installation without verified safe metadata is blocked`() {
        val manualUnverified = NsfwStrictPolicyEngine.classifyExtensionInput(
            input = SafetyClassifier.ClassificationInput(
                name = "SideLoadedExt",
                repoUrl = "manual:SideLoadedExt",
                trust = TrustClassification.UNVERIFIED,
            ),
            strictMode = true,
            sourceUrl = "file",
        )
        assertFalse(manualUnverified.allowed)
        assertEquals(SafetyClassification.UNKNOWN, manualUnverified.safety.classification)
    }

    @Test
    fun `07 bulk repository installation filters out NSFW and unverified items`() {
        val safeItem = makeExt("s1", "SafeMovies", SafetyResult(SafetyClassification.SAFE, "Safe"))
        val nsfwItem = makeExt("n1", "NsfwHub", SafetyResult(SafetyClassification.NSFW, "NSFW"))
        val eighteenItem = makeExt("a1", "18PlusChannel", SafetyResult(SafetyClassification.EIGHTEEN_PLUS, "18+"))
        val unknownItem = makeExt("u1", "UnknownSource", SafetyResult(SafetyClassification.UNKNOWN, "Unknown"))

        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(
            items = listOf(safeItem, nsfwItem, eighteenItem, unknownItem),
            profile = strictProfile,
        )
        assertEquals(listOf("s1"), gate.allowedItems.map { it.rawId })
        assertEquals(3, gate.blockedItems.size)
    }

    @Test
    fun `08 backup and profile restoration cannot disable active strict mode`() {
        val downgradedBackupProfile = InstallerProfile.indiaSafe().copy(
            id = "restored",
            name = "Restored",
            isBuiltIn = false,
            adultContentPolicy = AdultContentPolicy.COMPLETE,
            safetyPolicy = SafetyPolicy.ALLOW_ALL_WITH_REVIEW,
            nsfwStrictMode = false,
        )
        val validated = NsfwStrictPolicyEngine.validateImportedProfile(
            downgradedBackupProfile,
            enforceStrictIfActive = true,
        )
        assertTrue(validated.nsfwStrictMode)
        assertEquals(AdultContentPolicy.SAFE_ONLY, validated.adultContentPolicy)
        assertEquals(SafetyPolicy.STRICT_SAFE, validated.safetyPolicy)
    }

    @Test
    fun `09 repository synchronization reclassifies and blocks newly added NSFW extensions`() {
        val syncedRepo = safeRepo()
        val beforeSync = NsfwStrictPolicyEngine.classifyRepository(syncedRepo, strictMode = true, hasNsfwExtensions = false)
        assertTrue(beforeSync.allowed)

        NsfwStrictPolicyEngine.invalidateCache()
        val afterSyncWithNsfw = NsfwStrictPolicyEngine.classifyRepository(syncedRepo, strictMode = true, hasNsfwExtensions = true)
        assertFalse(afterSyncWithNsfw.allowed)
        assertEquals(SafetyClassification.NSFW, afterSyncWithNsfw.classification)
    }

    @Test
    fun `10 cached metadata bypass attempts are rejected at installation gate`() {
        val safeCached = makeExt("ext1", "CleanName", SafetyResult(SafetyClassification.SAFE, "Cached safe"))
        val cachedEval = NsfwStrictPolicyEngine.classifyExtension(safeCached, strictMode = true)
        assertTrue(cachedEval.allowed)

        // Mutated/tampered item at gate with same identity but NSFW url/tags must be revalidated fresh.
        val tampered = safeCached.copy(regionalTags = listOf("xxx"))
        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(listOf(tampered), strictProfile)
        assertTrue(gate.allowedItems.isEmpty())
        assertEquals(1, gate.blockedItems.size)
    }

    @Test
    fun `11 unknown extension installation is blocked even if manually approved`() {
        val unknown = makeExt("unk1", "OpaquePlugin", SafetyResult(SafetyClassification.UNKNOWN, "Missing metadata"))
        val review = SmartInstallerEngine.buildReviewSummary(
            selectedItems = listOf(unknown),
            approvedUnknownIdentities = setOf(unknown.identity),
            policy = strictProfile.safetyPolicy,
            nsfwStrictMode = true,
        )
        assertTrue(review.approvedToInstall.isEmpty())
        assertEquals(1, review.excludedNsfw.size)
    }

    @Test
    fun `12 classification or network failure fails closed`() {
        val repoFailure = NsfwStrictPolicyEngine.classifyRepositoryMetadata(
            url = "https://example.com/repo.json",
            name = "Example",
            strictMode = true,
            classificationFailed = true,
        )
        assertFalse(repoFailure.allowed)

        val extFailure = NsfwStrictPolicyEngine.classifyExtensionInput(
            input = SafetyClassifier.ClassificationInput(name = "AnyExt", explicitSafeFlag = true),
            strictMode = true,
            classificationFailed = true,
        )
        assertFalse(extFailure.allowed)

        val safeLooking = makeExt("s_fail", "Movies", SafetyResult(SafetyClassification.SAFE, "Safe"))
        val gate = NsfwStrictPolicyEngine.validateInstallationRequest(
            items = listOf(safeLooking),
            profile = strictProfile,
            classificationFailures = setOf(safeLooking.identity),
        )
        assertTrue(gate.allowedItems.isEmpty())
        assertEquals(1, gate.blockedItems.size)
    }

    @Test
    fun `13 previously installed NSFW extension activation is blocked`() {
        val eval = NsfwStrictPolicyEngine.classifyExtensionInput(
            input = SafetyClassifier.ClassificationInput(
                name = "OldNsfwProvider",
                nativeNsfw = true,
                tvTypesOrTypes = listOf("NSFW"),
                trust = TrustClassification.COMMUNITY,
            ),
            strictMode = true,
        )
        assertFalse(eval.allowed)
        assertEquals(SafetyClassification.NSFW, eval.safety.classification)
    }

    @Test
    fun `14 application restart and profile persistence preserves nsfwStrictMode`() {
        val state = SmartInstallerProfilesStore.State(
            profileId = "0",
            defaultProfileId = strictProfile.id,
            activeProfileId = strictProfile.id,
            profiles = listOf(InstallerProfile.indiaSafe(false), strictProfile),
        )
        val encoded = SmartInstallerProfilesStore.encodeState(state)
        val decoded = SmartInstallerProfilesStore.decodeState(encoded, "0")
        val restoredStrict = decoded.profiles.first { it.id == strictProfile.id }
        assertTrue(restoredStrict.nsfwStrictMode)
        assertEquals(AdultContentPolicy.SAFE_ONLY, restoredStrict.adultContentPolicy)
        assertEquals(SafetyPolicy.STRICT_SAFE, restoredStrict.safetyPolicy)
    }

    @Test
    fun `15 profile switching and configuration migration enforce authoritative policy state`() {
        val permissive = InstallerProfile.indiaSafe().copy(
            id = "permissive",
            name = "Permissive",
            isBuiltIn = false,
            adultContentPolicy = AdultContentPolicy.COMPLETE,
            safetyPolicy = SafetyPolicy.ALLOW_ALL_WITH_REVIEW,
            nsfwStrictMode = false,
        )
        NsfwStrictPolicyEngine.syncFromActiveProfile(permissive)
        assertFalse(NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(profile = permissive))

        NsfwStrictPolicyEngine.syncFromActiveProfile(strictProfile)
        assertTrue(NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(profile = strictProfile))
        assertTrue(NsfwStrictPolicyEngine.strictModeActive.value)
    }
}
