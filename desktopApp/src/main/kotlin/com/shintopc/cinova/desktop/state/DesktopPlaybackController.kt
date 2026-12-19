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

    private var player: DesktopMediaPlayer? = null
    private var reconnectInProgress = false
    private var resumeSeekApplied = false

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
    fun selectSubtitleTrack(track: MediaTrack) { if (track.type == "sub") player?.selectSubtitleTrack(track.id) }
    fun disableSubtitles() = player?.disableSubtitles() ?: Unit
    fun loadSubtitleFile(path: String) = player?.loadSubtitleFile(path) ?: Unit
    fun setAspectRatio(ratio: String?) = player?.setAspectRatio(ratio) ?: Unit
    fun setHardwareDecoding(mode: String) = player?.setHardwareDecoding(mode) ?: Unit
    fun adjustSubtitleDelay(deltaMs: Long) {
        subtitleDelayMs += deltaMs
        player?.setSubtitleDelay(subtitleDelayMs)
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
