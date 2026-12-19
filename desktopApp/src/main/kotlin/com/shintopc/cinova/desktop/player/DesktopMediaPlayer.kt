package com.shintopc.cinova.desktop.player

enum class PlaybackState {
    IDLE, LOADING, PLAYING, PAUSED, BUFFERING, ENDED, ERROR, STOPPED
}

data class PlaybackError(val code: Int, val message: String, val cause: Throwable? = null)

data class MediaTrack(
    val id: Int,
    val type: String,
    val title: String? = null,
    val language: String? = null,
    val selected: Boolean = false,
    val external: Boolean = false,
)

data class PlaybackSnapshot(
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val seekable: Boolean = false,
    val volume: Int = 70,
    val muted: Boolean = false,
    val buffering: Boolean = false,
    val hardwareDecoder: String? = null,
    val aspectRatio: String? = null,
    val hardwareDecodingMode: String = "auto-safe",
    val playbackSpeed: Double = 1.0,
    val scaleMode: String = "fit",
    val tracks: List<MediaTrack> = emptyList(),
)

sealed interface PlaybackEvent {
    data class StateChanged(val state: PlaybackState) : PlaybackEvent
    data class PositionChanged(val positionMs: Long) : PlaybackEvent
    data class DurationChanged(val durationMs: Long) : PlaybackEvent
    data class VolumeChanged(val volume: Int) : PlaybackEvent
    data class TrackChanged(val type: String, val trackId: Int) : PlaybackEvent
    data class SnapshotChanged(val snapshot: PlaybackSnapshot) : PlaybackEvent
    data class Error(val error: PlaybackError) : PlaybackEvent
    object Ready : PlaybackEvent
}

interface DesktopMediaPlayer {
    fun initialize(): Boolean = true
    fun load(url: String, headers: Map<String, String> = emptyMap(), userAgent: String? = null)
    fun play()
    fun pause()
    fun stop()
    fun seek(positionMs: Long)
    fun setVolume(volume: Int)
    fun setMute(mute: Boolean)
    fun selectAudioTrack(trackId: Int)
    fun selectSubtitleTrack(trackId: Int)
    fun disableSubtitles() = selectSubtitleTrack(-1)
    fun loadSubtitleFile(path: String) = Unit
    fun setSubtitleDelay(delayMs: Long) = Unit
    fun setAudioDelay(delayMs: Long) = Unit
    fun seekRelative(deltaMs: Long) = Unit
    fun setAspectRatio(ratio: String?) = Unit
    fun setScaleMode(mode: String) = Unit
    fun setPlaybackSpeed(speed: Double) = Unit
    fun setSubtitleFontSize(size: Int) = Unit
    fun setSubtitlePosition(positionPercent: Int) = Unit
    fun frameStepForward() = Unit
    fun frameStepBackward() = Unit
    fun setHardwareDecoding(mode: String) = Unit
    fun setFullscreen(fullscreen: Boolean) = Unit
    fun observe(listener: (PlaybackEvent) -> Unit)
    fun release()
    val state: PlaybackState
}
