/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import org.junit.Assert.assertTrue
import org.junit.Test

class WebMediaProxyTest {

    @Test
    fun rewritesHlsPlaylistSegmentsAndKeyUris() {
        val m3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:6.0,
            seg1.ts
            #EXTINF:6.0,
            https://cdn.example.com/sub/seg2.ts
        """.trimIndent()

        val rewritten = WebMediaProxy.rewriteHlsPlaylist(
            playlist = m3u8,
            baseUrl = "https://cdn.example.com/hls/master.m3u8",
            token = "tok123",
            sessionToken = "sess456",
        )

        assertTrue(rewritten.contains("""URI="/api/v1/proxy/stream/tok123?u=https%3A%2F%2Fcdn.example.com%2Fhls%2Fkey.bin&token=sess456""""))
        assertTrue(rewritten.contains("/api/v1/proxy/stream/tok123?u=https%3A%2F%2Fcdn.example.com%2Fhls%2Fseg1.ts&token=sess456"))
        assertTrue(rewritten.contains("/api/v1/proxy/stream/tok123?u=https%3A%2F%2Fcdn.example.com%2Fsub%2Fseg2.ts&token=sess456"))
    }

    @Test
    fun convertsSrtToWebVtt() {
        val srt = """
            1
            00:00:01,250 --> 00:00:04,500
            Hello CINOVA!
        """.trimIndent()

        val vtt = WebMediaProxy.convertToWebVtt(srt)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.250 --> 00:00:04.500"))
        assertTrue(vtt.contains("Hello CINOVA!"))
    }

    @Test
    fun convertsAssToWebVtt() {
        val ass = """
            [Script Info]
            Title: Test
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:01:02.50,0:01:05.75,Default,,0,0,0,,{\i1}Line one\NLine two
        """.trimIndent()

        val vtt = WebMediaProxy.convertToWebVtt(ass)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:01:02.500 --> 00:01:05.750"))
        assertTrue(vtt.contains("Line one\nLine two"))
    }
}
