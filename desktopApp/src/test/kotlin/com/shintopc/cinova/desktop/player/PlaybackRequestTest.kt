package com.shintopc.cinova.desktop.player

import com.shintopc.cinova.stream.IPTVChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRequestTest {
    @Test fun channelRequestCopiesAllHeadersAndUserAgent() {
        val channel = IPTVChannel("a", "A", "https://a.test/live.m3u8", userAgent = "Cinova/1",
            headers = mapOf("Referer" to "https://site.test/", "Origin" to "https://site.test", "Cookie" to "sid=secret", "X-Key" to "v"))
        val request = PlaybackRequest.from(channel)
        assertEquals(channel.streamUrl, request.url)
        assertEquals(channel.headers, request.headers)
        assertEquals("Cinova/1", request.userAgent)
        assertTrue(perFileOptions(request).contains("user-agent=%8%Cinova/1"))
        assertTrue(perFileOptions(request).contains("Cookie: sid=secret"))
        assertTrue(perFileOptions(request).contains("X-Key: v"))
    }

    @Test fun channelSwitchGetsFreshPerFileOptionsAndLogsAreRedacted() {
        val first = PlaybackRequest("https://a.test/live?token=private", mapOf("Authorization" to "Bearer private"), "Agent A")
        val second = PlaybackRequest("https://b.test/live")
        assertTrue(perFileOptions(first).contains("Authorization: Bearer private"))
        assertEquals("", perFileOptions(second))
        val logged = redactedCommand(listOf("loadfile", first.url, "replace", "-1", perFileOptions(first)))
        assertFalse(logged.contains("private"))
        assertFalse(logged.contains("Bearer"))
        assertFalse(logged.contains("Agent A"))
    }

    @Test fun rejectsHeaderLineBreaksAndEscapesOptionDelimiters() {
        val request = PlaybackRequest("https://example.test", mapOf("X-Bad\r\nInjected" to "no", "X-Good" to "a,b:c"))
        val options = perFileOptions(request)
        assertFalse(options.contains("Injected"))
        assertTrue(options.contains("a\\,b:c"))
    }

    @Test fun rejectsMalformedHeaderNamesAndControlCharacters() {
        val request = PlaybackRequest("https://example.test", mapOf(
            "X-Good" to "ok",
            "X-Bad Name" to "ignored",
            "X-Also-Bad" to "safe\u0000?",
        ))
        val options = perFileOptions(request)
        assertTrue(options.contains("X-Good: ok"))
        assertFalse(options.contains("X-Bad Name"))
        assertFalse(options.contains("safe"))
        val unsafeAgent = perFileOptions(PlaybackRequest("https://example.test", userAgent = "agent\r\nX-Injected: yes"))
        assertFalse(unsafeAgent.contains("X-Injected"))
    }

    @Test fun redactsUrlCredentialsCustomSecretsAndNeverReturnsRawFailureDetail() {
        val command = redactedCommand(listOf("loadfile", "https://user:password@host.test/live?token=abc#secret", "replace"))
        assertFalse(command.contains("user"))
        assertFalse(command.contains("password"))
        assertFalse(command.contains("abc"))
        assertFalse(command.contains("secret"))
        assertFalse(redactedCommand(listOf("sub-add", "C:/Users/Private/subtitles.srt", "select")).contains("Private"))
        val log = redactedLog("cplayer: X-API-Key: hidden https://host.test/path?auth=hidden")
        assertFalse(log.contains("hidden"))
        assertFalse(playbackErrorMessage(-1, "https://host.test/live?token=hidden").contains("hidden"))
    }

    @Test fun mapsEndFileEventsToPlaybackStates() {
        assertEquals(PlaybackState.ENDED, stateAfterEnd(reason = 0, error = 0))
        assertEquals(PlaybackState.STOPPED, stateAfterEnd(reason = 2, error = 0))
        assertEquals(PlaybackState.ERROR, stateAfterEnd(reason = 4, error = -13))
    }

    @Test fun mapsCommonPlaybackFailuresToUsefulMessages() {
        assertTrue(playbackErrorMessage(-13, "error 403").contains("HTTP 403"))
        assertTrue(playbackErrorMessage(-13, "error 404").contains("HTTP 404"))
        assertTrue(playbackErrorMessage(-13, "connection timed out").contains("timed out"))
        assertTrue(playbackErrorMessage(-1, "unsupported codec").contains("cannot decode"))
        assertEquals("HTTP 503", httpFailureDetail("cplayer: HTTP error 503 Service Unavailable"))
        assertEquals(null, httpFailureDetail("decoder: selected codec id 404"))
    }
}
