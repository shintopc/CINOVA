package com.shintopc.cinova.stream

import com.shintopc.cinova.network.NetworkConfiguration
import com.shintopc.cinova.network.OkHttpClientProvider
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset

class IptvPlaylistLoaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var client: OkHttpClientProvider
    private lateinit var loader: IptvPlaylistLoader

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OkHttpClientProvider(NetworkConfiguration(connectTimeoutMs = 3_000, readTimeoutMs = 3_000))
        loader = IptvPlaylistLoader(httpClient = client, clock = { 1_700_000_000_000L })
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun parsesRealWorldExtinfAttributesInAnyOrderAndQuotedValues() = runTest {
        val m3u = """
            #EXTM3U x-playlist-name="World Live" url-tvg="https://epg.example.com/guide.xml"
            #EXTINF:-1 group-title='News;World' tvg-logo="https://img.example.com/a.png" tvg-id="Alpha.us@HD" tvg-name="Alpha News" tvg-language="English" tvg-country="US" user-agent="CustomUA/1.0",Alpha, Live HD
            #EXTVLCOPT:http-referrer=https://ref.example.com
            https://stream.example.com/alpha.m3u8|Origin=https://origin.example.com
            #EXTINF:-1 tvg-name="Beta Sports" group-title="Sports" tvg-language="Malayalam",Beta Sports
            https://stream.example.com/beta.ts
        """.trimIndent()

        server.enqueue(MockResponse.Builder().body(m3u).build())
        val res = loader.load(PlaylistSource.RemoteUrl(server.url("/live.m3u").toString()), "p1")
        assertTrue(res is PlaylistLoadResult.Success)
        val ok = res as PlaylistLoadResult.Success

        assertEquals("World Live", ok.playlist.name)
        assertEquals("https://epg.example.com/guide.xml", ok.playlist.epgUrl)
        assertEquals(1_700_000_000_000L, ok.playlist.lastUpdatedMillis)
        assertEquals(2, ok.playlist.channels.size)

        val ch1 = ok.playlist.channels[0]
        assertEquals("Alpha, Live HD", ch1.name)
        assertEquals("Alpha News", ch1.tvgName)
        assertEquals("Alpha.us@HD", ch1.tvgId)
        assertEquals("https://img.example.com/a.png", ch1.logoUrl)
        assertEquals("News", ch1.group)
        assertEquals(listOf("News", "World"), ch1.groups)
        assertEquals("English", ch1.language)
        assertEquals("US", ch1.country)
        assertEquals("CustomUA/1.0", ch1.userAgent)
        assertEquals("https://ref.example.com", ch1.headers["Referer"])
        assertEquals("https://origin.example.com", ch1.headers["Origin"])

        val ch2 = ok.playlist.channels[1]
        assertEquals("Beta Sports", ch2.name)
        assertNull(ch2.logoUrl)
        assertEquals("Sports", ch2.group)
        assertEquals("Malayalam", ch2.language)
    }

    @Test
    fun handlesMissingGroupTitleAndExtGrpAndDeduplicatesUrls() = runTest {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,No Group Channel
            https://stream.example.com/one.m3u8
            #EXTINF:-1,Grouped By ExtGrp
            #EXTGRP:Documentary
            https://stream.example.com/two.m3u8
            #EXTINF:-1 group-title="Duplicate",No Group Duplicate
            https://stream.example.com/one.m3u8
        """.trimIndent()

        server.enqueue(MockResponse.Builder().body(m3u).build())
        val res = loader.load(PlaylistSource.RemoteUrl(server.url("/list.m3u").toString()), "p2", "Test List")
        val ok = res as PlaylistLoadResult.Success

        assertEquals(2, ok.playlist.channels.size)
        assertEquals(1, ok.duplicateCount)
        assertEquals(LiveChannelFeed.OTHER, ok.playlist.channels[0].group)
        assertEquals("Documentary", ok.playlist.channels[1].group)
        assertEquals(listOf(IPTVGroup("Documentary", 1), IPTVGroup(LiveChannelFeed.OTHER, 1)), ok.playlist.groups)
    }

    @Test
    fun recoversValidEntriesFromPartialMalformedPlaylist() = runTest {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Broken",Missing Url Channel
            #EXTINF:-1 group-title="Broken",Unsupported Scheme
            ftp://files.example.com/video.ts
            #EXTINF:-1 group-title="Broken",Garbage Line
            404 Not Found
            #EXTINF:-1 group-title="Valid",Working Channel
            https://stream.example.com/working.m3u8
        """.trimIndent()

        server.enqueue(MockResponse.Builder().body(m3u).build())
        val res = loader.load(PlaylistSource.RemoteUrl(server.url("/partial.m3u").toString()), "p3")
        val ok = res as PlaylistLoadResult.Success

        assertEquals(1, ok.playlist.channels.size)
        assertEquals("Working Channel", ok.playlist.channels[0].name)
        assertEquals(3, ok.skippedEntries)
        assertTrue(ok.warnings.isNotEmpty())
    }

    @Test
    fun supportsUtf8BomNonAsciiAndWindows1252Encodings() = runTest {
        val utf8WithBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            "#EXTM3U\n#EXTINF:-1 group-title=\"മലയാളം\",ഏഷ്യാനെറ്റ് ന്യൂസ്\nhttps://stream.example.com/ml.m3u8\n"
                .toByteArray(Charsets.UTF_8)
        server.enqueue(MockResponse.Builder().body(Buffer().write(utf8WithBom)).build())

        val resUtf8 = loader.load(PlaylistSource.RemoteUrl(server.url("/utf8.m3u").toString()), "p4") as PlaylistLoadResult.Success
        assertEquals("ഏഷ്യാനെറ്റ് ന്യൂസ്", resUtf8.playlist.channels[0].name)
        assertEquals("മലയാളം", resUtf8.playlist.channels[0].group)

        val win1252 = "#EXTM3U\n#EXTINF:-1 group-title=\"Café\",Télévision\nhttps://stream.example.com/fr.m3u8\n"
            .toByteArray(Charset.forName("windows-1252"))
        server.enqueue(MockResponse.Builder().body(Buffer().write(win1252)).build())

        val res1252 = loader.load(PlaylistSource.RemoteUrl(server.url("/1252.m3u").toString()), "p5") as PlaylistLoadResult.Success
        assertEquals("Télévision", res1252.playlist.channels[0].name)
        assertEquals("Café", res1252.playlist.channels[0].group)
    }

    @Test
    fun loadsLocalM3uFile() = runTest {
        val file = File(tempFolder.root, "local_tv.m3u")
        file.writeText(
            "#EXTM3U\n#EXTINF:-1 group-title=\"Local\",Local One\nhttps://stream.example.com/local.m3u8\n",
            Charsets.UTF_8,
        )

        val res = loader.load(PlaylistSource.LocalFile(file.absolutePath), "local1")
        val ok = res as PlaylistLoadResult.Success
        assertEquals("local_tv", ok.playlist.name)
        assertEquals(1, ok.playlist.channels.size)
        assertEquals("Local One", ok.playlist.channels[0].name)
    }

    @Test
    fun reportsMeaningfulErrorsForInvalidUrlHttpErrorHlsHtmlEmptyAndTooLarge() = runTest {
        val invalid = loader.load(PlaylistSource.RemoteUrl("not-a-url"), "e1") as PlaylistLoadResult.Failure
        assertTrue(invalid.error is PlaylistLoadError.InvalidUrl)

        server.enqueue(MockResponse.Builder().code(404).build())
        val httpErr = loader.load(PlaylistSource.RemoteUrl(server.url("/missing.m3u").toString()), "e2") as PlaylistLoadResult.Failure
        assertTrue(httpErr.error is PlaylistLoadError.HttpError)
        assertEquals(404, (httpErr.error as PlaylistLoadError.HttpError).statusCode)

        server.enqueue(MockResponse.Builder().body("#EXTM3U\n#EXT-X-TARGETDURATION:10\nsegment1.ts\n").build())
        val hlsErr = loader.load(PlaylistSource.RemoteUrl(server.url("/stream.m3u8").toString()), "e3") as PlaylistLoadResult.Failure
        assertTrue(hlsErr.error is PlaylistLoadError.InvalidFormat)

        server.enqueue(MockResponse.Builder().body("<!DOCTYPE html><html><body>Not M3U</body></html>").build())
        val htmlErr = loader.load(PlaylistSource.RemoteUrl(server.url("/page.html").toString()), "e4") as PlaylistLoadResult.Failure
        assertTrue(htmlErr.error is PlaylistLoadError.InvalidFormat)

        server.enqueue(MockResponse.Builder().body("#EXTM3U\n").build())
        val emptyErr = loader.load(PlaylistSource.RemoteUrl(server.url("/empty.m3u").toString()), "e5") as PlaylistLoadResult.Failure
        assertTrue(emptyErr.error is PlaylistLoadError.EmptyPlaylist)

        val smallLoader = IptvPlaylistLoader(httpClient = client, maxPlaylistBytes = 32L)
        server.enqueue(MockResponse.Builder().body("#EXTM3U\n#EXTINF:-1,Long Channel Name\nhttps://stream.example.com/long.m3u8\n").build())
        val tooLarge = smallLoader.load(PlaylistSource.RemoteUrl(server.url("/big.m3u").toString()), "e6") as PlaylistLoadResult.Failure
        assertTrue(tooLarge.error is PlaylistLoadError.TooLarge)
    }
}
