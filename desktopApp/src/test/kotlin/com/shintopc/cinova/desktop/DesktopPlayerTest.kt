package com.shintopc.cinova.desktop

import com.shintopc.cinova.desktop.player.DesktopMediaPlayer
import com.shintopc.cinova.desktop.player.MpvConfiguration
import com.shintopc.cinova.desktop.player.MpvEmbeddedPlayer
import com.shintopc.cinova.desktop.player.MpvPlayerAdapter
import com.shintopc.cinova.desktop.player.PlaybackError
import com.shintopc.cinova.desktop.player.PlaybackEvent
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.player.PlaybackState
import com.shintopc.cinova.desktop.player.httpFailureDetail
import com.shintopc.cinova.desktop.player.perFileOptions
import com.shintopc.cinova.desktop.player.playbackErrorMessage
import com.shintopc.cinova.desktop.player.redactedCommand
import com.shintopc.cinova.desktop.player.redactedLog
import com.shintopc.cinova.desktop.player.stateAfterEnd
import com.shintopc.cinova.desktop.state.DesktopPlaybackController
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Canvas

class DesktopPlayerTest {

    @Test
    fun mpvConfigurationFormatsOptionsCorrectly() {
        val cfg = MpvConfiguration(
            hwdec = "auto-safe",
            vo = "gpu",
            ao = "wasapi",
            ytdl = false,
            extraOptions = mapOf("keep-open" to "no"),
        )
        val opts = cfg.toOptionList()
        assertTrue(opts.contains("hwdec" to "auto-safe"))
        assertTrue(opts.contains("vo" to "gpu"))
        assertTrue(opts.contains("ao" to "wasapi"))
        assertTrue(opts.contains("ytdl" to "no"))
        assertTrue(opts.contains("keep-open" to "no"))
    }

    @Test
    fun stateAndErrorMappingCoverExpectedCases() {
        assertEquals(PlaybackState.ENDED, stateAfterEnd(reason = 0, error = 0))
        assertEquals(PlaybackState.STOPPED, stateAfterEnd(reason = 3, error = 0))
        assertEquals(PlaybackState.ERROR, stateAfterEnd(reason = 4, error = 0))
        assertEquals(PlaybackState.ERROR, stateAfterEnd(reason = 0, error = -13))

        assertEquals("HTTP 403", httpFailureDetail("server returned 403 Forbidden"))
        assertEquals("HTTP 404", httpFailureDetail("HTTP/1.1 404 Not Found"))
        assertNull(httpFailureDetail("normal playback message"))

        assertTrue(playbackErrorMessage(-13, "HTTP 403").contains("403"))
        assertTrue(playbackErrorMessage(-13, "HTTP 404").contains("404"))
        assertTrue(playbackErrorMessage(-13, "connection timed out").contains("timed out"))
        assertTrue(playbackErrorMessage(-13, "unsupported codec").contains("codec"))
    }

    @Test
    fun perFileOptionsAndRedactionHandleHeadersAndSecrets() {
        val req = PlaybackRequest(
            url = "https://user:secret@stream.example.com/live.m3u8?token=abc",
            userAgent = "CINOVA/1.0",
            headers = mapOf("Referer" to "https://ref.example.com", "X-Key" to "a,b"),
        )
        val encoded = perFileOptions(req)
        assertTrue(encoded.contains("user-agent="))
        assertTrue(encoded.contains("http-header-fields="))
        assertTrue(encoded.contains("Referer: https://ref.example.com"))
        assertTrue(encoded.contains("""X-Key: a\,b"""))

        val redactedCmd = redactedCommand(listOf("loadfile", req.url, "replace", "0", encoded))
        assertFalse(redactedCmd.contains("secret"))
        assertFalse(redactedCmd.contains("token=abc"))
        assertTrue(redactedCmd.contains("<per-file request options redacted>"))

        val redacted = redactedLog("Authorization: Bearer secret123; https://example.com/a?key=xyz")
        assertFalse(redacted.contains("secret123"))
        assertFalse(redacted.contains("key=xyz"))
    }

    @Test
    fun missingNativeLibraryReportsInitializationFailureCleanly() {
        val adapter = MpvPlayerAdapter(
            MpvConfiguration(libraryPath = "C:\\nonexistent\\missing-libmpv-2.dll"),
        )
        assertEquals(PlaybackState.ERROR, adapter.state)
        adapter.release()

        val embedded = MpvEmbeddedPlayer(
            canvas = Canvas(),
            config = MpvConfiguration(libraryPath = "C:\\nonexistent\\missing-libmpv-2.dll"),
        )
        val events = mutableListOf<PlaybackEvent>()
        embedded.observe { events += it }
        assertFalse(embedded.initialize())
        assertEquals(PlaybackState.ERROR, embedded.state)
        assertTrue(events.any { it is PlaybackEvent.Error })
        embedded.release()
    }

    @Test
    fun controllerManagesAttachPlayPauseStopAndReleaseLifecycle() {
        val fake = FakeDesktopMediaPlayer()
        val controller = DesktopPlaybackController()
        controller.attach(fake)
        assertTrue(controller.isAttached)

        controller.open(
            PlaybackRequest("https://example.com/test.mp4"),
            PlaybackMetadata(title = "Test Video", isLive = false),
        )
        assertEquals("https://example.com/test.mp4", fake.loadedUrl)
        assertEquals(PlaybackState.LOADING, controller.state)

        fake.emit(PlaybackEvent.StateChanged(PlaybackState.PLAYING))
        assertEquals(PlaybackState.PLAYING, controller.state)

        controller.playPause()
        assertTrue(fake.paused)
        controller.stop()
        assertTrue(fake.stopped)

        controller.detach(fake)
        assertFalse(controller.isAttached)
        assertTrue(fake.released)
    }

    private class FakeDesktopMediaPlayer : DesktopMediaPlayer {
        private var listener: ((PlaybackEvent) -> Unit)? = null
        override var state: PlaybackState = PlaybackState.IDLE
        var loadedUrl: String? = null
        var paused = false
        var stopped = false
        var released = false

        fun emit(event: PlaybackEvent) {
            if (event is PlaybackEvent.StateChanged) state = event.state
            listener?.invoke(event)
        }

        override fun load(url: String, headers: Map<String, String>, userAgent: String?) {
            loadedUrl = url
        }

        override fun play() {
            paused = false
        }

        override fun pause() {
            paused = true
        }

        override fun stop() {
            stopped = true
        }

        override fun seek(positionMs: Long) = Unit
        override fun setVolume(volume: Int) = Unit
        override fun setMute(mute: Boolean) = Unit
        override fun selectAudioTrack(trackId: Int) = Unit
        override fun selectSubtitleTrack(trackId: Int) = Unit
        override fun observe(listener: (PlaybackEvent) -> Unit) {
            this.listener = listener
        }

        override fun release() {
            released = true
        }
    }
}
