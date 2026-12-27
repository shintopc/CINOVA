package com.shintopc.cinova.sources

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.javascript.JsModule
import com.shintopc.cinova.sources.javascript.JsRuntimeEngine
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.sources.repository.InstalledPluginLoader
import com.shintopc.cinova.sources.repository.InstalledPluginRecord
import com.shintopc.cinova.sources.repository.ScriptRepositoryManager
import com.shintopc.cinova.sources.servers.JellyfinEmbyClient
import com.shintopc.cinova.sources.servers.PlexHomeClient
import com.shintopc.cinova.sources.servers.WebDavClient
import com.shintopc.cinova.sources.torrent.TorrentCategory
import com.shintopc.cinova.sources.torrent.TorrentResultItem
import com.shintopc.cinova.sources.torrent.TorrentSearchEngine
import com.shintopc.cinova.sources.torrent.TorrentSearchProvider
import com.shintopc.cinova.storage.AppPaths
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class Milestone2CoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `plugin loader verifies sha256 and registers valid plugin into orchestrator`() {
        val data = File(temp.root, "CINOVA").apply { mkdirs() }
        val paths = AppPaths(data, File(data, "cache")).ensureDirectories()
        val mgr = ScriptRepositoryManager(paths)
        val fakeRuntime = object : JsRuntimeEngine {
            override val engineName = "Fake"
            override val engineVersion = "1"
            override suspend fun call(storeName: String, modules: List<JsModule>, entry: String, fn: String, argsJson: String, invoker: String, globals: Map<String, String>, preludes: List<String>, timeoutMs: Long) = "[]"
            override fun diagnostics() = emptyMap<String, String>()
            override fun shutdown() = Unit
        }

        val goodRec = InstalledPluginRecord("https://repo.example/r.json", CinovaEcosystem.NUVIO, "good", "Good Nuvio", "1.0")
        val goodFile = File(mgr.pluginDir(goodRec), "scraper.js").apply { writeText("exports.getStreams = async () => [];") }
        mgr.registerPlugin(goodRec.copy(sha256Hashes = mapOf("scraper.js" to sha(goodFile.readBytes()))))

        val badRec = InstalledPluginRecord("https://repo.example/r.json", CinovaEcosystem.NUVIO, "bad", "Tampered", "1.0")
        File(mgr.pluginDir(badRec), "scraper.js").apply { writeText("tampered") }
        mgr.registerPlugin(badRec.copy(sha256Hashes = mapOf("scraper.js" to "0000")))

        val orch = CinovaSourceOrchestrator()
        // Milestone 2.9: newly installed plugins must remain disabled by default.
        val initialReport = InstalledPluginLoader(mgr, fakeRuntime).syncInto(orch)
        assertEquals(0, initialReport.loadedIds.size)
        assertEquals(0, orch.activeSources().size)

        // Explicitly enable both to verify SHA-256 pass/fail behavior.
        mgr.setPluginEnabled(goodRec.key, true)
        mgr.setPluginEnabled(badRec.key, true)
        val report = InstalledPluginLoader(mgr, fakeRuntime).syncInto(orch)
        assertEquals(1, report.loadedIds.size)
        assertEquals(1, report.failed.size)
        assertEquals(1, orch.activeSources().size)
    }

    @Test
    fun `torrent engine filters invalid magnets isolates failures and respects toggles`() = runTest {
        val good = object : TorrentSearchProvider {
            override val id = "good"
            override val name = "Good"
            override suspend fun search(query: String, category: TorrentCategory) = listOf(
                TorrentResultItem("Valid", "magnet:?xt=urn:btih:abc123", id, name, "1.2 GB", seeders = 50),
                TorrentResultItem("Invalid", "http://not-magnet", id, name, "1 GB", seeders = 100),
            )
        }
        val failing = object : TorrentSearchProvider {
            override val id = "bad"
            override val name = "Bad"
            override suspend fun search(query: String, category: TorrentCategory): List<TorrentResultItem> = error("down")
        }
        val engine = TorrentSearchEngine(listOf(good, failing))
        val batch = engine.search("dune")
        assertEquals(1, batch.items.size)
        assertEquals("Valid", batch.items.first().title)
        assertEquals(1, batch.errors.size)

        engine.setEnabled("good", false)
        assertTrue(engine.search("dune").items.isEmpty())
    }

    @Test
    fun `jellyfin plex and webdav clients parse responses via MockWebServer`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(MockResponse(body = """{"AccessToken":"tok123","User":{"Id":"u1"}}""", headers = headersOf("Content-Type", "application/json")))
            server.enqueue(MockResponse(body = """{"Items":[{"Id":"m1","Name":"Movie A","Type":"Movie","ProductionYear":2026}]}""", headers = headersOf("Content-Type", "application/json")))
            server.enqueue(MockResponse(body = """{"MediaContainer":{"Metadata":[{"ratingKey":"p1","title":"Plex Film","type":"movie","year":2025,"Media":[{"Part":[{"key":"/library/parts/1/file.mkv"}]}]}]}}""", headers = headersOf("Content-Type", "application/json")))
            server.enqueue(MockResponse(body = """<html><body><a href="movie.mkv">movie.mkv</a><a href="notes.txt">notes.txt</a><a href="sub/">sub/</a></body></html>""", headers = headersOf("Content-Type", "text/html")))
            server.start()
            val base = server.url("/").toString().trimEnd('/')

            val jf = JellyfinEmbyClient(http)
            val session = jf.authenticate(base, "user", "pass").getOrThrow()
            val jfItems = jf.searchItems(base, session, "Movie").getOrThrow()
            assertEquals(1, jfItems.size)
            assertTrue(jfItems.first().streamUrl!!.contains("api_key=tok123"))

            val plex = PlexHomeClient(http)
            val plexItems = plex.search(base, "ptok", "Film").getOrThrow()
            assertEquals(1, plexItems.size)
            assertTrue(plexItems.first().streamUrl!!.contains("X-Plex-Token=ptok"))

            val dav = WebDavClient(http)
            val davItems = dav.list("$base/").getOrThrow()
            assertEquals(2, davItems.size) // sub/ + movie.mkv (notes.txt filtered out)
        }
    }
}
