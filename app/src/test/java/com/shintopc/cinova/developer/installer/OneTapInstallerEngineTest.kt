/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class OneTapInstallerEngineTest {

    @Before
    fun reset() {
        OneTapInstallerEngine.clearManifest()
    }

    private fun fullCapabilities(): List<EcosystemCapability> =
        SourceEcosystem.entries
            .filter { it != SourceEcosystem.UNSUPPORTED }
            .map { eco ->
                EcosystemCapability(
                    ecosystem = eco,
                    runtimeAvailable = true,
                    featureFlagEnabled = true,
                    managerAvailable = true,
                    discoveryCapable = true,
                    installCapable = true,
                    overallStatus = Compatibility.SUPPORTED,
                )
            }

    private fun repo(
        url: String,
        name: String,
        eco: SourceEcosystem,
        langs: List<String> = listOf("en", "ml"),
        isAdded: Boolean = false,
        adultOnly: Boolean = false,
    ) = SmartRepoItem(
        url = url,
        name = name,
        ecosystem = eco,
        developer = "Test",
        description = "Test repository",
        extensionCount = 2,
        compatibility = eco.defaultCompatibility,
        trust = TrustClassification.OFFICIAL,
        languages = langs,
        isAdded = isAdded,
        adultOnly = adultOnly,
    )

    private fun ext(
        id: String,
        name: String,
        eco: SourceEcosystem,
        repoUrl: String,
        lang: String = "ml",
        cats: List<String> = listOf("Movies"),
        safety: SafetyClassification = SafetyClassification.SAFE,
        installed: Boolean = false,
    ) = SmartExtensionItem(
        identity = SmartInstallerEngine.stableIdentity(eco, repoUrl, id),
        rawId = id,
        name = name,
        ecosystem = eco,
        repoUrl = repoUrl,
        repoName = "Repo",
        version = "1.0",
        language = lang,
        normalizedLanguage = SafetyClassifier.normalizeLanguage(lang),
        categories = cats,
        safety = SafetyResult(safety, "test"),
        compatibility = Compatibility.SUPPORTED,
        trust = TrustClassification.OFFICIAL,
        installed = installed,
    )

    @Test
    fun skystreamAndNuvioDefaultCompatibilityIsSupported() {
        assertEquals(Compatibility.SUPPORTED, SourceEcosystem.SKYSTREAM.defaultCompatibility)
        assertEquals(Compatibility.SUPPORTED, SourceEcosystem.NUVIO.defaultCompatibility)
    }

    @Test
    fun preflightBlocksOfflineAndDeduplicatesRepositories() {
        val profile = InstallerProfile.indiaSafe()
        val repos = listOf(
            repo("https://a.example/repo.json", "Repo A", SourceEcosystem.CLOUDSTREAM),
            repo("https://a.example/repo.json/", "Repo A Dup", SourceEcosystem.CLOUDSTREAM),
        )
        val offlineManifest = OneTapInstallerEngine.prepareOneTapManifest(
            profile = profile,
            allRepos = repos,
            capabilities = fullCapabilities(),
            online = false,
            urlValidator = { true },
        )
        assertEquals(OneTapRunPhase.FAILED, offlineManifest.phase)
        assertTrue(offlineManifest.preflightIssues.any { it.code == "OFFLINE" && it.severity == PreflightSeverity.BLOCKER })
        assertEquals(1, offlineManifest.repos.size)
    }

    @Test
    fun oneTapRunsRepoInstallBeforeExtensionDiscoveryAndVerifiesCompletion() = runBlocking {
        val profile = InstallerProfile(
            id = "custom_1",
            name = "Full Multi",
            countryCode = "IN",
            preferredLanguages = listOf("ml", "en"),
            regionalPriority = RegionalPriority.INDIA,
            ecosystems = setOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.SKYSTREAM, SourceEcosystem.NUVIO),
            categories = setOf("movies"),
            adultContentPolicy = AdultContentPolicy.SAFE_ONLY,
        )
        val r1 = repo("https://cs.example/repo.json", "CS Repo", SourceEcosystem.CLOUDSTREAM)
        val r2 = repo("https://sky.example/repo.json", "Sky Repo", SourceEcosystem.SKYSTREAM)
        val r3 = repo("https://nuv.example/manifest.json", "Nuvio Repo", SourceEcosystem.NUVIO)

        val events = mutableListOf<String>()
        val manifest = OneTapInstallerEngine.runOneTapInstall(
            context = null,
            profile = profile,
            allReposOverride = listOf(r1, r2, r3),
            capabilitiesOverride = fullCapabilities(),
            onlineOverride = true,
            urlValidator = { true },
            repoInstaller = { r ->
                events += "repo:${r.name}"
                Result.success(Unit)
            },
            extensionDiscoverer = { r ->
                events += "discover:${r.name}"
                Result.success(
                    listOf(
                        ext("e1", "SafeML", r.ecosystem, r.url, lang = "ml", cats = listOf("Movies"), safety = SafetyClassification.SAFE),
                        ext("e2", "Adult18", r.ecosystem, r.url, lang = "ml", cats = listOf("Movies"), safety = SafetyClassification.EIGHTEEN_PLUS),
                        ext("e3", "UnknownExt", r.ecosystem, r.url, lang = "ml", cats = listOf("Movies"), safety = SafetyClassification.UNKNOWN),
                    ),
                )
            },
            extensionInstaller = { e ->
                events += "install:${e.repoUrl}:${e.rawId}"
                Result.success(Unit)
            },
            extensionVerifier = { true },
        )

        assertTrue(manifest.canShowFinalSuccess)
        assertEquals(OneTapRunPhase.COMPLETED, manifest.phase)
        assertEquals(3, manifest.completedRepos)
        assertEquals(0, manifest.failedRepos)
        assertEquals(3, manifest.installedExtensions)
        assertEquals(1f, manifest.overallFraction, 0.001f)
        // Verify Phase A -> Phase B order for each repository
        assertTrue(events.indexOf("repo:CS Repo") < events.indexOf("discover:CS Repo"))
        assertTrue(events.indexOf("discover:CS Repo") < events.indexOf("install:https://cs.example/repo.json:e1"))
    }

    @Test
    fun failedRepoDoesNotStartExtensionPhaseAndAllowsTargetedRetry() = runBlocking {
        val profile = InstallerProfile.indiaSafe()
        val r1 = repo("https://fail.example/repo.json", "Failing Repo", SourceEcosystem.CLOUDSTREAM)
        val r2 = repo("https://ok.example/repo.json", "Healthy Repo", SourceEcosystem.SKYSTREAM)

        val repoAttempts = AtomicInteger(0)
        val discoveredRepos = mutableListOf<String>()

        val firstRun = OneTapInstallerEngine.runOneTapInstall(
            context = null,
            profile = profile,
            allReposOverride = listOf(r1, r2),
            capabilitiesOverride = fullCapabilities(),
            onlineOverride = true,
            urlValidator = { true },
            repoInstaller = { r ->
                if (r.url == r1.url && repoAttempts.incrementAndGet() <= 2) {
                    Result.failure(IOException("Temporary timeout"))
                } else {
                    Result.success(Unit)
                }
            },
            extensionDiscoverer = { r ->
                discoveredRepos += r.url
                Result.success(listOf(ext("e1", "Ext1", r.ecosystem, r.url)))
            },
            extensionInstaller = { Result.success(Unit) },
            extensionVerifier = { true },
        )

        assertFalse(firstRun.canShowFinalSuccess)
        assertEquals(OneTapRunPhase.COMPLETED_WITH_ISSUES, firstRun.phase)
        assertEquals(1, firstRun.failedRepos)
        assertEquals(1, firstRun.completedRepos)
        assertFalse("Failed repo must not enter Phase B", r1.url in discoveredRepos)

        val retryRun = OneTapInstallerEngine.retryFailed(
            context = null,
            profile = profile,
            allReposOverride = listOf(r1, r2),
            repoInstaller = { Result.success(Unit) },
            extensionDiscoverer = { r ->
                discoveredRepos += r.url
                Result.success(listOf(ext("e1", "Ext1", r.ecosystem, r.url)))
            },
            extensionInstaller = { Result.success(Unit) },
            extensionVerifier = { true },
        )

        assertTrue(retryRun.canShowFinalSuccess)
        assertEquals(OneTapRunPhase.COMPLETED, retryRun.phase)
        assertEquals(2, retryRun.completedRepos)
        assertEquals(2, retryRun.installedExtensions)
    }

    @Test
    fun unverifiedExtensionInstallIsMarkedFailedNotInstalled() = runBlocking {
        val profile = InstallerProfile.indiaSafe()
        val r1 = repo("https://ok.example/repo.json", "Repo", SourceEcosystem.CLOUDSTREAM, isAdded = true)

        val manifest = OneTapInstallerEngine.runOneTapInstall(
            context = null,
            profile = profile,
            allReposOverride = listOf(r1),
            capabilitiesOverride = fullCapabilities(),
            onlineOverride = true,
            urlValidator = { true },
            repoInstaller = { Result.success(Unit) },
            extensionDiscoverer = { r -> Result.success(listOf(ext("e1", "UnverifiedExt", r.ecosystem, r.url))) },
            extensionInstaller = { Result.success(Unit) },
            extensionVerifier = { false },
        )

        assertFalse(manifest.canShowFinalSuccess)
        assertEquals(OneTapRunPhase.COMPLETED_WITH_ISSUES, manifest.phase)
        assertEquals(0, manifest.installedExtensions)
        assertEquals(1, manifest.failedExtensions)
    }

    @Test
    fun manifestSerializationRoundTripPreservesState() {
        val m = InstallationManifest(
            runId = "run123",
            profileId = "p1",
            profileName = "India Safe",
            profileSummary = "India · ML, EN",
            phase = OneTapRunPhase.COMPLETED,
            startedAt = 100L,
            finishedAt = 200L,
            selectedEcosystems = listOf(SourceEcosystem.CLOUDSTREAM, SourceEcosystem.SKYSTREAM),
            verifiedComplete = true,
            repos = listOf(
                ManifestRepoOp(
                    repoUrl = "https://a.example/repo.json",
                    repoName = "Repo A",
                    ecosystem = SourceEcosystem.CLOUDSTREAM,
                    alreadyAdded = false,
                    operationType = "ADD_AND_SYNC",
                    status = RepoInstallPhaseStatus.COMPLETED,
                    progressFraction = 1f,
                    discoveredCount = 5,
                    eligibleCount = 3,
                    installedExtensionCount = 3,
                ),
            ),
        )
        val decoded = OneTapInstallerEngine.decodeManifest(OneTapInstallerEngine.encodeManifest(m))
        assertEquals(m.runId, decoded.runId)
        assertEquals(m.phase, decoded.phase)
        assertTrue(decoded.canShowFinalSuccess)
        assertEquals(1, decoded.repos.size)
        assertEquals(3, decoded.repos.first().installedExtensionCount)
    }

    @Test
    fun cancellationSetsCancelledPhase() = runBlocking {
        val profile = InstallerProfile.indiaSafe()
        val r1 = repo("https://ok.example/repo.json", "Repo", SourceEcosystem.CLOUDSTREAM)
        var threw = false
        try {
            OneTapInstallerEngine.runOneTapInstall(
                context = null,
                profile = profile,
                allReposOverride = listOf(r1),
                capabilitiesOverride = fullCapabilities(),
                onlineOverride = true,
                urlValidator = { true },
                repoInstaller = { throw CancellationException("User cancelled") },
            )
        } catch (_: CancellationException) {
            threw = true
        }
        assertTrue(threw)
        assertEquals(OneTapRunPhase.CANCELLED, OneTapInstallerEngine.manifest.value.phase)
        assertFalse(OneTapInstallerEngine.manifest.value.canShowFinalSuccess)
    }
}
