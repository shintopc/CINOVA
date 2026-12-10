package com.shintopc.cinova.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamModelsTest {

    @Test
    fun `stream request list json round trip preserves fields`() {
        val list = listOf(
            StreamRequest(
                url = "https://cdn.example/master.m3u8",
                title = "Sample Stream",
                format = StreamFormat.HLS,
                userAgent = "CINOVA/1.0",
                referer = "https://ref.example/",
                origin = "https://origin.example",
                cookie = "session=xyz",
                headers = mapOf("X-Token" to "abc"),
                drmScheme = DrmScheme.WIDEVINE,
                drmLicenseUrl = "https://lic.example/wv",
                logoUrl = "https://img.example/logo.png",
                group = "Movies",
                pageUrl = "https://page.example/watch",
            ),
        )
        val json = StreamRequest.listToJson(list)
        val decoded = StreamRequest.listFromJson(json)
        assertEquals(1, decoded.size)
        assertEquals(list[0].url, decoded[0].url)
        assertEquals(list[0].title, decoded[0].title)
        assertEquals(StreamFormat.HLS, decoded[0].format)
        assertEquals(mapOf("X-Token" to "abc"), decoded[0].headers)
        assertEquals(DrmScheme.WIDEVINE, decoded[0].drmScheme)
        assertEquals("https://lic.example/wv", decoded[0].drmLicenseUrl)
    }

    @Test
    fun `invalid json returns empty list safely`() {
        assertTrue(StreamRequest.listFromJson(null).isEmpty())
        assertTrue(StreamRequest.listFromJson("{not-json").isEmpty())
    }

    @Test
    fun `detects stream formats and titles without Android Uri`() {
        assertEquals(StreamFormat.HLS, detectFormat("https://cdn.example/live/index.m3u8?token=1"))
        assertEquals(StreamFormat.DASH, detectFormat("https://cdn.example/manifest.mpd"))
        assertEquals(StreamFormat.RTSP, detectFormat("rtsp://cam.example:554/stream1"))
        assertEquals(StreamFormat.PROGRESSIVE, detectFormat("https://cdn.example/movie.mkv"))

        assertTrue(looksLikeM3uPlaylist("https://iptv.example/list.m3u"))
        assertFalse(looksLikeM3uPlaylist("https://cdn.example/video.mp4"))

        assertEquals("Sintel Trailer", guessTitle("magnet:?xt=urn:btih:123&dn=Sintel%20Trailer"))
        assertEquals("movie", guessTitle("https://cdn.example/videos/movie.mp4"))
        assertNull(magnetName("https://cdn.example/movie.mp4"))
    }
}
