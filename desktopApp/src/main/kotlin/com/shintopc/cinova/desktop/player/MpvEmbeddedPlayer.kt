package com.shintopc.cinova.desktop.player

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.awt.Canvas
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger

/** Embedded libmpv owner. All context operations and destruction are serialized by [lock]. */
class MpvEmbeddedPlayer(
    private val canvas: Canvas,
    private val config: MpvConfiguration = MpvConfiguration(),
) : DesktopMediaPlayer {
    private val lock = Any()
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<(PlaybackEvent) -> Unit>()
    @Volatile private var pollScope: CoroutineScope? = null
    private var native: MpvNativeLibrary? = null
    private var ctx: Pointer? = null
    @Volatile private var currentState = PlaybackState.IDLE
    @Volatile private var lastFailureDetail: String? = null
    @Volatile private var loaded = false
    @Volatile private var pausedForCache = false
    @Volatile private var paused = false
    @Volatile private var pendingFailureCode: Int? = null
    @Volatile private var pendingFailureSinceNanos: Long = 0L
    override val state: PlaybackState get() = currentState

    override fun initialize(): Boolean = synchronized(lock) {
        if (ctx != null) return@synchronized true
        log.info("Initializing embedded libmpv; canvas displayable=${canvas.isDisplayable}, size=${canvas.width}x${canvas.height}")
        if (!canvas.isDisplayable) return@synchronized fail(-10, "Canvas is not displayable yet")
        val hwnd = try { WindowsHwndExtractor.hwndOf(canvas) } catch (t: Throwable) {
            return@synchronized fail(-10, "HWND acquisition failed: ${t.message}", t)
        }
        log.info("Acquired video HWND=0x${hwnd.toString(16)}")
        val library = try {
            val configured = config.libraryPath
            if (configured.isNullOrBlank()) {
                log.info("Loading libmpv by library name from java.library.path/PATH")
                Native.load("mpv", MpvNativeLibrary::class.java)
            } else {
                val file = File(configured).absoluteFile
                log.info("Configured libmpv path=${file.path}; exists=${file.isFile}")
                if (!file.isFile) return@synchronized fail(-1, "libmpv DLL does not exist: ${file.path}")
                // Windows resolves transitive DLLs through PATH. Keep the directory configurable.
                val dir = file.parent
                val oldPath = System.getenv("PATH").orEmpty()
                if (dir !in oldPath.split(File.pathSeparatorChar)) {
                    System.setProperty("jna.library.path", dir + File.pathSeparator + System.getProperty("jna.library.path", ""))
                    NativeLibraryPath.ensureWindowsPath(dir)
                }
                Native.load(file.path, MpvNativeLibrary::class.java)
            }
        } catch (t: Throwable) {
            log.log(Level.SEVERE, "Failed loading libmpv or a dependent DLL", t)
            return@synchronized fail(-1, "Failed to load libmpv (or a dependent DLL): ${t.message}", t)
        }
        native = library
        val created = try { library.mpv_create() } catch (t: Throwable) {
            log.log(Level.SEVERE, "mpv_create threw", t)
            return@synchronized fail(-2, "mpv_create failed: ${t.message}", t)
        } ?: return@synchronized fail(-2, "mpv_create returned null")
        log.info("mpv_create succeeded")
        ctx = created
        val options = listOf("wid" to hwnd.toString()) + config.toOptionList()
        for ((key, value) in options) {
            val rc = library.mpv_set_option_string(created, key, value)
            log.info("mpv_set_option_string($key) => $rc${if (rc < 0) ", ${library.mpv_error_string(rc)}" else ""}")
            if (rc < 0) {
                destroyLocked()
                return@synchronized fail(rc, "mpv option '$key' rejected: ${library.mpv_error_string(rc)}")
            }
        }
        val rc = library.mpv_initialize(created)
        log.info("mpv_initialize => $rc${if (rc < 0) ", ${library.mpv_error_string(rc)}" else ""}")
        if (rc < 0) {
            destroyLocked()
            return@synchronized fail(rc, "mpv_initialize failed: ${library.mpv_error_string(rc)}")
        }
        val logRc = library.mpv_request_log_messages(created, "info")
        log.info("mpv_request_log_messages(info) => $logRc${if (logRc < 0) ", ${library.mpv_error_string(logRc)}" else ""}")
        observeProperties(library, created)
        currentState = PlaybackState.IDLE
        notify(PlaybackEvent.StateChanged(PlaybackState.IDLE))
        val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        pollScope = eventScope
        eventScope.launch { pollEvents(library, created) }
        true
    }

    private suspend fun pollEvents(library: MpvNativeLibrary, context: Pointer) {
        while (true) {
            val keepPolling = synchronized(lock) {
                if (ctx != context) return
                val pointer = try { library.mpv_wait_event(context, 0.1) }
                catch (t: Throwable) {
                    log.log(Level.SEVERE, "mpv_wait_event failed", t)
                    reportError(PlaybackError(-11, "mpv event polling failed.", t))
                    return@synchronized false
                }
                if (pointer == null) return@synchronized true
                try {
                    val event = MpvEventView(pointer).also { it.read() }
                    if (event.eventId == 0) {
                        finishPendingFailureIfExpired(library)
                        return@synchronized true
                    }
                    val name = runCatching { library.mpv_event_name(event.eventId) }.getOrNull() ?: "unknown"
                    log.info("mpv event id=${event.eventId} name=$name error=${event.error}")
                    when (event.eventId) {
                        21 -> if (loaded) updateActiveState()
                        22 -> event.data?.let { data ->
                            runCatching { MpvPropertyView(data).also { it.read() } }.onSuccess { property ->
                                val propertyName = property.name?.getString(0, "UTF-8").orEmpty()
                                if (propertyName == "pause") paused = propertyFlag(library, context, propertyName) ?: paused
                                if (propertyName == "paused-for-cache") pausedForCache = propertyFlag(library, context, propertyName) ?: pausedForCache
                                refreshSnapshot(library, context, includeTracks = propertyName == "track-list/count")
                                if (propertyName == "pause" || propertyName == "paused-for-cache") updateActiveState()
                            }
                        }
                        2 -> event.data?.let { data ->
                            runCatching { MpvLogMessageView(data).also { it.read() } }.onSuccess { message ->
                                val line = redactedLog("libmpv [${message.levelText()}] ${message.prefixText()}: ${message.messageText()}")
                                log.info(line)
                                httpFailureDetail(line)?.let { lastFailureDetail = it }
                                if (line.contains("timed out", ignoreCase = true) || line.contains("timeout", ignoreCase = true)) {
                                    lastFailureDetail = "connection timed out"
                                }
                                if (line.contains("unsupported codec", ignoreCase = true)) lastFailureDetail = "unsupported codec"
                                if (pendingFailureCode != null && lastFailureDetail != null) finishPendingFailure(library)
                            }.onFailure { log.log(Level.WARNING, "Could not decode mpv log event", it) }
                        }
                        7 -> event.data?.let { data ->
                            runCatching { MpvEndFileView(data).also { it.read() } }.onSuccess { end ->
                                log.info("mpv end-file reason=${end.reason} error=${end.fileError} playlistEntry=${end.playlistEntryId}")
                                if (stateAfterEnd(end.reason, end.fileError) == PlaybackState.ERROR) {
                                    pendingFailureCode = end.fileError
                                    pendingFailureSinceNanos = System.nanoTime()
                                    if (lastFailureDetail != null) finishPendingFailure(library)
                                } else setState(stateAfterEnd(end.reason, end.fileError))
                                loaded = false
                            }.onFailure { log.log(Level.WARNING, "Could not decode mpv end-file event", it) }
                        }
                        8 -> {
                            pendingFailureCode = null
                            loaded = true
                            refreshSnapshot(library, context, includeTracks = true)
                            updateActiveState()
                            notify(PlaybackEvent.Ready)
                        }
                    }
                    finishPendingFailureIfExpired(library)
                } catch (t: Throwable) {
                    log.log(Level.SEVERE, "Could not process mpv event", t)
                }
                true
            }
            if (!keepPolling) return
        }
    }

    private fun finishPendingFailureIfExpired(library: MpvNativeLibrary) {
        if (pendingFailureCode != null && System.nanoTime() - pendingFailureSinceNanos >= 250_000_000L) {
            finishPendingFailure(library)
        }
    }

    private fun finishPendingFailure(library: MpvNativeLibrary) {
        val code = pendingFailureCode ?: return
        pendingFailureCode = null
        val detail = lastFailureDetail ?: library.mpv_error_string(code).orEmpty()
        reportError(PlaybackError(code, playbackErrorMessage(code, detail)))
    }

    override fun load(url: String, headers: Map<String, String>, userAgent: String?) = load(PlaybackRequest(url, headers.toMap(), userAgent))

    fun load(request: PlaybackRequest) {
        val localFile = File(request.url)
        val localUrl = if (localFile.isFile) localFile.absolutePath.replace('\\', '/') else request.url
        synchronized(lock) {
            val n = native ?: run { fail(-3, "libmpv is not loaded"); return }
            val c = ctx ?: run { fail(-3, "libmpv is not initialized"); return }
            lastFailureDetail = null
            pendingFailureCode = null
            loaded = false
            pausedForCache = false
            paused = false
            commandLocked(n, c, listOf("set", "audio-delay", "0"))
            commandLocked(n, c, listOf("set", "sub-delay", "0"))
            val options = perFileOptions(request)
            val args = if (options.isEmpty()) listOf("loadfile", localUrl, "replace")
            else listOf("loadfile", localUrl, "replace", "-1", options)
            if (commandLocked(n, c, args) < 0) return@synchronized
            setState(PlaybackState.LOADING)
        }
    }

    override fun play() { command("set", "pause", "no"); paused = false; updateActiveState() }
    override fun pause() { command("set", "pause", "yes"); paused = true; updateActiveState() }
    override fun stop() { loaded = false; command("stop"); setState(PlaybackState.STOPPED) }
    override fun seek(positionMs: Long) {
        val snap = snapshot ?: return
        if (!snap.seekable || snap.durationMs == null || snap.durationMs <= 0L) return
        command("seek", (positionMs.coerceIn(0L, snap.durationMs) / 1000.0).toString(), "absolute")
    }
    override fun seekRelative(deltaMs: Long) {
        if (snapshot?.seekable != true) return
        command("seek", (deltaMs / 1000.0).toString(), "relative")
    }
    override fun setVolume(volume: Int) { command("set", "volume", volume.coerceIn(0, 100).toString()) }
    override fun setMute(mute: Boolean) { command("set", "mute", if (mute) "yes" else "no") }
    override fun selectAudioTrack(trackId: Int) { command("set", "aid", trackId.toString()); refreshSnapshot(includeTracks = true) }
    override fun selectSubtitleTrack(trackId: Int) { command("set", "sid", trackId.toString()); refreshSnapshot(includeTracks = true) }
    override fun disableSubtitles() { command("set", "sid", "no"); refreshSnapshot(includeTracks = true) }
    override fun loadSubtitleFile(path: String) {
        val file = File(path).absoluteFile
        val validationError = com.shintopc.cinova.subtitles.SubtitleValidator.validateLocalFile(file)
        if (validationError != null) {
            reportError(PlaybackError(-14, validationError))
            return
        }
        command("sub-add", file.path, "select")
    }
    override fun setSubtitleDelay(delayMs: Long) { command("set", "sub-delay", (delayMs / 1000.0).toString()) }
    override fun setAudioDelay(delayMs: Long) { command("set", "audio-delay", (delayMs / 1000.0).toString()) }
    override fun setAspectRatio(ratio: String?) { command("set", "video-aspect-override", ratio ?: "no") }
    override fun setScaleMode(mode: String) {
        when (mode.lowercase()) {
            "fill" -> { command("set", "panscan", "0"); command("set", "keepaspect", "no") }
            "crop" -> { command("set", "keepaspect", "yes"); command("set", "panscan", "1.0") }
            "original" -> { command("set", "keepaspect", "yes"); command("set", "panscan", "0"); command("set", "video-zoom", "0") }
            else -> { command("set", "keepaspect", "yes"); command("set", "panscan", "0") }
        }
    }
    override fun setPlaybackSpeed(speed: Double) {
        command("set", "speed", speed.coerceIn(0.25, 4.0).toString())
    }
    override fun setSubtitleFontSize(size: Int) {
        command("set", "sub-font-size", size.coerceIn(16, 96).toString())
    }
    override fun setSubtitlePosition(positionPercent: Int) {
        command("set", "sub-pos", positionPercent.coerceIn(50, 100).toString())
    }
    override fun frameStepForward() { command("frame-step") }
    override fun frameStepBackward() { command("frame-back-step") }
    override fun setHardwareDecoding(mode: String) {
        val safe = mode.takeIf { it in setOf("auto-safe", "auto", "no") } ?: "auto-safe"
        command("set", "hwdec", safe)
    }
    override fun setFullscreen(fullscreen: Boolean) = Unit

    @Volatile private var snapshot: PlaybackSnapshot? = null

    private fun observeProperties(n: MpvNativeLibrary, c: Pointer) {
        val props = listOf(
            "time-pos" to MPV_FORMAT_DOUBLE, "duration" to MPV_FORMAT_DOUBLE,
            "seekable" to MPV_FORMAT_FLAG, "volume" to MPV_FORMAT_DOUBLE, "mute" to MPV_FORMAT_FLAG,
            "pause" to MPV_FORMAT_FLAG, "paused-for-cache" to MPV_FORMAT_FLAG,
            "hwdec-current" to MPV_FORMAT_STRING, "hwdec" to MPV_FORMAT_STRING,
            "video-aspect-override" to MPV_FORMAT_STRING, "track-list/count" to MPV_FORMAT_INT64,
        )
        props.forEachIndexed { index, (name, format) ->
            val rc = n.mpv_observe_property(c, 100L + index, name, format)
            if (rc < 0) log.fine("mpv_observe_property($name) unavailable: $rc")
        }
    }

    private fun propertyString(n: MpvNativeLibrary, c: Pointer, name: String): String? = synchronized(lock) {
        val ptr = runCatching { n.mpv_get_property_string(c, name) }.getOrNull() ?: return@synchronized null
        try { ptr.getString(0, "UTF-8") } finally { n.mpv_free(ptr) }
    }

    private fun propertyFlag(n: MpvNativeLibrary, c: Pointer, name: String): Boolean? =
        propertyString(n, c, name)?.let { it == "yes" || it == "true" || it == "1" }

    private fun refreshSnapshot(n: MpvNativeLibrary? = native, c: Pointer? = ctx, includeTracks: Boolean = false) {
        if (n == null || c == null) return
        val old = snapshot ?: PlaybackSnapshot()
        fun double(name: String) = propertyString(n, c, name)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        paused = propertyFlag(n, c, "pause") ?: paused
        pausedForCache = propertyFlag(n, c, "paused-for-cache") ?: pausedForCache
        val tracks = if (includeTracks) readTracks(n, c) else old.tracks
        val snap = PlaybackSnapshot(
            positionMs = double("time-pos")?.let { (it * 1000).toLong() },
            durationMs = double("duration")?.let { (it * 1000).toLong() },
            seekable = propertyFlag(n, c, "seekable") ?: false,
            volume = propertyString(n, c, "volume")?.toDoubleOrNull()?.toInt()?.coerceIn(0, 100) ?: old.volume,
            muted = propertyFlag(n, c, "mute") ?: old.muted,
            buffering = propertyFlag(n, c, "paused-for-cache") ?: pausedForCache,
            hardwareDecoder = propertyString(n, c, "hwdec-current")?.takeIf { it.isNotBlank() },
            aspectRatio = propertyString(n, c, "video-aspect-override")?.takeUnless { it == "no" },
            hardwareDecodingMode = propertyString(n, c, "hwdec")?.takeIf { it.isNotBlank() } ?: old.hardwareDecodingMode,
            tracks = tracks,
        )
        snapshot = snap
        notify(PlaybackEvent.SnapshotChanged(snap))
    }

    private fun readTracks(n: MpvNativeLibrary, c: Pointer): List<MediaTrack> {
        val count = propertyString(n, c, "track-list/count")?.toIntOrNull()?.coerceIn(0, 128) ?: return emptyList()
        return (0 until count).mapNotNull { index ->
            val base = "track-list/$index/"
            val type = propertyString(n, c, base + "type") ?: return@mapNotNull null
            if (type !in setOf("audio", "sub")) return@mapNotNull null
            val id = propertyString(n, c, base + "id")?.toIntOrNull() ?: return@mapNotNull null
            MediaTrack(
                id = id,
                type = type,
                title = propertyString(n, c, base + "title")?.takeIf { it.isNotBlank() },
                language = propertyString(n, c, base + "lang")?.takeIf { it.isNotBlank() },
                selected = propertyFlag(n, c, base + "selected") ?: false,
                external = propertyFlag(n, c, base + "external") ?: false,
            )
        }
    }

    private fun updateActiveState() {
        if (!loaded) return
        val next = when {
            pausedForCache -> PlaybackState.BUFFERING
            paused -> PlaybackState.PAUSED
            else -> PlaybackState.PLAYING
        }
        setState(next)
    }

    private fun command(vararg args: String) = synchronized(lock) {
        val n = native ?: return@synchronized
        val c = ctx ?: return@synchronized
        commandLocked(n, c, args.toList())
    }

    private fun commandLocked(n: MpvNativeLibrary, c: Pointer, args: List<String>): Int {
        val rc = n.mpv_command(c, args.toTypedArray())
        log.info("mpv_command(${redactedCommand(args)}) => $rc${if (rc < 0) ", ${n.mpv_error_string(rc)}" else ""}")
        if (rc < 0) reportError(PlaybackError(rc, "mpv command failed: ${args.firstOrNull()} (${n.mpv_error_string(rc)})"))
        return rc
    }

    override fun observe(listener: (PlaybackEvent) -> Unit) { listeners += listener }
    override fun release() {
        val eventScope = synchronized(lock) {
            destroyLocked()
            pollScope.also { pollScope = null }
        }
        eventScope?.cancel()
        setState(PlaybackState.IDLE)
        log.info("Embedded player resources released")
    }

    private fun destroyLocked() {
        val c = ctx
        ctx = null
        if (c != null) runCatching { native?.mpv_destroy(c) }
            .onFailure { log.log(Level.SEVERE, "mpv_destroy failed", it) }
        native = null
        loaded = false
        snapshot = null
        paused = false
        pausedForCache = false
        pendingFailureCode = null
    }

    private fun setState(s: PlaybackState) {
        currentState = s
        log.info("Playback state => $s")
        notify(PlaybackEvent.StateChanged(s))
    }
    private fun reportError(e: PlaybackError): Boolean {
        currentState = PlaybackState.ERROR
        log.log(Level.SEVERE, e.message, e.cause)
        notify(PlaybackEvent.Error(e))
        return false
    }
    private fun fail(code: Int, message: String, cause: Throwable? = null): Boolean = reportError(PlaybackError(code, message, cause))
    private fun notify(event: PlaybackEvent) { listeners.forEach { listener -> runCatching { listener(event) } } }

    companion object { private val log = Logger.getLogger(MpvEmbeddedPlayer::class.java.name) }
}

