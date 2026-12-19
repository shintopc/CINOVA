package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.player.DesktopMediaPlayer
import com.shintopc.cinova.desktop.player.MediaTrack
import com.shintopc.cinova.desktop.player.PlaybackError
import com.shintopc.cinova.desktop.player.PlaybackEvent
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.player.PlaybackSnapshot
import com.shintopc.cinova.desktop.player.PlaybackState

data class PlaybackMetadata(
    val title: String,
    val subtitle: String = "",
    val logoUrl: String? = null,
    val isLive: Boolean = false,
    val contentType: String = "Video",
    val mediaApi: String? = null,
    val mediaId: String? = null,
    val episodeData: String? = null,
    val episodeLabel: String? = null,
    val isEpisode: Boolean = false,
    val resumePositionMs: Long = 0L,
)

/** Shared state and controls for all desktop video sources; native details stay behind DesktopMediaPlayer. */
@Stable
class DesktopPlaybackController {
    var state by mutableStateOf(PlaybackState.IDLE)
        private set
    var snapshot by mutableStateOf(PlaybackSnapshot())
        private set
    var error by mutableStateOf<PlaybackError?>(null)
        private set
    var request by mutableStateOf<PlaybackRequest?>(null)
        private set
    var metadata by mutableStateOf<PlaybackMetadata?>(null)
        private set
    var isFullscreen by mutableStateOf(false)
        private set
    var isAttached by mutableStateOf(false)
        private set
    var subtitleDelayMs by mutableStateOf(0L)
        private set
    var audioDelayMs by mutableStateOf(0L)
        private set
    var playbackSpeed by mutableStateOf(1.0)
        private set
    var scaleMode by mutableStateOf("fit")
        private set
    var aspectRatio by mutableStateOf<String?>(null)
        private set
    var subtitleFontSize by mutableStateOf(44)
        private set
    var subtitlePosition by mutableStateOf(95)
        private set
    var subtitlesEnabled by mutableStateOf(true)
        private set

    private var player: DesktopMediaPlayer? = null
    private var reconnectInProgress = false
    private var resumeSeekApplied = false
    private var lastSelectedSubTrackId: Int? = null

    companion object {
        val PLAYBACK_SPEEDS = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
        val SCALE_MODES = listOf("fit", "fill", "crop", "original")
    }

    /** Optional hook invoked periodically during playback and forced on pause/stop/ended/detach. */
    var onProgressTick: ((metadata: PlaybackMetadata, positionMs: Long, durationMs: Long, force: Boolean) -> Unit)? = null

    /** Optional hook invoked when playback genuinely reaches [PlaybackState.ENDED]. */
    var onPlaybackEnded: ((metadata: PlaybackMetadata) -> Unit)? = null

    private fun emitProgress(force: Boolean) {
        val meta = metadata ?: return
        if (meta.isLive) return
        val pos = snapshot.positionMs ?: return
        val dur = snapshot.durationMs ?: 0L
        if (pos > 0L) onProgressTick?.invoke(meta, pos, dur, force)
    }

    fun attach(candidate: DesktopMediaPlayer) {
        if (player === candidate) return
        player?.release()
        player = candidate
        isAttached = true
        candidate.observe { event ->
            // Native events can already be queued when a channel is replaced or its pane leaves composition.
            if (player !== candidate) return@observe
            when (event) {
                is PlaybackEvent.StateChanged -> {
                    state = event.state
                    if (event.state != PlaybackState.LOADING && event.state != PlaybackState.BUFFERING) reconnectInProgress = false
                    if (event.state == PlaybackState.PLAYING && !resumeSeekApplied) {
                        val target = metadata?.resumePositionMs ?: 0L
                        if (target > 0L && metadata?.isLive == false && snapshot.seekable) {
                            resumeSeekApplied = true
                            candidate.seek(target)
                        }
                    }
                    if (event.state in setOf(PlaybackState.PAUSED, PlaybackState.STOPPED, PlaybackState.ENDED)) {
                        emitProgress(force = true)
                    }
                    if (event.state == PlaybackState.ENDED) {
                        metadata?.let { meta -> if (!meta.isLive) onPlaybackEnded?.invoke(meta) }
                    }
                }
                is PlaybackEvent.SnapshotChanged -> {
                    snapshot = event.snapshot
                    emitProgress(force = false)
                }
                is PlaybackEvent.Error -> { error = event.error; state = PlaybackState.ERROR; reconnectInProgress = false }
                else -> Unit
            }
        }
        if (!candidate.initialize()) {
            error = error ?: PlaybackError(-10, "The player could not initialize.")
            state = PlaybackState.ERROR
        } else request?.let {
            state = PlaybackState.LOADING
            candidate.load(it.url, it.headers, it.userAgent)
            candidate.play()
        }
    }

    fun open(request: PlaybackRequest, metadata: PlaybackMetadata) {
        val changed = this.request != request
        this.request = request
        this.metadata = metadata
        error = null
        subtitleDelayMs = 0L
        audioDelayMs = 0L
        resumeSeekApplied = false
        if (changed) snapshot = PlaybackSnapshot()
        if (changed || state in setOf(PlaybackState.IDLE, PlaybackState.STOPPED, PlaybackState.ENDED, PlaybackState.ERROR)) {
            player?.let { engine ->
                state = PlaybackState.LOADING
                engine.load(request.url, request.headers, request.userAgent)
                engine.play()
            }
        }
    }

