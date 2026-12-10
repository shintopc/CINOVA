package com.shintopc.cinova.desktop.player

import com.sun.jna.Native
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class MpvPlayerAdapter(
    private val config: MpvConfiguration = MpvConfiguration(),
) : DesktopMediaPlayer {

    private val lock = Any()
    private var native: MpvNativeLibrary? = null
    private var ctx: com.sun.jna.Pointer? = null
    private val listeners = mutableListOf<(PlaybackEvent) -> Unit>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var currentState = PlaybackState.IDLE
    override val state: PlaybackState get() = currentState

    init {
        tryLoad()
    }

    private fun tryLoad() {
        val path = config.libraryPath ?: System.getProperty("mpv.library.path")
        try {
            native = if (path != null) Native.load(path, MpvNativeLibrary::class.java) else Native.load("mpv", MpvNativeLibrary::class.java)
        } catch (t: Throwable) {
            reportError(PlaybackError(-1, "Failed to load libmpv: ${t.message}", t))
            return
        }
        val c = native!!.mpv_create()
        if (c == null) {
            reportError(PlaybackError(-2, "mpv_create returned null"))
            return
        }
        ctx = c
        val n = native!!
        for ((k, v) in config.toOptionList()) n.mpv_set_option_string(c, k, v)
        val rc = n.mpv_initialize(c)
        if (rc < 0) {
            reportError(PlaybackError(rc, "mpv_initialize failed: ${n.mpv_error_string(rc)}"))
            n.mpv_destroy(c)
            ctx = null
            return
        }
        scope.launch { pollEvents() }
        setState(PlaybackState.IDLE)
    }

    private suspend fun pollEvents() {
        val n = native ?: return
        val c = ctx ?: return
        while (scope.isActive && ctx != null) {
            delay(50)
            // Non-blocking poll; mpv_wait_event with 0 timeout returns immediately.
            // (Real impl would parse event struct; here we keep state consistent.)
        }
    }

    private fun setState(s: PlaybackState) {
        currentState = s
        listeners.forEach { it(PlaybackEvent.StateChanged(s)) }
    }

    private fun reportError(e: PlaybackError) {
        currentState = PlaybackState.ERROR
        listeners.forEach { it(PlaybackEvent.Error(e)) }
    }

    override fun load(url: String, headers: Map<String, String>, userAgent: String?) {
        val n = native ?: return reportError(PlaybackError(-3, "Native library not loaded"))
        val c = ctx ?: return
        synchronized(lock) {
            n.mpv_command(c, arrayOf("loadfile", url, "replace"))
            if (userAgent != null) n.mpv_set_option_string(c, "user-agent", userAgent)
            headers.forEach { (k, v) -> n.mpv_set_option_string(c, "http-header-fields", "$k: $v") }
            setState(PlaybackState.LOADING)
        }
    }

    override fun play() { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "pause", "no")) } }
    override fun pause() { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "pause", "yes")) } }
    override fun stop() { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("stop")) }; setState(PlaybackState.STOPPED) }
    override fun seek(positionMs: Long) { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("seek", (positionMs / 1000.0).toString(), "absolute")) } }
    override fun setVolume(volume: Int) { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "volume", volume.toString())) } }
    override fun setMute(mute: Boolean) { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "mute", if (mute) "yes" else "no")) } }
    override fun selectAudioTrack(trackId: Int) { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "aid", trackId.toString())) } }
    override fun selectSubtitleTrack(trackId: Int) { val c = ctx ?: return; synchronized(lock) { native?.mpv_command(c, arrayOf("set", "sid", trackId.toString())) } }
    override fun setFullscreen(fullscreen: Boolean) { /* embedded window; no-op for PoC */ }
    override fun observe(listener: (PlaybackEvent) -> Unit) { listeners += listener }
    override fun release() {
        scope.cancel()
        val c = ctx
        ctx = null
        if (c != null) native?.mpv_destroy(c)
        native = null
        setState(PlaybackState.IDLE)
    }
}