private const val MPV_FORMAT_STRING = 1
private const val MPV_FORMAT_FLAG = 3
private const val MPV_FORMAT_INT64 = 4
private const val MPV_FORMAT_DOUBLE = 5

/** Public JVM visibility is required because JNA reflects on the structure class and its fields. */
class MpvEventView(pointer: Pointer) : Structure(pointer) {
    @JvmField var eventId: Int = 0
    @JvmField var error: Int = 0
    @JvmField var replyUserdata: Long = 0
    @JvmField var data: Pointer? = null
    override fun getFieldOrder() = listOf("eventId", "error", "replyUserdata", "data")
}

class MpvLogMessageView(pointer: Pointer) : Structure(pointer) {
    @JvmField var prefix: Pointer? = null
    @JvmField var level: Pointer? = null
    @JvmField var text: Pointer? = null
    @JvmField var logLevel: Int = 0
    fun prefixText() = prefix?.getString(0, "UTF-8").orEmpty()
    fun levelText() = level?.getString(0, "UTF-8").orEmpty()
    fun messageText() = text?.getString(0, "UTF-8").orEmpty().trimEnd()
    override fun getFieldOrder() = listOf("prefix", "level", "text", "logLevel")
}

class MpvEndFileView(pointer: Pointer) : Structure(pointer) {
    @JvmField var reason: Int = 0
    @JvmField var fileError: Int = 0
    @JvmField var playlistEntryId: Long = 0
    @JvmField var playlistInsertId: Int = 0
    @JvmField var playlistInsertNumEntries: Int = 0
    override fun getFieldOrder() = listOf("reason", "fileError", "playlistEntryId", "playlistInsertId", "playlistInsertNumEntries")
}

