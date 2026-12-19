/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProfileSystemTest {

    @Before
    fun setUp() {
        AutoSelectionEngine.clearDiscoveryCache()
    }

    @Test
    fun catalogsExposeFullCountriesLanguagesAndCategoryAliases() {
        assertTrue(InstallerCatalogs.ALL_COUNTRIES.size > 200)
        assertTrue(InstallerCatalogs.ALL_COUNTRIES.any { it.code == "IN" && it.name == "India" })
        assertTrue(InstallerCatalogs.ALL_COUNTRIES.any { it.code == "JP" })

        assertTrue(InstallerCatalogs.ALL_LANGUAGES.size > 50)
        assertTrue(InstallerCatalogs.ALL_LANGUAGES.any { it.code == "ml" })
        assertTrue(InstallerCatalogs.ALL_LANGUAGES.any { it.code == "fr" })

        assertTrue(InstallerCatalogs.matchesCategories(setOf("movies", "tv_series"), listOf("Movie")))
        assertTrue(InstallerCatalogs.matchesCategories(setOf("tv_series"), listOf("TV")))
        assertFalse(InstallerCatalogs.matchesCategories(setOf("movies"), listOf("Anime")))
        assertFalse(InstallerCatalogs.matchesCategories(setOf("movies"), emptyList()))
    }

    @Test
    fun fullProfilePersistenceRoundTripAndV1Migration() {
        val allSupported = SourceEcosystem.entries.filter { it != SourceEcosystem.UNSUPPORTED }.toSet()
        val full = InstallerProfile(
            id = "custom_full",
            name = "Cinema + Anime",
            description = "All ecosystems for JP & IN",
            iconKey = "movie",
            countryCode = "JP",
            preferredLanguages = listOf("ja", "en", "ml"),
            regionalPriority = RegionalPriority.CUSTOM,
            customPriorityCountries = setOf("JP", "IN"),
            customPriorityRegions = setOf("East Asia", "South Asia"),
            categories = setOf("movies", "tv_series", "anime"),
            ecosystems = allSupported,
            adultContentPolicy = AdultContentPolicy.INCLUDE_18_PLUS,
            safetyPolicy = SafetyPolicy.ALLOW_18_PLUS,
            includeLimitedCompatibility = false,
            includeUnverifiedReposInReview = true,
            autoSelectRepositories = true,
            autoDiscoverExtensions = true,
            autoSelectExtensions = false,
            requireReviewBeforeInstall = true,
        )

        val state = SmartInstallerProfilesStore.State(
            profileId = "3",
            defaultProfileId = "custom_full",
            activeProfileId = "custom_full",
            profiles = SmartInstallerProfilesStore.defaultProfiles("custom_full") + full,
        )
        val decoded = SmartInstallerProfilesStore.decodeState(
            SmartInstallerProfilesStore.encodeState(state),
            expectedProfileId = "3",
        )
        val p = decoded.profiles.first { it.id == "custom_full" }
        assertEquals("Cinema + Anime", p.name)
        assertEquals("All ecosystems for JP & IN", p.description)
        assertEquals("movie", p.iconKey)
        assertEquals("JP", p.countryCode)
        assertEquals(listOf("ja", "en", "ml"), p.preferredLanguages)
        assertEquals(RegionalPriority.CUSTOM, p.regionalPriority)
        assertEquals(setOf("JP", "IN"), p.customPriorityCountries)
        assertEquals(setOf("East Asia", "South Asia"), p.customPriorityRegions)
        assertEquals(setOf("movies", "tv_series", "anime"), p.categories)
        assertEquals(allSupported, p.ecosystems)
        assertEquals(AdultContentPolicy.INCLUDE_18_PLUS, p.adultContentPolicy)
        assertEquals(SafetyPolicy.ALLOW_18_PLUS, p.safetyPolicy)
        assertFalse(p.includeLimitedCompatibility)
        assertFalse(p.autoSelectExtensions)

        // Legacy v1 JSON migration preserves existing fields and sets v2 defaults cleanly.
        val legacyJson = """
            {
              "profileId": "0",
              "defaultProfileId": "india_safe",
              "activeProfileId": "legacy_1",
              "profiles": [
                {
                  "id": "legacy_1",
                  "name": "Legacy Custom",
                  "isBuiltIn": false,
                  "preferredLanguages": ["ml", "ta"],
                  "prioritizeIndianRegional": true,
                  "categories": ["Movies"],
                  "ecosystems": ["CLOUDSTREAM"],
                  "safetyPolicy": "STRICT_SAFE",
                  "includeLimitedCompatibility": true
                }
              ]
            }
        """.trimIndent()
        val migrated = SmartInstallerProfilesStore.decodeState(legacyJson, "0")
        val legacy = migrated.profiles.first { it.id == "legacy_1" }
        assertEquals("IN", legacy.countryCode)
        assertEquals(RegionalPriority.INDIA, legacy.regionalPriority)
        assertEquals(AdultContentPolicy.SAFE_ONLY, legacy.adultContentPolicy)
        assertEquals(setOf(SourceEcosystem.CLOUDSTREAM), legacy.ecosystems)
        assertTrue(legacy.autoSelectRepositories)
    }

    @Test
    fun profileAdultPoliciesAndMissingCategoryMetadataRules() {
        val profile18Plus = InstallerProfile(
            id = "p18",
            name = "18+ Profile",
            preferredLanguages = listOf("en"),
            categories = setOf("movies", "tv_series"),
            ecosystems = setOf(SourceEcosystem.CLOUDSTREAM),
            adultContentPolicy = AdultContentPolicy.INCLUDE_18_PLUS,
            safetyPolicy = SafetyPolicy.ALLOW_18_PLUS,
        )

        val safeMovie = ext("m1", "Safe Movie", SafetyClassification.SAFE, cats = listOf("Movies"))
        val adult18Series = ext("a18", "18+ Series", SafetyClassification.EIGHTEEN_PLUS, cats = listOf("TV"))
        val nsfwExt = ext("nsfw", "NSFW", SafetyClassification.NSFW, cats = listOf("Movies"))
        val unknownSafety = ext("unk", "Unknown", SafetyClassification.UNKNOWN, cats = listOf("Movies"))
        val missingCat = ext("nocat", "No Category", SafetyClassification.SAFE, cats = emptyList())
        val animeExcluded = ext("ani", "Anime", SafetyClassification.SAFE, cats = listOf("Anime"))

        val res = AutoSelectionEngine.autoSelectExtensions(
            extensions = listOf(safeMovie, adult18Series, nsfwExt, unknownSafety, missingCat, animeExcluded),
            profile = profile18Plus,
        )

        assertTrue(safeMovie.identity in res.autoSelectedIdentities)
        assertTrue(adult18Series.identity in res.autoSelectedIdentities)
        assertFalse(nsfwExt.identity in res.autoSelectedIdentities)
        assertFalse(unknownSafety.identity in res.autoSelectedIdentities)
        assertFalse(missingCat.identity in res.autoSelectedIdentities)
        assertFalse(animeExcluded.identity in res.autoSelectedIdentities)

        assertTrue(unknownSafety.identity in res.requiresReviewIdentities)
        assertTrue(missingCat.identity in res.requiresReviewIdentities)
        assertTrue(nsfwExt.identity in res.excludedIdentities)
        assertTrue(animeExcluded.identity in res.excludedIdentities)
    }

    @Test
    fun oneClickProfileDrivenAutoSetupPipelineEndToEnd() = runBlocking {
        val profile = InstallerProfile(
            id = "e2e",
            name = "India Movies",
            countryCode = "IN",
            preferredLanguages = listOf("ml", "en"),
            regionalPriority = RegionalPriority.INDIA,
            categories = setOf("movies"),
            ecosystems = setOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.MANGAYOMI),
            adultContentPolicy = AdultContentPolicy.SAFE_ONLY,
            safetyPolicy = SafetyPolicy.STRICT_SAFE,
        )

        val csRepo = repo("https://r.example/cs", "CS India", SourceEcosystem.CLOUDSTREAM, listOf("ml", "en"))
        val jsRepo = repo("https://r.example/js", "JS Manga", SourceEcosystem.MANGAYOMI, listOf("en"))
        val stremioRepo = repo("https://r.example/st", "Stremio", SourceEcosystem.STREMIO, listOf("en"))
        val adultRepo = repo("https://r.example/ad", "Adult", SourceEcosystem.CLOUDSTREAM, listOf("en"), adultOnly = true)

        val (repoSummary, selectedRepoUrls) = AutoSelectionEngine.autoSelectRepositories(
            repos = listOf(csRepo, jsRepo, stremioRepo, adultRepo),
            selectedEcosystems = profile.ecosystems,
            profile = profile,
        )
        assertEquals(2, repoSummary.autoSelected.size)
        assertFalse(SmartInstallerEngine.normalizeUrl(stremioRepo.url) in selectedRepoUrls)
        assertFalse(SmartInstallerEngine.normalizeUrl(adultRepo.url) in selectedRepoUrls)

        val reposToScan = listOf(csRepo, jsRepo, stremioRepo, adultRepo).filter {
            SmartInstallerEngine.normalizeUrl(it.url) in selectedRepoUrls
        }
        val discovered = AutoSelectionEngine.discoverExtensions(
            context = null,
            reposToScan = reposToScan,
            force = true,
            loader = { r ->
                when (r.url) {
                    csRepo.url -> Result.success(
                        listOf(
                            ext("cs_ml", "Malayalam Movies", SafetyClassification.SAFE, SourceEcosystem.CLOUDSTREAM, r.url, "ml", listOf("Movies")),
                            ext("cs_unk", "Unknown Source", SafetyClassification.UNKNOWN, SourceEcosystem.CLOUDSTREAM, r.url, "en", listOf("Movies")),
                        ),
                    )
                    else -> Result.success(
                        listOf(
                            ext("js_en", "EN Movies", SafetyClassification.SAFE, SourceEcosystem.MANGAYOMI, r.url, "en", listOf("Movies")),
                        ),
                    )
                }
            },
        )
        val flat = discovered.values.flatten()
        val autoExt = AutoSelectionEngine.autoSelectExtensions(flat, profile)
        val review = SmartInstallerEngine.buildReviewSummary(
            selectedItems = flat.filter { it.identity in autoExt.finalSelectedIdentities },
            approvedUnknownIdentities = emptySet(),
            policy = profile.safetyPolicy,
        )
        assertEquals(2, review.approvedToInstall.size)
        assertTrue(review.requiresReview.isEmpty())
    }

    @Test
    fun adultOnlyCategoriesKeepOnlyAdultReposAndExtensions() {
        assertTrue(InstallerCatalogs.CONTENT_CATEGORIES.any { it.id == "18_plus" && it.label == "18+" })
        assertTrue(InstallerCatalogs.CONTENT_CATEGORIES.any { it.id == "nsfw" && it.label == "NSFW" })
        assertTrue(InstallerCatalogs.isAdultOnlyCategorySelection(setOf("18_plus", "nsfw")))
        assertFalse(InstallerCatalogs.isAdultOnlyCategorySelection(setOf("18_plus", "movies")))

        val adultProfile = InstallerProfile(
            id = "adult_only_custom",
            name = "18+ & NSFW Only",
            countryCode = "US",
            preferredLanguages = listOf("en"),
            regionalPriority = RegionalPriority.INTERNATIONAL,
            categories = setOf("18_plus", "nsfw"),
            adultContentPolicy = AdultContentPolicy.COMPLETE,
            safetyPolicy = SafetyPolicy.ALLOW_ALL_WITH_REVIEW,
        )

        val safeRepo = repo("https://r.example/safe", "Safe Cinema", SourceEcosystem.CLOUDSTREAM, listOf("en"), adultOnly = false)
        val nsfwRepo = repo("https://r.example/nsfw", "Adult Hub", SourceEcosystem.CLOUDSTREAM, listOf("en"), adultOnly = true)

        val (repoSummary, selectedUrls) = AutoSelectionEngine.autoSelectRepositories(
            repos = listOf(safeRepo, nsfwRepo),
            selectedEcosystems = emptySet(),
            profile = adultProfile,
        )

        assertEquals(listOf(nsfwRepo), repoSummary.autoSelected.map { it.repo })
        assertTrue(repoSummary.excluded.any { it.repo == safeRepo })
        assertTrue(SmartInstallerEngine.normalizeUrl(nsfwRepo.url) in selectedUrls)
        assertFalse(SmartInstallerEngine.normalizeUrl(safeRepo.url) in selectedUrls)

        val safeMovieExt = ext("safe1", "Safe Movies", SafetyClassification.SAFE, cats = listOf("Movies"))
        val csNsfwExt = ext("nsfw1", "CS Adult", SafetyClassification.NSFW, cats = listOf("18+"))
        val mangaNsfwExt = ext(
            "nsfw2",
            "Manga Adult",
            SafetyClassification.NSFW,
            eco = SourceEcosystem.MANGAYOMI,
            cats = listOf("Manga"),
        )
        val eighteenPlusExt = ext("adult1", "Mature Drama", SafetyClassification.EIGHTEEN_PLUS, cats = listOf("TV Series"))

        val extSelection = AutoSelectionEngine.autoSelectExtensions(
            extensions = listOf(safeMovieExt, csNsfwExt, mangaNsfwExt, eighteenPlusExt),
            profile = adultProfile,
        )

        assertEquals(
            setOf(csNsfwExt.identity, mangaNsfwExt.identity, eighteenPlusExt.identity),
            extSelection.autoSelectedIdentities,
        )
        assertTrue(safeMovieExt.identity in extSelection.excludedIdentities)
    }

    private fun repo(
        url: String,
        name: String,
        eco: SourceEcosystem,
        languages: List<String>,
        adultOnly: Boolean = false,
    ) = SmartRepoItem(
        url = url,
        name = name,
        ecosystem = eco,
        developer = "Dev",
        description = "Repository",
        extensionCount = 2,
        compatibility = Compatibility.SUPPORTED,
        trust = TrustClassification.COMMUNITY,
        languages = languages,
        adultOnly = adultOnly,
    )

    private fun ext(
        id: String,
        name: String,
        safety: SafetyClassification,
        eco: SourceEcosystem = SourceEcosystem.CLOUDSTREAM,
        repoUrl: String = "https://r.example/cs",
        lang: String = "en",
        cats: List<String> = listOf("Movies"),
    ) = SmartExtensionItem(
        identity = SmartInstallerEngine.stableIdentity(eco, repoUrl, id),
        rawId = id,
        name = name,
        ecosystem = eco,
        repoUrl = repoUrl,
        repoName = "Repo",
        version = "1",
        language = lang,
        normalizedLanguage = SafetyClassifier.normalizeLanguage(lang),
        categories = cats,
        safety = SafetyResult(safety, "Test"),
        compatibility = Compatibility.SUPPORTED,
        trust = TrustClassification.COMMUNITY,
    )
}
