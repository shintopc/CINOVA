package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.HttpResponse
import com.shintopc.cinova.network.NetworkResult
import com.shintopc.cinova.sources.javascript.JsModule
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.storage.AppPaths
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScriptRepoSyncTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testPaths(): AppPaths {
        val data = tempFolder.newFolder("data")
        val cache = tempFolder.newFolder("cache")
        return AppPaths(data, cache)
    }

    private fun fakeHttp(routes: Map<String, Pair<Int, String>>): HttpClientProvider = object : HttpClientProvider {
        override suspend fun execute(request: HttpRequest): NetworkResult<HttpResponse> {
            val (code, body) = routes[request.url] ?: (404 to "Not Found")
            return NetworkResult.Success(
                HttpResponse(
                    url = request.url,
                    code = code,
                    message = if (code in 200..299) "OK" else "Error",
                    headers = emptyMap(),
                    body = body.toByteArray(Charsets.UTF_8),
                ),
            )
        }
        override fun clearCookies() = Unit
    }

    @Test
    fun `parses Nuvio Vega Zangetsu SkyStream CloudStream and Hikari manifests accurately`() {
        val nuvioObj = RepoManifestParser.parse(
            """{"name":"Nuvio Repo","scrapers":[{"id":"s1","name":"Scraper One","version":"1.2","filename":"providers/s1.js","supportedTypes":["movie"],"enabled":true}]}""",
            "https://example.com/nuvio/manifest.json",
        )!!
        assertEquals(CinovaEcosystem.NUVIO, nuvioObj.ecosystem)
        assertEquals(1, nuvioObj.plugins.size)
        assertEquals("https://example.com/nuvio/providers/s1.js", nuvioObj.plugins.single().files["scraper.js"])

        val nuvioArr = RepoManifestParser.parse(
            """[{"id":"s2","name":"Bare Scraper","version":"2.0","filename":"./s2.js"}]""",
            "https://example.com/nuvio/manifest.json",
        )!!
        assertEquals(CinovaEcosystem.NUVIO, nuvioArr.ecosystem)
        assertEquals("https://example.com/nuvio/s2.js", nuvioArr.plugins.single().files["scraper.js"])

        val vega = RepoManifestParser.parse(
            """[{"display_name":"Vega Demo","value":"vegademo","version":"1.0","type":"movie"}]""",
            "https://example.com/vega/manifest.json",
        )!!
        assertEquals(CinovaEcosystem.VEGA, vega.ecosystem)
        assertEquals("https://example.com/vega/dist/vegademo/catalog.js", vega.plugins.single().files["catalog.js"])

        val zangetsu = RepoManifestParser.parse(
            """{"name":"Z Repo","sources":[{"id":"z1","name":"Z Source","version":"1.1","type":"movie","lang":"en","file":"src/z1.js"}]}""",
            "https://example.com/z/index.json",
        )!!
        assertEquals(CinovaEcosystem.ZANGETSU, zangetsu.ecosystem)
        assertEquals("https://example.com/z/src/z1.js", zangetsu.plugins.single().files["provider.js"])

        val cs = RepoManifestParser.parse(
            """{"name":"CS Repo","manifestVersion":1,"pluginLists":["https://example.com/cs/plugins.json"]}""",
            "https://example.com/cs/repo.json",
        )!!
        assertEquals(CinovaEcosystem.CLOUDSTREAM, cs.ecosystem)

        val hikari = RepoManifestParser.parse(
            """{"name":"Hikari","plugins":[{"name":"H1","url":"h1.hiki","version":"1.0"}]}""",
            "https://example.com/hikari/repo.json",
        )!!
        assertEquals(CinovaEcosystem.HIKARI, hikari.ecosystem)
        assertEquals(
            CandidateCompatibility.UNSUPPORTED_BINARY,
            SmartInstallerCore.classify(hikari.plugins.single().toInstallerCandidate(), emptySet()),
        )

        assertNull(RepoManifestParser.parse("not json at all", "https://example.com/bad"))
    }

    @Test
    fun `syncs Nuvio repo caches results respects default-deny installs plugin and loads on enable`() = runTest {
        val manifestUrl = "https://example.com/nuvio/manifest.json"
        val scraperUrl = "https://example.com/nuvio/demo.js"
        val scraperJs = "module.exports = { getStreams: function() { return []; } };"
        val http = fakeHttp(
            mapOf(
                manifestUrl to (
                    200 to """{
                        "name": "Test Nuvio",
                        "scrapers": [
                            {"id": "demo", "name": "Demo Scraper", "version": "1.0.0", "filename": "demo.js"},
                            {"id": "demo", "name": "Demo Scraper", "version": "1.0.0", "filename": "demo.js"}
                        ]
                    }"""
                ),
                scraperUrl to (200 to scraperJs),
            ),
        )

        val paths = testPaths()
        val mgr = ScriptRepositoryManager(paths)
        val sync = ScriptRepoSynchronizer(
            paths = paths,
            repositoryManager = mgr,
            httpClientProvider = { http },
            enforcePublicHttps = false,
        )

        val repo = mgr.addRepository(manifestUrl, "Test Nuvio", CinovaEcosystem.NUVIO)

        // Disabled ecosystem must NOT sync
        val blocked = sync.refreshAll(listOf(repo), isEcosystemEnabled = { false })
        assertEquals(1, blocked.size)
        assertFalse(blocked.single().success)
        assertTrue(blocked.single().error.orEmpty().contains("disabled", ignoreCase = true))

        // Enabled ecosystem syncs and deduplicates duplicates
        val results = sync.refreshAll(listOf(repo), isEcosystemEnabled = { true })
        assertEquals(1, results.size)
        assertTrue(results.single().success)
        assertEquals(1, results.single().plugins.size)

        // Cache survives reload
        val reloadedSync = ScriptRepoSynchronizer(paths, mgr, { http }, enforcePublicHttps = false)
        assertEquals(1, reloadedSync.availablePlugins().size)

        // Install leaves plugin DISABLED (default-deny)
        val entry = reloadedSync.availablePlugins().single()
        val installed = reloadedSync.installExtension(entry).getOrThrow()
        assertFalse(installed.enabled)
        assertEquals(CinovaSourceStatus.DISABLED, installed.status)
        assertTrue(mgr.verifyPluginIntegrity(installed))

        // Persists as disabled after reload
        val reloadedMgr = ScriptRepositoryManager(paths)
        val persisted = reloadedMgr.listPlugins().single()
        assertFalse(persisted.enabled)

        // Enable and sync into orchestrator
        assertTrue(reloadedMgr.setPluginEnabled(persisted.key, true))
        val fakeRuntime = object : JsRuntimeEngine {
            override val engineName = "FakeJS"
            override val engineVersion = "1.0"
            override suspend fun call(
                storeName: String,
                modules: List<JsModule>,
                entry: String,
                fn: String,
                argsJson: String,
                invoker: String,
                globals: Map<String, String>,
                preludes: List<String>,
                timeoutMs: Long,
            ): String = "[]"
            override fun diagnostics(): Map<String, String> = emptyMap()
            override fun shutdown() = Unit
        }
        val loader = InstalledPluginLoader(reloadedMgr, fakeRuntime)
        val orch = CinovaSourceOrchestrator()
        val report = loader.syncInto(orch)
        assertEquals(1, report.loadedIds.size)
        assertNotNull(orch.activeSources().singleOrNull())
    }

    @Test
    fun `handles HTTP failure and SkyStream child plugin lists cleanly`() = runTest {
        val base = "https://example.com/sky/"
        val http = fakeHttp(
            mapOf(
                "${base}repo.json" to (200 to """{"name":"Sky Repo","id":"sky_test","pluginLists":["${base}plugins.json"]}"""),
                "${base}plugins.json" to (200 to """[{"packageName":"com.test.sky","name":"Sky Demo","version":"1","url":"${base}demo.sky","languages":["english"]}]"""),
            ),
        )

        val paths = testPaths()
        val mgr = ScriptRepositoryManager(paths)
        val sync = ScriptRepoSynchronizer(paths, mgr, { http }, enforcePublicHttps = false)

        val skyRepo = mgr.addRepository("${base}repo.json", "Sky Repo", CinovaEcosystem.SKYSTREAM)
        val badRepo = mgr.addRepository("${base}missing.json", "Bad Repo", CinovaEcosystem.NUVIO)

        val results = sync.refreshAll(listOf(skyRepo, badRepo))
        assertTrue(results[0].success)
        assertEquals(1, results[0].plugins.size)
        assertEquals("english", results[0].plugins.single().language)

        assertFalse(results[1].success)
        assertTrue(results[1].error.orEmpty().contains("404"))
    }
}
