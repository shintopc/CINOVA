package com.shintopc.cinova.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uParserTest {

    @Test
    fun `empty and whitespace playlists return empty list`() {
        assertTrue(M3uParser.parse("").isEmpty())
        assertTrue(M3uParser.parse("   \n\r\n#EXTM3U\n  ").isEmpty())
    }

    @Test
    fun `parses channel metadata headers drm and language`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="Asianet.in@SD" tvg-name="Asianet HD" tvg-logo="https://img.example/a.png" tvg-country="IN" tvg-category="Entertainment;News" tvg-language="Malayalam" group-title="India;Malayalam",Asianet, HD
            #EXTVLCOPT:http-user-agent=CustomAgent/1.0
            #EXTVLCOPT:http-referrer=https://ref.example/
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=00112233:44556677
            https://cdn.example/live/asianet.m3u8|Origin=https://origin.example&Cookie=a%3D1
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(1, channels.size)
        val ch = channels.first()
        assertEquals("Asianet, HD", ch.title)
        assertEquals("Asianet.in@SD", ch.tvgId)
        assertEquals("IN", ch.country)
        assertEquals("Entertainment", ch.genre)
        assertEquals("Malayalam", ch.language)
        assertEquals("India;Malayalam", ch.group)
        assertEquals("https://img.example/a.png", ch.logoUrl)
        assertEquals("CustomAgent/1.0", ch.userAgent)
        assertEquals("https://ref.example/", ch.referer)
        assertEquals(DrmScheme.CLEARKEY, ch.drmScheme)
        assertEquals("00112233:44556677", ch.clearKeys)
        assertEquals("https://origin.example", ch.origin)
        assertEquals("a=1", ch.cookie)
        assertEquals("https://origin.example", ch.requestHeaders()["Origin"])
        assertEquals("a=1", ch.requestHeaders()["Cookie"])
        assertEquals(StreamFormat.HLS, ch.resolvedFormat())
    }

    @Test
    fun `skips malformed entries and unsupported schemes`() {
        val m3u = """
            404: Not Found
            #EXTINF:-1,Broken Channel
            not a valid url
            #EXTINF:-1,Unsupported Scheme
            ftp://files.example/video.mp4
            #EXTINF:-1,Valid Channel
            https://stream.example/ch1.ts
        """.trimIndent()

        val channels = M3uParser.parse(m3u)
        assertEquals(1, channels.size)
        assertEquals("Valid Channel", channels[0].title)
        assertEquals("https://stream.example/ch1.ts", channels[0].url)
    }

    @Test
    fun `detects HLS playlists and round trips M3U write`() {
        assertTrue(M3uParser.isHlsPlaylist("#EXTM3U\n#EXT-X-TARGETDURATION:10\n"))
        assertFalse(M3uParser.isHlsPlaylist("#EXTM3U\n#EXTINF:-1,Channel\nhttps://a.example/1.ts"))

        val original = listOf(
            StreamRequest(
                url = "https://stream.example/ml.m3u8",
                title = "Mazhavil Manorama",
                tvgId = "Mazhavil.in",
                country = "IN",
                genre = "Entertainment",
                language = "Malayalam",
                group = "Malayalam",
                userAgent = "UA/2.0",
            ),
        )
        val written = M3uWriter.write(original, name = "Test List")
        val reparsed = M3uParser.parse(written)
        assertEquals(1, reparsed.size)
        assertEquals("Mazhavil Manorama", reparsed[0].title)
        assertEquals("Malayalam", reparsed[0].language)
        assertEquals("IN", reparsed[0].country)
        assertEquals("UA/2.0", reparsed[0].userAgent)
    }
}
