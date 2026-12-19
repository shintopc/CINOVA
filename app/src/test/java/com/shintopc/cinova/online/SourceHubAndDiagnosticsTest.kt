/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.UniversalAdd
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.ecosystem.RepoFormats
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceHubAndDiagnosticsTest {
    @After
    fun tearDown() {
        SourceHub.remove("test-bridge")
        SearchDiagnostics.clear()
        ExtensionSpeed.resetForTest()
    }

    @Test
    fun sourceHubEcosystemSurvivesNameRenameAndCleansUpOnRemove() {
        val api = object : MainAPI() {
            override var name = "SharedName"
            override var mainUrl = "https://example.org"
        }
        SourceHub.publishVideo("test-bridge", SourceHub.Ecosystem.HIKARI, listOf(api))
        assertEquals(SourceHub.Ecosystem.HIKARI, SourceHub.ecosystemOf(api))

        // Simulate ExtensionManager.uniqueNames() mutating api.name on collision.
        api.name = "SharedName · Repo B"
        assertEquals(SourceHub.Ecosystem.HIKARI, SourceHub.ecosystemOf(api))

        SourceHub.remove("test-bridge")
        assertEquals(SourceHub.Ecosystem.CLOUDSTREAM, SourceHub.ecosystemOf(api))
    }

    @Test
    fun searchDiagnosticsClassifiesProviderHealth() {
        SearchDiagnostics.clear()
        assertEquals(SearchDiagnostics.ProviderStatus.NOT_TESTED, SearchDiagnostics.statusOf("Alpha", speedStat = null))
        assertEquals(SearchDiagnostics.ProviderStatus.DISABLED, SearchDiagnostics.statusOf("Alpha", enabled = false))
        assertEquals(SearchDiagnostics.ProviderStatus.NOT_INSTALLED, SearchDiagnostics.statusOf("Alpha", installed = false))
        assertEquals(SearchDiagnostics.ProviderStatus.INCOMPATIBLE, SearchDiagnostics.statusOf("Alpha", incompatible = true))

        SearchDiagnostics.recordRaw(
            SearchDiagnostics.Entry("Alpha", "CloudStream", 100L, 450L, 350L, 12, timedOut = false, error = null, cacheHit = false, cancelled = false),
        )
        assertEquals(SearchDiagnostics.ProviderStatus.WORKING, SearchDiagnostics.statusOf("Alpha"))

        SearchDiagnostics.recordRaw(
            SearchDiagnostics.Entry("SlowExt", "Vega", 100L, 8_100L, 8_000L, 3, timedOut = false, error = null, cacheHit = false, cancelled = false),
        )
        assertEquals(SearchDiagnostics.ProviderStatus.SLOW, SearchDiagnostics.statusOf("SlowExt"))

        SearchDiagnostics.recordRaw(
            SearchDiagnostics.Entry("TimedOutExt", "Hikari", 100L, 25_100L, 25_000L, 0, timedOut = true, error = "Timed out", cacheHit = false, cancelled = false),
        )
        assertEquals(SearchDiagnostics.ProviderStatus.TIMEOUT, SearchDiagnostics.statusOf("TimedOutExt"))

        SearchDiagnostics.recordRaw(
            SearchDiagnostics.Entry("FailedExt", "Zangetsu", 100L, 500L, 400L, 0, timedOut = false, error = "HTTP 500", cacheHit = false, cancelled = false),
        )
        assertEquals(SearchDiagnostics.ProviderStatus.FAILED, SearchDiagnostics.statusOf("FailedExt"))
    }

    @Test
    fun ecosystemRegistryStateRoundTripsDisabledRepos() {
        val state = EcosystemRegistry.State(
            repos = listOf(EcosystemRegistry.Repo("https://example.org/repo.json", SourceHub.Ecosystem.HIKARI, "Hikari", 1000L)),
            installed = emptyList(),
            disabledRepos = setOf("https://example.org/repo.json"),
        )
        val encoded = EcosystemRegistry.encode(state)
        val decoded = EcosystemRegistry.decode(encoded)
        assertEquals(setOf("https://example.org/repo.json"), decoded.disabledRepos)
    }

    @Test
    fun universalAddSniffsHikariAndZangetsuRepos() {
        val hikari = """{"name":"H","plugins":[{"name":"P","url":"https://e/p.hiki"}]}""".toByteArray()
        val zangetsu = """{"name":"Z","sources":[{"id":"s1","name":"S","file":"https://e/s.js"}]}""".toByteArray()
        assertEquals(UniversalAdd.Kind.HIKARI_REPO, UniversalAdd.sniff("https://e/repo.json", hikari))
        assertEquals(UniversalAdd.Kind.ZANGETSU_REPO, UniversalAdd.sniff("https://e/index.json", zangetsu))
        assertFalse(UniversalAdd.Kind.HIKARI_REPO.notYet)
        assertFalse(UniversalAdd.Kind.ZANGETSU_REPO.notYet)
    }
}
