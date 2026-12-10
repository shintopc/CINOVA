package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.desktop.player.DesktopMediaPlayer
import com.shintopc.cinova.desktop.player.MediaTrack
import com.shintopc.cinova.desktop.player.PlaybackError
import com.shintopc.cinova.desktop.player.PlaybackEvent
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.player.PlaybackSnapshot
import com.shintopc.cinova.desktop.player.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlaybackControllerTest {
    @Test fun seekIsExposedOnlyForSeekableVodWithKnownDuration() {
        val controller = DesktopPlaybackController()
        val player = RecordingPlayer()
        controller.attach(player)
        controller.open(PlaybackRequest("file.mp4"), PlaybackMetadata("Film"))
        player.emit(PlaybackEvent.SnapshotChanged(PlaybackSnapshot(seekable = true, durationMs = 120_000, positionMs = 15_000)))
        controller.seekTo(45_000)
        controller.skipBy(10_000)
        assertEquals(listOf(45_000L), player.absoluteSeeks)
        assertEquals(listOf(10_000L), player.relativeSeeks)

        controller.open(PlaybackRequest("https://live.test/stream.m3u8"), PlaybackMetadata("Channel", isLive = true))
        player.emit(PlaybackEvent.SnapshotChanged(PlaybackSnapshot(seekable = true, durationMs = 1_200_000)))
        controller.seekTo(10_000)
        controller.skipBy(10_000)
        assertEquals(1, player.absoluteSeeks.size)
        assertEquals(1, player.relativeSeeks.size)
        controller.detach(player)
    }

    @Test fun reportsOnlyTracksSuppliedByThePlayerAndReconnectsOnDemand() {
        val controller = DesktopPlaybackController()
        val player = RecordingPlayer()
        val track = MediaTrack(3, "audio", title = "English", selected = true)
        controller.attach(player)
        controller.open(PlaybackRequest("https://live.test/a"), PlaybackMetadata("Live", isLive = true))
        player.emit(PlaybackEvent.SnapshotChanged(PlaybackSnapshot(tracks = listOf(track))))
        assertEquals(listOf(track), controller.snapshot.tracks)
        controller.selectAudioTrack(track)
        assertEquals(listOf(3), player.audioTracks)
        player.emit(PlaybackEvent.Error(PlaybackError(-1, "offline")))
        controller.reconnect()
        controller.reconnect()
        assertEquals(2, player.loads.size)
        controller.detach(player)
        assertFalse(controller.isAttached)
        assertEquals(PlaybackState.IDLE, controller.state)
    }

    @Test fun channelSwitchesReuseOnePlayerAndDisposeOldEvents() {
        val controller = DesktopPlaybackController()
        val player = RecordingPlayer()
        controller.attach(player)
        val channelA = PlaybackRequest("http://127.0.0.1/a.m3u8", mapOf("Authorization" to "Bearer A"), "Agent A")
        val channelB = PlaybackRequest("http://127.0.0.1/b.ts", mapOf("X-Channel" to "B"), "Agent B")
        val channelC = PlaybackRequest("http://127.0.0.1/c", userAgent = "Agent C")
        listOf(channelA to "A", channelB to "B", channelC to "C", channelA to "A", channelB to "B").forEach { (request, title) ->
            controller.open(request, PlaybackMetadata(title, logoUrl = "$title.png", isLive = true))
            assertEquals(title, controller.metadata?.title)
            assertEquals("$title.png", controller.metadata?.logoUrl)
        }
        assertEquals(listOf(channelA, channelB, channelC, channelA, channelB), player.loads)
        assertEquals(1, player.initializationCount)

        player.emit(PlaybackEvent.Error(PlaybackError(-1, "network error")))
        assertEquals(PlaybackState.ERROR, controller.state)
        controller.open(channelC, PlaybackMetadata("C", isLive = true))
        assertEquals(null, controller.error)
        assertEquals(PlaybackState.LOADING, controller.state)

        controller.detach(player)
        player.emit(PlaybackEvent.StateChanged(PlaybackState.PLAYING))
        assertEquals(PlaybackState.IDLE, controller.state)
        assertEquals(1, player.releaseCount)
    }

    private class RecordingPlayer : DesktopMediaPlayer {
        private val listeners = mutableListOf<(PlaybackEvent) -> Unit>()
        val absoluteSeeks = mutableListOf<Long>()
        val relativeSeeks = mutableListOf<Long>()
        val audioTracks = mutableListOf<Int>()
        val loads = mutableListOf<PlaybackRequest>()
        var initializationCount = 0
        var releaseCount = 0
        override val state = PlaybackState.IDLE
        override fun initialize(): Boolean { initializationCount++; return true }
        override fun load(url: String, headers: Map<String, String>, userAgent: String?) { loads += PlaybackRequest(url, headers, userAgent) }
        override fun play() = Unit
        override fun pause() = Unit
        override fun stop() = Unit
        override fun seek(positionMs: Long) { absoluteSeeks += positionMs }
        override fun seekRelative(deltaMs: Long) { relativeSeeks += deltaMs }
        override fun setVolume(volume: Int) = Unit
        override fun setMute(mute: Boolean) = Unit
        override fun selectAudioTrack(trackId: Int) { audioTracks += trackId }
        override fun selectSubtitleTrack(trackId: Int) = Unit
        override fun observe(listener: (PlaybackEvent) -> Unit) { listeners += listener }
        override fun release() { releaseCount++ }
        fun emit(event: PlaybackEvent) { listeners.forEach { it(event) } }
    }
}
