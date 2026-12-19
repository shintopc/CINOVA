/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.ecosystem

import com.hikari.ext.HikariCatalog
import com.hikari.ext.HikariEpisode
import com.hikari.ext.HikariMedia
import com.hikari.ext.HikariMediaType
import com.hikari.ext.HikariProvider
import com.hikari.ext.HikariStream
import com.hikari.ext.HikariSubtitle
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.shintopc.cinova.sources.SourceHub
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HikariAdapterTest {
    private val installedPlugin = EcosystemRegistry.Installed(
        repoUrl = "https://hikari.example/repo.json",
        ecosystem = SourceHub.Ecosystem.HIKARI,
        id = "test_hikari",
        name = "Test Hikari",
        version = "1.0.0",
        lang = "en",
        hashes = emptyMap(),
    )

    private class FakeHikariProvider(var failWith: Throwable? = null) : HikariProvider {
        override val id = "fake"
        override val name = "Fake Hikari"
        override val mainUrl = "https://hikari.example"

        override fun catalogs() = listOf(HikariCatalog("movies", "Popular Movies", HikariMediaType.MOVIE))

        override suspend fun getCatalog(catalog: HikariCatalog, page: Int): List<HikariMedia> {
            failWith?.let { throw it }
            return listOf(HikariMedia("m1", "Sample Movie", HikariMediaType.MOVIE, posterUrl = "https://hikari.example/p.jpg", year = 2025))
        }

        override suspend fun search(query: String, page: Int): List<HikariMedia> {
            failWith?.let { throw it }
            return listOf(HikariMedia("s1", "Found: $query", HikariMediaType.SERIES))
        }

        override suspend fun getMeta(media: HikariMedia): HikariMedia {
            failWith?.let { throw it }
            return media.copy(overview = "Detailed plot", genres = listOf("Action"))
        }

        override suspend fun getEpisodes(media: HikariMedia): List<HikariEpisode>? {
            failWith?.let { throw it }
            return if (media.type == HikariMediaType.SERIES) {
                listOf(HikariEpisode(1, "ep1", "Pilot", season = 1))
            } else {
                emptyList()
            }
        }

        override suspend fun getStreams(media: HikariMedia, episode: HikariEpisode?): List<HikariStream> {
            failWith?.let { throw it }
            return listOf(
                HikariStream(
                    name = "1080p HLS",
                    url = "https://cdn.example/master.m3u8",
                    headers = mapOf("Referer" to "https://hikari.example"),
                    subtitles = listOf(
                        HikariSubtitle("en", "https://cdn.example/en.vtt"),
                        HikariSubtitle("bad", "javascript:alert(1)"),
                    ),
                    isM3u8 = true,
                ),
                HikariStream(name = "Unsafe", url = "file:///etc/passwd"),
                HikariStream(name = "Torrent", isTorrent = true, infoHash = "abcdef123456"),
            )
        }
    }

    @Test
    fun parsesHikariRepoManifest() {
        val raw = """
            {
              "name": "Hikari Community",
              "plugins": [
                {"name": "Alpha", "url": "https://hikari.example/alpha.hiki", "version": "1.2", "lang": "en"},
                {"name": "Disabled", "url": "https://hikari.example/off.hiki", "disabled": true}
              ]
            }
        """.trimIndent()
        val parsed = RepoFormats.parse(raw, "https://hikari.example/repo.json")!!
        assertEquals(SourceHub.Ecosystem.HIKARI, parsed.ecosystem)
        assertEquals("Hikari Community", parsed.name)
        assertEquals(2, parsed.plugins.size)
        assertEquals("plugin.hiki", parsed.plugins[0].files.keys.single())
        assertTrue(parsed.plugins[1].disabled)
    }

    @Test
    fun bridgeHandlesCatalogSearchMetaEpisodesAndStreams() = runBlocking {
        val bridge = HikariMainApiBridge(FakeHikariProvider(), installedPlugin, "Test Hikari")
        assertTrue(bridge.hasMainPage)

        val home = bridge.getMainPage(1, MainPageRequest("Popular Movies", "movies", false))
        assertEquals(1, home.items.first().list.size)
        assertEquals("Sample Movie", home.items.first().list.first().name)

        val found = bridge.search("Matrix")
        assertEquals(1, found.size)
        assertEquals("Found: Matrix", found.first().name)

        val movieUrl = home.items.first().list.first().url
        val movieLoad = bridge.load(movieUrl) as MovieLoadResponse
        assertEquals("Sample Movie", movieLoad.name)
        assertEquals("Detailed plot", movieLoad.plot)

        val seriesUrl = found.first().url
        val seriesLoad = bridge.load(seriesUrl) as TvSeriesLoadResponse
        assertEquals(1, seriesLoad.episodes.size)

        val subs = mutableListOf<SubtitleFile>()
        val links = mutableListOf<ExtractorLink>()
        val ok = bridge.loadLinks(seriesLoad.episodes.first().data, false, { subs += it }, { links += it })
        assertTrue(ok)
        assertEquals(1, subs.size)
        assertEquals("https://cdn.example/en.vtt", subs.first().url)
        assertEquals(2, links.size)
        assertEquals(ExtractorLinkType.M3U8, links[0].type)
        assertEquals(ExtractorLinkType.MAGNET, links[1].type)
        assertFalse(links.any { it.url.startsWith("file://") })
    }

    @Test
    fun bridgePropagatesErrorsInsteadOfSwallowingToEmpty() = runBlocking {
        val failing = FakeHikariProvider(failWith = IOException("Connection reset"))
        val bridge = HikariMainApiBridge(failing, installedPlugin, "Test Hikari")

        var searchThrew = false
        try {
            bridge.search("test")
        } catch (_: IOException) {
            searchThrew = true
        }
        assertTrue("search() must propagate IOException", searchThrew)

        var homeThrew = false
        try {
            bridge.getMainPage(1, MainPageRequest("Popular Movies", "movies", false))
        } catch (_: IOException) {
            homeThrew = true
        }
        assertTrue("getMainPage() must propagate IOException", homeThrew)

        var linksThrew = false
        try {
            bridge.loadLinks("""{"id":"m1","title":"X","type":"MOVIE"}""", false, {}, {})
        } catch (_: IOException) {
            linksThrew = true
        }
        assertTrue("loadLinks() must propagate IOException", linksThrew)
    }
}
