package com.shintopc.cinova.sources.javascript

import com.shintopc.cinova.sources.ecosystem.NuvioCinovaSource
import com.shintopc.cinova.sources.ecosystem.SkyStreamCinovaSource
import com.shintopc.cinova.sources.ecosystem.VegaCinovaSource
import com.shintopc.cinova.sources.ecosystem.ZangetsuCinovaSource
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GraalJsRuntimeAndAdaptersTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `executes nuvio vega zangetsu skystream and security checks in GraalJS`() = runTest {
        val runtime = GraalJsRuntimeEngine(
            httpClient = GraalJsRuntimeEngine.defaultHttpClient(enforcePublicOnly = false),
            enforcePublicOnly = false,
        )
        try {
            MockWebServer().use { server ->
                server.enqueue(
                    MockResponse(
                        body = """{"streams":[{"name":"Fixture","url":"https://cdn.example/video.m3u8","quality":"1080p"}]}""",
                        headers = okhttp3.Headers.headersOf("Content-Type", "application/json"),
                    ),
                )
                server.start()
                val url = server.url("/nuvio").toString()

                // 1. Nuvio axios.get + cheerio + crypto-js contract (verifies exact rawRequest arg layout fix!)
                val nuvio = NuvioCinovaSource(
                    id = "test_nuvio",
                    name = "Test Nuvio",
                    scraperCode = """
                        const axios = require("axios");
                        const cheerio = require("cheerio");
                        const CryptoJS = require("crypto-js");
                        module.exports = {
                          getStreams: async function(tmdbId, mediaType, season, episode) {
                            const res = await axios.get("$url");
                            const $ = cheerio.load("<div><span>ok</span></div>");
                            const h = CryptoJS.SHA256("cinova").toString();
                            return res.data.streams.map(s => ({...s, note: $("span").text() + ":" + h.slice(0,4)}));
                          }
                        };
                    """.trimIndent(),
                    runtime = runtime,
                )
                val nuvioStreams = nuvio.getStreams("1234", CinovaMediaType.SERIES, 1, 2)
                assertEquals(1, nuvioStreams.size)
                assertEquals("https://cdn.example/video.m3u8", nuvioStreams.first().url)
            }

            // 2. Vega 5-file CommonJS
            val vega = VegaCinovaSource(
                id = "test_vega",
                name = "Test Vega",
                moduleCodes = mapOf(
                    "catalog.js" to "exports.catalog = async () => [{title:'Top', filter:'top'}];",
                    "posts.js" to "exports.getSearchPosts = async (a) => [{title: a.searchQuery, link:'https://v.example/1'}];",
                    "meta.js" to "exports.getMeta = async (a) => ({title:'MetaTitle', synopsis:'Syn', type:'movie'});",
                    "episodes.js" to "exports.getEpisodes = async () => [{title:'Ep 1', link:'https://v.example/ep1'}];",
                    "stream.js" to "exports.getStream = async () => [{server:'S1', link:'https://v.example/s.m3u8', type:'m3u8'}];",
                ),
                runtime = runtime,
            )
            assertEquals(1, vega.search(CinovaSearchQuery("Hero")).size)
            assertEquals(1, vega.getStreams("https://v.example/ep1", CinovaMediaType.MOVIE).size)

            // 3. Zangetsu
            val zangetsu = ZangetsuCinovaSource(
                id = "test_z",
                name = "Test Zangetsu",
                providerCode = "function getVideoSources(url) { return [{url: url + '/play.m3u8', quality: '720p'}]; }",
                runtime = runtime,
            )
            val zStreams = zangetsu.getStreams("https://z.example", CinovaMediaType.MOVIE)
            assertEquals(1, zStreams.size)
            assertEquals("720p", zStreams.first().quality)

            // 4. SkyStream .sky archive via SafeZip
            val skyFile = temp.newFile("sample.sky")
            ZipOutputStream(skyFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("plugin.json"))
                zos.write("""{"name":"SkyTest","language":"en"}""".toByteArray())
                zos.putNextEntry(ZipEntry("plugin.js"))
                zos.write("""function search(q, cb) { cb({success: true, data: [{title: q, url: "https://sky.example/1"}]}); }""".toByteArray())
            }
            val sky = SkyStreamCinovaSource.fromSkyArchive("sky1", skyFile, runtime)
            assertEquals(1, sky.search(CinovaSearchQuery("Solaris")).size)

            // 5. Security: Java.type blocked & infinite loop cancelled
            val javaErr = runCatching {
                runtime.call("sec1", listOf(JsModule("m", "exports.f = async () => Java.type('java.lang.Runtime');")), "m", "f", "{}")
            }.exceptionOrNull()
            assertTrue(javaErr is JsRuntimeException)

            val timeoutErr = runCatching {
                runtime.call("sec2", listOf(JsModule("m", "while(true){}", raw = true)), "m", "f", "{}", timeoutMs = 250L)
            }.exceptionOrNull()
            assertTrue(timeoutErr is JsRuntimeException)
        } finally {
            runtime.shutdown()
        }
    }
}
