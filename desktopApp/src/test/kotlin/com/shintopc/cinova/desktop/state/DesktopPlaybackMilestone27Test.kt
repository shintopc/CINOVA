package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.desktop.player.DesktopMediaPlayer
import com.shintopc.cinova.desktop.player.MediaTrack
import com.shintopc.cinova.desktop.player.PlaybackEvent
import com.shintopc.cinova.desktop.player.PlaybackSnapshot
import com.shintopc.cinova.desktop.player.PlaybackState
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlaybackMilestone27Test {

    private class FakePlayer : DesktopMediaPlayer {
        val calls = mutableListOf<String>()
        private var listener: ((PlaybackEvent) -> Unit)? = null
        override var state: PlaybackState = PlaybackState.IDLE

        override fun load(url: String, headers: Map<String, String>, userAgent: String?) { calls += "load:$url" }
        override fun play() { calls += "play" }
        override fun pause() { calls += "pause" }
        override fun stop() { calls += "stop" }
        override fun seek(positionMs: Long) { calls += "seek:$positionMs" }
        override fun setVolume(volume: Int) { calls += "vol:$volume" }
        override fun setMute(mute: Boolean) { calls += "mute:$mute" }
        override fun selectAudioTrack(trackId: Int) { calls += "aid:$trackId" }
        override fun selectSubtitleTrack(trackId: Int) { calls += "sid:$trackId" }
        override fun disableSubtitles() { calls += "sid:off" }
        override fun setSubtitleDelay(delayMs: Long) { calls += "subdelay:$delayMs" }
        override fun setPlaybackSpeed(speed: Double) { calls += "speed:$speed" }
        override fun setScaleMode(mode: String) { calls += "scale:$mode" }
        override fun setAspectRatio(ratio: String?) { calls += "aspect:${ratio ?: "auto"}" }
        override fun setSubtitleFontSize(size: Int) { calls += "subsize:$size" }
        override fun frameStepForward() { calls += "fstep:+" }
        override fun frameStepBackward() { calls += "fstep:-" }
        override fun observe(listener: (PlaybackEvent) -> Unit) { this.listener = listener }
        override fun release() { calls += "release" }

        fun emitSnapshot(snapshot: PlaybackSnapshot) {
            listener?.invoke(PlaybackEvent.SnapshotChanged(snapshot))
        }
    }

    @Test
    fun `speed subtitle toggle audio cycle scale aspect and frame step work`() {
        val fake = FakePlayer()
        val ctrl = DesktopPlaybackController()
        ctrl.attach(fake)
        fake.emitSnapshot(
            PlaybackSnapshot(
                tracks = listOf(
                    MediaTrack(1, "audio", "English", "en", selected = true),
                    MediaTrack(2, "audio", "Malayalam", "ml", selected = false),
                    MediaTrack(10, "sub", "English", "en", selected = true),
                ),
            ),
        )

        ctrl.updatePlaybackSpeed(1.5)
        assertEquals(1.5, ctrl.playbackSpeed, 0.001)
        ctrl.adjustPlaybackSpeed(1.0) // clamped to 2.0
        assertEquals(2.0, ctrl.playbackSpeed, 0.001)
        ctrl.resetPlaybackSpeed()
        assertEquals(1.0, ctrl.playbackSpeed, 0.001)

        ctrl.cycleAudioTrack()
        assertTrue("aid:2" in fake.calls)

        ctrl.toggleSubtitles()
        assertFalse(ctrl.subtitlesEnabled)
        assertTrue("sid:off" in fake.calls)
        ctrl.toggleSubtitles()
        assertTrue(ctrl.subtitlesEnabled)
        assertTrue("sid:10" in fake.calls)

        ctrl.adjustSubtitleDelay(250)
        assertEquals(250L, ctrl.subtitleDelayMs)
        ctrl.resetSubtitleDelay()
        assertEquals(0L, ctrl.subtitleDelayMs)

        ctrl.updateScaleMode("crop")
        assertEquals("crop", ctrl.scaleMode)
        ctrl.updateAspectRatio("2.35:1")
        assertEquals("2.35:1", ctrl.aspectRatio)
        ctrl.updateSubtitleFontSize(52)
        assertEquals(52, ctrl.subtitleFontSize)
        ctrl.frameStepForward()
        ctrl.frameStepBackward()
        assertTrue("fstep:+" in fake.calls && "fstep:-" in fake.calls)
    }

    @Test
    fun `player preferences persist across reloads`() {
        val backing = mutableMapOf<String, String>()
        val kv = object : KeyValueStore {
            override fun getString(key: String): String? = backing[key]
            override fun putString(key: String, value: String) { backing[key] = value }
            override fun getInt(key: String, default: Int): Int = backing[key]?.toIntOrNull() ?: default
            override fun putInt(key: String, value: Int) { backing[key] = value.toString() }
            override fun getLong(key: String, default: Long): Long = backing[key]?.toLongOrNull() ?: default
            override fun putLong(key: String, value: Long) { backing[key] = value.toString() }
            override fun remove(key: String) { backing.remove(key) }
            override fun contains(key: String): Boolean = key in backing
        }
        val provider = object : KeyValueStoreProvider {
            override fun store(name: String): KeyValueStore = kv
        }

        val p1 = DesktopUiPreferences { provider }
        p1.updateDefaultPlaybackSpeed(1.25)
        p1.updateSubtitleFontSize(56)
        p1.updateDefaultAudioLanguage("ml")
        p1.updateDefaultSubtitleLanguage("en")
        p1.updateDefaultAspectRatio("16:9")
        p1.updateAutoplayNextEpisode(true)
        p1.updateShowNextEpisodePrompt(false)

        val p2 = DesktopUiPreferences { provider }
        p2.load()
        assertEquals(1.25, p2.defaultPlaybackSpeed, 0.001)
        assertEquals(56, p2.subtitleFontSize)
        assertEquals("ml", p2.defaultAudioLanguage)
        assertEquals("en", p2.defaultSubtitleLanguage)
        assertEquals("16:9", p2.defaultAspectRatio)
        assertTrue(p2.autoplayNextEpisode)
        assertFalse(p2.showNextEpisodePrompt)
    }
}