    @Synchronized
    fun reconnect() {
        if (reconnectInProgress || state == PlaybackState.LOADING || state == PlaybackState.BUFFERING) return
        val currentRequest = request ?: return
        val currentMetadata = metadata ?: return
        reconnectInProgress = true
        this.request = null
        open(currentRequest, currentMetadata)
    }

    fun playPause() {
        when (state) {
            PlaybackState.PAUSED -> player?.play()
            PlaybackState.PLAYING, PlaybackState.BUFFERING -> player?.pause()
            PlaybackState.IDLE, PlaybackState.STOPPED, PlaybackState.ENDED, PlaybackState.ERROR -> reconnect()
            else -> Unit
        }
    }

    fun stop() = player?.stop() ?: Unit
    fun seekTo(positionMs: Long) {
        if (metadata?.isLive == false && snapshot.seekable && snapshot.durationMs != null) player?.seek(positionMs)
    }
    fun skipBy(deltaMs: Long) {
        if (metadata?.isLive == false && snapshot.seekable) player?.seekRelative(deltaMs)
    }
    fun setVolume(value: Int) = player?.setVolume(value.coerceIn(0, 100)) ?: Unit
    fun setMuted(value: Boolean) = player?.setMute(value) ?: Unit
    fun selectAudioTrack(track: MediaTrack) { if (track.type == "audio") player?.selectAudioTrack(track.id) }
    fun cycleAudioTrack() {
        val audioTracks = snapshot.tracks.filter { it.type == "audio" }
        if (audioTracks.size <= 1) return
        val currentIdx = audioTracks.indexOfFirst { it.selected }
        val next = audioTracks[(currentIdx + 1) % audioTracks.size]
        selectAudioTrack(next)
    }
    fun selectSubtitleTrack(track: MediaTrack) {
        if (track.type == "sub") {
            lastSelectedSubTrackId = track.id
            subtitlesEnabled = true
            player?.selectSubtitleTrack(track.id)
        }
    }
    fun disableSubtitles() {
        subtitlesEnabled = false
        player?.disableSubtitles()
    }
    fun toggleSubtitles() {
        if (subtitlesEnabled) {
            val active = snapshot.tracks.firstOrNull { it.type == "sub" && it.selected }
            if (active != null) lastSelectedSubTrackId = active.id
            disableSubtitles()
        } else {
            val targetId = lastSelectedSubTrackId
                ?: snapshot.tracks.firstOrNull { it.type == "sub" }?.id
                ?: return
            lastSelectedSubTrackId = targetId
            subtitlesEnabled = true
            player?.selectSubtitleTrack(targetId)
        }
    }
    fun loadSubtitleFile(path: String) {
        subtitlesEnabled = true
        player?.loadSubtitleFile(path)
    }
    fun updateAspectRatio(ratio: String?) {
        aspectRatio = ratio
        player?.setAspectRatio(ratio)
    }
    fun updateScaleMode(mode: String) {
        val safe = mode.lowercase().takeIf { it in SCALE_MODES } ?: "fit"
        scaleMode = safe
        player?.setScaleMode(safe)
    }
    fun updatePlaybackSpeed(speed: Double) {
        val clamped = (Math.round(speed.coerceIn(0.5, 2.0) * 100.0) / 100.0)
        playbackSpeed = clamped
        player?.setPlaybackSpeed(clamped)
    }
    fun adjustPlaybackSpeed(delta: Double) = updatePlaybackSpeed(playbackSpeed + delta)
    fun resetPlaybackSpeed() = updatePlaybackSpeed(1.0)
    fun updateSubtitleFontSize(size: Int) {
        val clamped = size.coerceIn(16, 96)
        subtitleFontSize = clamped
        player?.setSubtitleFontSize(clamped)
    }
    fun updateSubtitlePosition(positionPercent: Int) {
        val clamped = positionPercent.coerceIn(50, 100)
        subtitlePosition = clamped
        player?.setSubtitlePosition(clamped)
    }
    fun frameStepForward() = player?.frameStepForward() ?: Unit
    fun frameStepBackward() = player?.frameStepBackward() ?: Unit
    fun setHardwareDecoding(mode: String) = player?.setHardwareDecoding(mode) ?: Unit
    fun adjustSubtitleDelay(deltaMs: Long) {
        subtitleDelayMs += deltaMs
        player?.setSubtitleDelay(subtitleDelayMs)
    }
    fun resetSubtitleDelay() {
        subtitleDelayMs = 0L
        player?.setSubtitleDelay(0L)
    }
    fun adjustAudioDelay(deltaMs: Long) {
        audioDelayMs += deltaMs
        player?.setAudioDelay(audioDelayMs)
    }
    fun toggleFullscreen() { isFullscreen = !isFullscreen }
    fun requestFullscreen(value: Boolean) { isFullscreen = value }

    fun detach(candidate: DesktopMediaPlayer) {
        if (player !== candidate) return
        emitProgress(force = true)
        player = null
        isAttached = false
        reconnectInProgress = false
        runCatching { candidate.release() }
        state = PlaybackState.IDLE
        snapshot = PlaybackSnapshot()
        error = null
        subtitleDelayMs = 0L
        audioDelayMs = 0L
        isFullscreen = false
        request = null
        metadata = null
    }
}
