/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartInstallerTest {

    @Test
    fun safetyClassificationHandlesSafe18PlusNsfwAndUnknown() {
        val safe = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = "StreamBox",
                description = "Movies and TV series",
                nativeNsfw = false,
                tvTypesOrTypes = listOf("Movie", "TvSeries"),
                categories = listOf("Movies", "TV"),
                trust = TrustClassification.COMMUNITY,
            ),
        )
        assertEquals(SafetyClassification.SAFE, safe.classification)

        val nsfw = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = "NormalName",
                nativeNsfw = true,
                tvTypesOrTypes = listOf("NSFW"),
            ),
        )
        assertEquals(SafetyClassification.NSFW, nsfw.classification)

        val age18 = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = "CinemaHub",
                description = "Age-restricted 18+ catalog",
                nativeNsfw = false,
                repoAdultOnly = true,
            ),
        )
        assertEquals(SafetyClassification.EIGHTEEN_PLUS, age18.classification)
        assertTrue(age18.conflictingMetadata)

        val unknownMissing = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = "MysteryExt",
                description = null,
                nativeNsfw = null,
                tvTypesOrTypes = emptyList(),
                trust = TrustClassification.COMMUNITY,
            ),
        )
        assertEquals(SafetyClassification.UNKNOWN, unknownMissing.classification)

        val unverifiedRepo = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = "CleanName",
                description = "Movies",
                nativeNsfw = false,
                tvTypesOrTypes = listOf("Movie"),
                trust = TrustClassification.UNVERIFIED,
            ),
        )
        assertEquals(SafetyClassification.UNKNOWN, unverifiedRepo.classification)
    }

    @Test
    fun indiaSafeProfileDefaultsAndLanguageNormalization() {
        val indiaSafe = InstallerProfile.indiaSafe()
        assertEquals("IN", indiaSafe.countryCode)
        assertEquals(RegionalPriority.INDIA, indiaSafe.regionalPriority)
        assertEquals(listOf("ml", "en", "ta", "hi"), indiaSafe.preferredLanguages)
        assertTrue(indiaSafe.prioritizeIndianRegional)
        assertEquals(SourceEcosystem.entries.toSet(), indiaSafe.ecosystems)
        assertEquals(setOf("movies"), indiaSafe.categories)
        assertEquals(SafetyPolicy.STRICT_SAFE, indiaSafe.safetyPolicy)
        assertTrue(indiaSafe.nsfwStrictMode)

        assertEquals("ml", SafetyClassifier.normalizeLanguage("Malayalam"))
        assertEquals("en", SafetyClassifier.normalizeLanguage("en-US"))
        assertEquals("ta", SafetyClassifier.normalizeLanguage("Tamil"))
        assertEquals("hi", SafetyClassifier.normalizeLanguage("HI"))
        assertEquals("", SafetyClassifier.normalizeLanguage(null))
        assertEquals("", SafetyClassifier.normalizeLanguage("unknown"))

        assertTrue(SafetyClassifier.isIndianRegional("ml"))
        assertTrue(SafetyClassifier.isIndianRegional("en", name = "Kerala Stream"))
        assertFalse(SafetyClassifier.isIndianRegional("ja", name = "AnimeSub"))
    }

    @Test
    fun reviewEnforcesSafetyPolicyUnknownReviewDuplicatesAndCompatibility() {
        val safeItem = item("id1", "SafeExt", SafetyClassification.SAFE)
        val safeDup = item("id1", "SafeExt", SafetyClassification.SAFE)
        val unknownItem = item("id2", "UnknownExt", SafetyClassification.UNKNOWN)
        val nsfwItem = item("id3", "NsfwExt", SafetyClassification.NSFW)
        val age18Item = item("id4", "Adult18", SafetyClassification.EIGHTEEN_PLUS)
        val incompatItem = item("id5", "OldApi", SafetyClassification.SAFE, Compatibility.UNSUPPORTED)
        val limitedItem = item("id6", "NuvioExt", SafetyClassification.SAFE, Compatibility.LIMITED)
        val installedItem = item("id7", "AlreadyHere", SafetyClassification.SAFE, installed = true)

        assertFalse(unknownItem.isEligibleForAutoSelect)
        assertTrue(safeItem.isEligibleForAutoSelect)

        val review = SmartInstallerEngine.buildReviewSummary(
            selectedItems = listOf(safeItem, safeDup, unknownItem, nsfwItem, age18Item, incompatItem, limitedItem, installedItem),
            approvedUnknownIdentities = emptySet(),
            policy = SafetyPolicy.STRICT_SAFE,
            includeLimitedCompatibility = false,
        )

        assertEquals(1, review.duplicatesRemoved)
        assertEquals(listOf(safeItem), review.eligibleSafe)
        assertEquals(listOf(unknownItem), review.requiresReview)
        assertEquals(listOf(nsfwItem), review.excludedNsfw)
        assertEquals(listOf(age18Item), review.excluded18Plus)
        assertEquals(2, review.incompatible.size)
        assertEquals(listOf(installedItem), review.alreadyInstalled)
        assertEquals(listOf(safeItem), review.approvedToInstall)

        // Manual approval of UNKNOWN allows installation while preserving UNKNOWN classification.
        val approvedReview = SmartInstallerEngine.buildReviewSummary(
            selectedItems = listOf(unknownItem),
            approvedUnknownIdentities = setOf(unknownItem.identity),
            policy = SafetyPolicy.STRICT_SAFE,
        )
        assertTrue(approvedReview.requiresReview.isEmpty())
        assertEquals(listOf(unknownItem), approvedReview.approvedToInstall)
        assertEquals(SafetyClassification.UNKNOWN, approvedReview.approvedToInstall.first().safety.classification)
    }

    @Test
    fun profileStateAndHistoryEncodeDecodeRoundTrip() {
        val custom = InstallerProfile(
            id = "custom_1",
            name = "Regional Only",
            isBuiltIn = false,
            isDefault = false,
            preferredLanguages = listOf("ml", "ta"),
            prioritizeIndianRegional = true,
            categories = setOf("Movies", "TV"),
            ecosystems = setOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.MANGAYOMI),
            safetyPolicy = SafetyPolicy.STRICT_SAFE,
            includeLimitedCompatibility = false,
        )
        val state = SmartInstallerProfilesStore.State(
            profileId = "2",
            defaultProfileId = "custom_1",
            activeProfileId = "custom_1",
            profiles = SmartInstallerProfilesStore.defaultProfiles("custom_1") + custom,
        )
        val decoded = SmartInstallerProfilesStore.decodeState(
            SmartInstallerProfilesStore.encodeState(state),
            expectedProfileId = "2",
        )
        assertEquals("2", decoded.profileId)
        assertEquals("custom_1", decoded.defaultProfileId)
        assertEquals("custom_1", decoded.activeProfileId)
        assertEquals(3, decoded.profiles.size)
        val decodedCustom = decoded.profiles.first { it.id == "custom_1" }
        assertEquals("Regional Only", decodedCustom.name)
        assertEquals(listOf("ml", "ta"), decodedCustom.preferredLanguages)
        assertEquals(setOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.MANGAYOMI), decodedCustom.ecosystems)
        assertFalse(decodedCustom.includeLimitedCompatibility)

        val history = listOf(
            InstallHistoryEntry(
                id = "h1",
                profileId = "2",
                installerProfileId = "india_safe",
                timestamp = 123456L,
                total = 4,
                installedCount = 2,
                skippedCount = 1,
                incompatibleCount = 0,
                failedCount = 1,
                cancelled = false,
                ecosystems = listOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.MANGAYOMI),
                failedNames = listOf("BrokenExt"),
            ),
        )
        val decodedHist = SmartInstallerProfilesStore.decodeHistory(SmartInstallerProfilesStore.encodeHistory(history))
        assertEquals(1, decodedHist.size)
        assertEquals("h1", decodedHist.first().id)
        assertEquals(listOf("BrokenExt"), decodedHist.first().failedNames)
    }

    private fun item(
        id: String,
        name: String,
        safety: SafetyClassification,
        compat: Compatibility = Compatibility.SUPPORTED,
        installed: Boolean = false,
    ) = SmartExtensionItem(
        identity = SmartInstallerEngine.stableIdentity(SourceEcosystem.CLOUDSTREAM, "https://repo.example/repo.json", id),
        rawId = id,
        name = name,
        ecosystem = SourceEcosystem.CLOUDSTREAM,
        repoUrl = "https://repo.example/repo.json",
        repoName = "TestRepo",
        version = "1",
        language = "en",
        normalizedLanguage = "en",
        categories = listOf("Movies"),
        safety = SafetyResult(safety, "Test reason"),
        compatibility = compat,
        installed = installed,
    )
}
