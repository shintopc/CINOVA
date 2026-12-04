package dev.asfakul.yumeiro.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastMediaProxyTest {
    @Test
    fun `rewriteHlsPlaylist rewrites segments keys and relative paths`() {
        val playlist = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="keys/enc.key"
            #EXTINF:6.0,
            seg1.ts
            #EXTINF:6.0,
            https://cdn.example.com/live/seg2.ts?token=abc
        """.trimIndent()

        val out = CastMediaProxy.rewriteHlsPlaylist(
            playlist = playlist,
            baseUrl = "https://cdn.example.com/hls/master.m3u8",
            proxyBase = "http://192.168.1.10:12345/abc123",
        )

        assertTrue(out.contains("""URI="http://192.168.1.10:12345/abc123?u=https%3A%2F%2Fcdn.example.com%2Fhls%2Fkeys%2Fenc.key""""))
        assertTrue(out.contains("http://192.168.1.10:12345/abc123?u=https%3A%2F%2Fcdn.example.com%2Fhls%2Fseg1.ts"))
        assertTrue(out.contains("http://192.168.1.10:12345/abc123?u=https%3A%2F%2Fcdn.example.com%2Flive%2Fseg2.ts%3Ftoken%3Dabc"))
    }

    @Test
    fun `resolveContentType detects hls dash webm mkv and mp4`() {
        assertEquals("application/x-mpegURL", CastSupport.resolveContentType("https://example.com/index.m3u8?t=1", isHls = false, isDash = false))
        assertEquals("application/x-mpegURL", CastSupport.resolveContentType("http://192.168.1.10:8080/token", isHls = true, isDash = false))
        assertEquals("application/dash+xml", CastSupport.resolveContentType("https://example.com/stream.mpd", isHls = false, isDash = false))
        assertEquals("video/webm", CastSupport.resolveContentType("https://example.com/video.webm", isHls = false, isDash = false))
        assertEquals("video/x-matroska", CastSupport.resolveContentType("https://example.com/movie.mkv", isHls = false, isDash = false))
        assertEquals("video/mp4", CastSupport.resolveContentType("https://example.com/movie.mp4", isHls = false, isDash = false))
    }
}