class MpvPropertyView(pointer: Pointer) : Structure(pointer) {
    @JvmField var name: Pointer? = null
    @JvmField var format: Int = 0
    @JvmField var data: Pointer? = null
    override fun getFieldOrder() = listOf("name", "format", "data")
}

/** PATH is cached by the process at startup; this preserves native dependency resolution for JNA. */
private object NativeLibraryPath {
    fun ensureWindowsPath(directory: String) {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        val old = System.getenv("PATH").orEmpty()
        if (directory !in old.split(File.pathSeparatorChar)) {
            val success = DllDirectoryApi.INSTANCE.SetDllDirectoryW(com.sun.jna.WString(directory))
            if (success) log.info("Set Windows DLL search directory to $directory")
            else log.warning("Windows rejected DLL search directory $directory (error=${com.sun.jna.platform.win32.Kernel32.INSTANCE.GetLastError()})")
        }
    }
    private val log = Logger.getLogger(MpvEmbeddedPlayer::class.java.name)

    private interface DllDirectoryApi : com.sun.jna.win32.StdCallLibrary {
        fun SetDllDirectoryW(path: com.sun.jna.WString): Boolean
        companion object {
            val INSTANCE: DllDirectoryApi = Native.load("kernel32", DllDirectoryApi::class.java, com.sun.jna.win32.W32APIOptions.UNICODE_OPTIONS)
        }
    }
}
