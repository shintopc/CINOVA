/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.cast

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.CastStatusCodes
import com.google.android.gms.cast.MediaError
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManager
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.MediaIntentReceiver
import com.google.android.gms.cast.framework.media.NotificationOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage
import com.shintopc.cinova.network.readAtMost
import com.shintopc.cinova.stream.DrmScheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Cast options: Google's Default Media Receiver + Notification + Expanded Controller. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        val targetActivity = CastExpandedControllerActivity::class.qualifiedName!!
        val buttonActions = listOf(
            MediaIntentReceiver.ACTION_REWIND,
            MediaIntentReceiver.ACTION_TOGGLE_PLAYBACK,
            MediaIntentReceiver.ACTION_FORWARD,
            MediaIntentReceiver.ACTION_STOP_CASTING,
        )
        val notificationOptions = NotificationOptions.Builder()
            .setTargetActivityClassName(targetActivity)
            .setActions(buttonActions, intArrayOf(1, 3))
            .setSkipStepMs(30_000L)
            .build()

        val mediaOptions = CastMediaOptions.Builder()
            .setNotificationOptions(notificationOptions)
            .setExpandedControllerActivityClassName(targetActivity)
            .setMediaSessionEnabled(true)
            .build()

        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .setResumeSavedSession(true)
            .setEnableReconnectionService(true)
            .setCastMediaOptions(mediaOptions)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

enum class CastConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR,
}

data class CastTrackInfo(
    val id: Long,
    val name: String,
    val contentType: String?,
    val type: Int,
)

data class CastUiState(
    val sdkAvailable: Boolean = true,
    val sdkReady: Boolean = false,
    val connectionState: CastConnectionState = CastConnectionState.DISCONNECTED,
    val deviceName: String? = null,
    val errorMessage: String? = null,
    val mediaLoaded: Boolean = false,
    val mediaTitle: String? = null,
    val mediaSubtitle: String? = null,
    val posterUrl: String? = null,
    val streamUrl: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isLive: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Double = 1.0,
    val isMuted: Boolean = false,
    val tracks: List<CastTrackInfo> = emptyList(),
    val activeTrackIds: List<Long> = emptyList(),
    val lastSyncedPositionMs: Long = 0L,
    val lastSyncedUrl: String? = null,
) {
    val isConnected: Boolean get() = connectionState == CastConnectionState.CONNECTED
    val isConnecting: Boolean get() = connectionState == CastConnectionState.CONNECTING
}

/**
 * Full Chromecast sender manager built on Google Cast Android SDK:
 * - Persistent SessionManagerListener for start, resume, suspend, reconnect & disconnect
 * - RemoteMediaClient.Callback + ProgressListener for real-time state & position sync
 * - Cast.Listener for receiver volume & mute sync
 * - Pre-cast stream compatibility diagnostics & detailed Cast error decoding
 */
object CastSupport {
    private const val TAG = "CastSupport"

    private val _state = MutableStateFlow(CastUiState())
    val state: StateFlow<CastUiState> = _state.asStateFlow()

    private val _ready = MutableStateFlow(false)

    @Volatile private var castContext: CastContext? = null
    @Volatile private var unavailable = false
    @Volatile private var starting = false
    @Volatile private var userInitiatedDisconnect = false
    private val globalSessionListenerAttached = AtomicBoolean(false)
    private val executor by lazy { Executors.newSingleThreadExecutor() }

    @Volatile private var activeClient: RemoteMediaClient? = null
    @Volatile private var activeSession: CastSession? = null

    @Volatile
    private var pendingConnectAction: (() -> Unit)? = null
    @Volatile
    private var pendingConnectError: ((String) -> Unit)? = null

    fun warm(ctx: Context) {
        if (castContext != null || unavailable || starting) return
        starting = true
        runCatching {
            val gmsStatus = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx)
            if (gmsStatus != ConnectionResult.SUCCESS) {
                Log.w(TAG, "Google Play Services unavailable (status=$gmsStatus)")
                unavailable = true
                starting = false
                _state.update { it.copy(sdkAvailable = false, sdkReady = false) }
                return
            }
            val task = if (ctx is Activity) {
                CastContext.getSharedInstance(ctx) { it.run() }
            } else {
                CastContext.getSharedInstance(ctx.applicationContext, executor)
            }
            task.addOnCompleteListener { t ->
                val cc = if (t.isSuccessful) t.result else null
                if (cc != null) {
                    castContext = cc
                    _ready.value = true
                    _state.update { it.copy(sdkAvailable = true, sdkReady = true) }
                    attachGlobalSessionListener(ctx.applicationContext, cc.sessionManager)
                    syncFromSession(ctx.applicationContext, cc.sessionManager.currentCastSession)
                } else {
                    Log.w(TAG, "CastContext init failed (will retry when requested)", t.exception)
                }
                starting = false
            }
        }.onFailure {
            Log.w(TAG, "Cast warm error", it)
            starting = false
        }
    }

    /** Re-syncs session state on Activity resume or after backgrounding. */
    fun restoreSession(ctx: Context) {
        val cc = get(ctx) ?: return
        attachGlobalSessionListener(ctx.applicationContext, cc.sessionManager)
        syncFromSession(ctx.applicationContext, cc.sessionManager.currentCastSession)
    }

    fun ready(ctx: Context): StateFlow<Boolean> {
        warm(ctx)
        return _ready
    }

    fun available(ctx: Context): Boolean = get(ctx) != null

    fun get(ctx: Context): CastContext? {
        castContext?.let { return it }
        warm(ctx)
        return castContext
    }

    fun connected(ctx: Context): Boolean =
        runCatching { get(ctx)?.sessionManager?.currentCastSession?.isConnected == true }.getOrDefault(false)

    fun connectedDeviceName(ctx: Context): String? =
        runCatching { get(ctx)?.sessionManager?.currentCastSession?.castDevice?.friendlyName }.getOrNull()

    fun cancelPendingConnect(ctx: Context) {
        pendingConnectAction = null
        pendingConnectError = null
        Log.d(TAG, "Cancelled pending cast connect action")
    }

    /** Registers [block] to run as soon as a CastSession is connected (or immediately if connected). */
    fun whenConnected(ctx: Context, onError: ((String) -> Unit)? = null, block: () -> Unit) {
        if (connected(ctx)) {
            block()
            return
        }
        get(ctx)
        pendingConnectAction = block
        pendingConnectError = onError
    }

    /** Opens the official Cast device picker / controller dialog. */
    fun pickDevice(activity: Activity): Boolean {
        val cc = get(activity) ?: return false
        val selector = cc.mergedSelector ?: return false
        return runCatching {
            val themed = android.view.ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat_Dialog)
            val btn = androidx.mediarouter.app.MediaRouteButton(themed)
            CastButtonFactory.setUpMediaRouteButton(activity.applicationContext, btn)
            btn.routeSelector = selector
            if (!btn.showDialog()) {
                androidx.mediarouter.app.MediaRouteChooserDialog(themed).apply {
                    routeSelector = selector
                    setOnDismissListener {
                        val session = runCatching { cc.sessionManager.currentCastSession }.getOrNull()
                        if (session == null || (!session.isConnected && !session.isConnecting)) {
                            cancelPendingConnect(activity)
                        }
                    }
                }.show()
            }
            true
        }.onFailure { Log.w(TAG, "pickDevice failed", it) }.getOrDefault(false)
    }

    /** Lists non-default Cast routes currently known to MediaRouter. */
    fun discoverCastRoutes(ctx: Context): List<MediaRouter.RouteInfo> {
        val cc = get(ctx) ?: return emptyList()
        val selector = cc.mergedSelector ?: return emptyList()
        return runCatching {
            val mr = MediaRouter.getInstance(ctx.applicationContext)
            mr.routes.filter { !it.isDefault && it.matchesSelector(selector) }
        }.getOrDefault(emptyList())
    }

    fun selectCastRoute(ctx: Context, route: MediaRouter.RouteInfo): Boolean =
        runCatching {
            userInitiatedDisconnect = false
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTING,
                    deviceName = route.name,
                    errorMessage = null,
                )
            }
            Log.i(TAG, "Selecting Cast route: ${route.name} (${route.id})")
            route.select()
            true
        }.onFailure {
            Log.w(TAG, "selectCastRoute failed", it)
            _state.update { s ->
                s.copy(
                    connectionState = CastConnectionState.ERROR,
                    errorMessage = "Could not select ${route.name}",
                )
            }
        }.getOrDefault(false)

    fun disconnect(ctx: Context, stopCasting: Boolean = true): Long {
        val lastPos = _state.value.lastSyncedPositionMs
        userInitiatedDisconnect = true
        pendingConnectAction = null
        pendingConnectError = null
        _state.update { it.copy(connectionState = CastConnectionState.DISCONNECTING) }
        runCatching {
            if (stopCasting) activeClient?.stop()
            get(ctx)?.sessionManager?.endCurrentSession(stopCasting)
        }.onFailure { Log.w(TAG, "disconnect error", it) }
        return lastPos
    }

    fun openExpandedController(ctx: Context) {
        runCatching {
            val intent = Intent(ctx, CastExpandedControllerActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        }.onFailure { Log.w(TAG, "openExpandedController failed", it) }
    }

    fun openExternalCast(ctx: Context, url: String, title: String, mimeType: String): Boolean =
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), mimeType)
                putExtra("title", title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Cast with app").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        }.onFailure { Log.w(TAG, "openExternalCast failed", it) }.getOrDefault(false)

    // region Stream Compatibility & Media Types

    data class CompatibilityCheck(
        val supported: Boolean,
        val warning: String? = null,
        val blockingReason: String? = null,
        val requiresProxy: Boolean = false,
    )

    internal fun checkStreamCompatibility(
        url: String,
        headers: Map<String, String> = emptyMap(),
        drmScheme: DrmScheme = DrmScheme.NONE,
        isHls: Boolean = false,
        isDash: Boolean = false,
    ): CompatibilityCheck {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            return CompatibilityCheck(supported = false, blockingReason = "Stream URL is empty.")
        }
        if (drmScheme != DrmScheme.NONE) {
            return CompatibilityCheck(
                supported = false,
                blockingReason = "DRM-protected streams (${drmScheme.name}) cannot play on Chromecast Default Media Receiver.",
            )
        }
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            return CompatibilityCheck(
                supported = false,
                blockingReason = "Chromecast only supports HTTP/HTTPS streams (${scheme.ifBlank { "local" }} is unsupported). Try an external cast app or play on phone.",
            )
        }
        val host = uri?.host?.lowercase().orEmpty()
        if (isLoopbackHost(host)) {
            return CompatibilityCheck(
                supported = false,
                blockingReason = "This stream runs on phone loopback ($host) and is unreachable by TV.",
            )
        }
        val hasRestrictedHeaders = headers.keys.any { k ->
            k.equals("Cookie", ignoreCase = true) ||
                k.equals("Authorization", ignoreCase = true) ||
                k.equals("Referer", ignoreCase = true) ||
                k.equals("Origin", ignoreCase = true)
        }
        val warning = when {
            hasRestrictedHeaders -> "Source uses custom request headers/cookies; CINOVA will fall back to Wi-Fi proxy if TV cannot reach it directly."
            isHls || isDash || resolveContentType(trimmed, isHls, isDash) != "video/mp4" ->
                "Adaptive stream detected; CINOVA will add CORS headers via Wi-Fi proxy if the host blocks direct TV playback."
            else -> null
        }
        return CompatibilityCheck(
            supported = true,
            warning = warning,
            requiresProxy = hasRestrictedHeaders,
        )
    }

    private fun isLoopbackHost(host: String): Boolean {
        if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0.0.0.0") return true
        return runCatching { InetAddress.getByName(host).isLoopbackAddress }.getOrDefault(false)
    }

    internal fun resolveContentType(url: String, isHls: Boolean, isDash: Boolean): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            isHls || path.endsWith(".m3u8") || path.contains(".m3u8") -> "application/x-mpegURL"
            isDash || path.endsWith(".mpd") || path.contains(".mpd") -> "application/dash+xml"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".mkv") -> "video/x-matroska"
            path.endsWith(".ts") -> "video/mp2t"
            else -> "video/mp4"
        }
    }

    internal fun decodeCastError(statusCode: Int, detailedErrorCode: Int?, statusMessage: String?): String {
        detailedErrorCode?.let { code ->
            when (code) {
                MediaError.DetailedErrorCode.MEDIA_NETWORK,
                MediaError.DetailedErrorCode.NETWORK_UNKNOWN,
                MediaError.DetailedErrorCode.SEGMENT_NETWORK,
                MediaError.DetailedErrorCode.HLS_NETWORK_MASTER_PLAYLIST,
                MediaError.DetailedErrorCode.HLS_NETWORK_PLAYLIST,
                MediaError.DetailedErrorCode.HLS_NETWORK_NO_KEY_RESPONSE,
                MediaError.DetailedErrorCode.HLS_NETWORK_KEY_LOAD,
                MediaError.DetailedErrorCode.HLS_NETWORK_INVALID_SEGMENT,
                MediaError.DetailedErrorCode.DASH_NETWORK,
                MediaError.DetailedErrorCode.SMOOTH_NETWORK,
                MediaError.DetailedErrorCode.LOAD_FAILED ->
                    return "TV could not load the stream (network/CORS/HTTP refusal from host)."

                MediaError.DetailedErrorCode.MEDIA_DECODE,
                MediaError.DetailedErrorCode.HLS_SEGMENT_PARSING ->
                    return "TV hardware cannot decode this video or audio codec."

                MediaError.DetailedErrorCode.MEDIAKEYS_UNKNOWN,
                MediaError.DetailedErrorCode.MEDIAKEYS_NETWORK,
                MediaError.DetailedErrorCode.MEDIAKEYS_UNSUPPORTED,
                MediaError.DetailedErrorCode.MEDIAKEYS_WEBCRYPTO ->
                    return "DRM-protected stream cannot be decrypted on this Cast receiver."

                MediaError.DetailedErrorCode.MEDIA_SRC_NOT_SUPPORTED,
                MediaError.DetailedErrorCode.SOURCE_BUFFER_FAILURE,
                MediaError.DetailedErrorCode.MANIFEST_UNKNOWN,
                MediaError.DetailedErrorCode.HLS_MANIFEST_MASTER,
                MediaError.DetailedErrorCode.HLS_MANIFEST_PLAYLIST,
                MediaError.DetailedErrorCode.DASH_MANIFEST_UNKNOWN,
                MediaError.DetailedErrorCode.DASH_NO_INIT ->
                    return "Stream container or manifest format is not supported by Chromecast."

                MediaError.DetailedErrorCode.LOAD_INTERRUPTED ->
                    return "Cast media load was interrupted."

                MediaError.DetailedErrorCode.MEDIA_UNKNOWN -> Unit
                else -> if (!statusMessage.isNullOrBlank()) return statusMessage
            }
        }
        return when (statusCode) {
            CastStatusCodes.TIMEOUT -> "Chromecast timed out while loading the stream."
            CastStatusCodes.NETWORK_ERROR -> "Network error communicating with Chromecast."
            CastStatusCodes.CANCELED -> "Cast request was canceled."
            CastStatusCodes.INTERRUPTED -> "Cast connection was interrupted."
            CastStatusCodes.APPLICATION_NOT_FOUND -> "Cast receiver app was not found on TV."
            CastStatusCodes.APPLICATION_NOT_RUNNING -> "Cast receiver app is not running."
            CastStatusCodes.FAILED -> statusMessage?.takeIf { it.isNotBlank() } ?: "TV failed to play this stream."
            else -> statusMessage?.takeIf { it.isNotBlank() } ?: "Cast error (code $statusCode)"
        }
    }

    // endregion

    // region Media Load & Controls

    data class Media(
        val url: String,
        val title: String,
        val subtitle: String?,
        val posterUrl: String?,
        val isHls: Boolean,
        val isDash: Boolean,
        val positionMs: Long,
        val subtitles: List<Pair<String, String>> = emptyList(),
        val isLive: Boolean = false,
        val originalUrl: String = url,
    )

    fun play(ctx: Context, media: Media, onResult: ((Boolean, String?) -> Unit)? = null): Boolean {
        val cc = get(ctx) ?: return false
        val session = runCatching { cc.sessionManager.currentCastSession }.getOrNull() ?: return false
        val client = session.remoteMediaClient ?: return false
        attachGlobalSessionListener(ctx.applicationContext, cc.sessionManager)
        attachMediaListeners(session, client)

        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            media.subtitle?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            media.posterUrl?.let { runCatching { addImage(WebImage(Uri.parse(it))) } }
        }
        val tracks = castableSubtitles(media.subtitles).mapIndexed { i, (label, url, type) ->
            MediaTrack.Builder((i + 1).toLong(), MediaTrack.TYPE_TEXT)
                .setName(label)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(url)
                .setContentType(type)
                .build()
        }
        val contentType = resolveContentType(media.originalUrl, media.isHls, media.isDash)
        val info = MediaInfo.Builder(media.url)
            .setContentUrl(media.url)
            .setStreamType(if (media.isLive) MediaInfo.STREAM_TYPE_LIVE else MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(contentType)
            .setMetadata(meta)
            .apply { if (tracks.isNotEmpty()) setMediaTracks(tracks) }
            .build()

        _state.update {
            it.copy(
                connectionState = CastConnectionState.CONNECTED,
                deviceName = session.castDevice?.friendlyName ?: it.deviceName,
                errorMessage = null,
                mediaTitle = media.title,
                mediaSubtitle = media.subtitle,
                posterUrl = media.posterUrl,
                streamUrl = media.originalUrl,
                lastSyncedUrl = media.originalUrl,
                isBuffering = true,
                isLive = media.isLive,
                positionMs = media.positionMs.coerceAtLeast(0L),
            )
        }

        return runCatching {
            val req = MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .apply {
                    if (!media.isLive && media.positionMs > 0L) {
                        setCurrentTime(media.positionMs)
                    }
                }
                .build()
            Log.i(TAG, "Loading on Cast (${session.castDevice?.friendlyName}): type=$contentType live=${media.isLive} pos=${media.positionMs}")
            client.load(req).setResultCallback { res ->
                val ok = res.status.isSuccess
                if (ok) {
                    _state.update { it.copy(mediaLoaded = true, errorMessage = null) }
                    onResult?.invoke(true, null)
                } else {
                    val detailed = res.mediaError?.detailedErrorCode
                    val err = decodeCastError(res.status.statusCode, detailed, res.status.statusMessage)
                    Log.w(TAG, "Cast load failed: status=${res.status.statusCode} detailed=$detailed msg=${res.status.statusMessage}")
                    _state.update { it.copy(isBuffering = false, errorMessage = err) }
                    onResult?.invoke(false, err)
                }
            }
            true
        }.onFailure {
            Log.w(TAG, "Cast play exception", it)
            _state.update { s -> s.copy(isBuffering = false, errorMessage = it.message ?: "Cast load error") }
        }.getOrDefault(false)
    }

    fun togglePlayPause(ctx: Context) {
        val client = getClient(ctx) ?: return
        runCatching {
            if (client.isPlaying) client.pause() else client.play()
        }.onFailure { Log.w(TAG, "togglePlayPause failed", it) }
    }

    fun playRemote(ctx: Context) {
        runCatching { getClient(ctx)?.play() }.onFailure { Log.w(TAG, "playRemote failed", it) }
    }

    fun pauseRemote(ctx: Context) {
        runCatching { getClient(ctx)?.pause() }.onFailure { Log.w(TAG, "pauseRemote failed", it) }
    }

    fun seekRemote(ctx: Context, positionMs: Long) {
        val client = getClient(ctx) ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        _state.update { it.copy(positionMs = clamped, lastSyncedPositionMs = clamped) }
        runCatching {
            client.seek(MediaSeekOptions.Builder().setPosition(clamped).build())
        }.onFailure { Log.w(TAG, "seekRemote failed", it) }
    }

    fun seekBy(ctx: Context, deltaMs: Long) {
        val cur = _state.value.positionMs
        val dur = _state.value.durationMs
        val next = (cur + deltaMs).let { t -> if (dur > 0L) t.coerceIn(0L, dur) else t.coerceAtLeast(0L) }
        seekRemote(ctx, next)
    }

    fun setVolume(ctx: Context, volume: Double) {
        val session = runCatching { get(ctx)?.sessionManager?.currentCastSession }.getOrNull() ?: return
        val v = volume.coerceIn(0.0, 1.0)
        _state.update { it.copy(volume = v) }
        runCatching { session.volume = v }.onFailure { Log.w(TAG, "setVolume failed", it) }
    }

    fun setMuted(ctx: Context, muted: Boolean) {
        val session = runCatching { get(ctx)?.sessionManager?.currentCastSession }.getOrNull() ?: return
        _state.update { it.copy(isMuted = muted) }
        runCatching { session.isMute = muted }.onFailure { Log.w(TAG, "setMuted failed", it) }
    }

    fun selectTextTrack(ctx: Context, trackId: Long?) {
        val client = getClient(ctx) ?: return
        val ids = if (trackId == null) longArrayOf() else longArrayOf(trackId)
        runCatching {
            client.setActiveMediaTracks(ids)
            _state.update { it.copy(activeTrackIds = ids.toList()) }
        }.onFailure { Log.w(TAG, "selectTextTrack failed", it) }
    }

    private fun getClient(ctx: Context): RemoteMediaClient? {
        activeClient?.let { return it }
        val session = runCatching { get(ctx)?.sessionManager?.currentCastSession }.getOrNull() ?: return null
        return session.remoteMediaClient?.also { attachMediaListeners(session, it) }
    }

    // endregion

    // region Global Session & Media Sync Listeners

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            Log.i(TAG, "onSessionStarting: ${session.castDevice?.friendlyName}")
            userInitiatedDisconnect = false
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTING,
                    deviceName = session.castDevice?.friendlyName ?: it.deviceName,
                    errorMessage = null,
                )
            }
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            Log.i(TAG, "onSessionStarted: ${session.castDevice?.friendlyName} ($sessionId)")
            attachMediaListeners(session, session.remoteMediaClient)
            syncVolumeFromSession(session)
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTED,
                    deviceName = session.castDevice?.friendlyName,
                    errorMessage = null,
                )
            }
            val action = pendingConnectAction
            pendingConnectAction = null
            pendingConnectError = null
            action?.invoke()
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            val msg = decodeCastError(error, null, null)
            Log.w(TAG, "onSessionStartFailed: code=$error ($msg)")
            detachMediaListeners()
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.ERROR,
                    errorMessage = msg,
                    mediaLoaded = false,
                    isBuffering = false,
                )
            }
            val errCb = pendingConnectError
            pendingConnectAction = null
            pendingConnectError = null
            errCb?.invoke(msg)
        }

        override fun onSessionEnding(session: CastSession) {
            Log.i(TAG, "onSessionEnding: ${session.castDevice?.friendlyName}")
            _state.update { it.copy(connectionState = CastConnectionState.DISCONNECTING) }
        }

        override fun onSessionEnded(session: CastSession, error: Int) {
            Log.i(TAG, "onSessionEnded: error=$error userInitiated=$userInitiatedDisconnect")
            CastSubtitleServer.stop()
            CastMediaProxy.stop()
            detachMediaListeners()
            val unexpectedError = !userInitiatedDisconnect && error != CastStatusCodes.SUCCESS
            val errMsg = if (unexpectedError) decodeCastError(error, null, null) else null
            userInitiatedDisconnect = false
            pendingConnectAction = null
            pendingConnectError = null
            _state.update {
                it.copy(
                    connectionState = if (unexpectedError) CastConnectionState.ERROR else CastConnectionState.DISCONNECTED,
                    deviceName = null,
                    errorMessage = errMsg,
                    mediaLoaded = false,
                    isPlaying = false,
                    isBuffering = false,
                    tracks = emptyList(),
                    activeTrackIds = emptyList(),
                )
            }
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            Log.i(TAG, "onSessionResuming: ${session.castDevice?.friendlyName}")
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTING,
                    deviceName = session.castDevice?.friendlyName ?: it.deviceName,
                    errorMessage = null,
                )
            }
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            Log.i(TAG, "onSessionResumed: ${session.castDevice?.friendlyName} wasSuspended=$wasSuspended")
            attachMediaListeners(session, session.remoteMediaClient)
            syncVolumeFromSession(session)
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTED,
                    deviceName = session.castDevice?.friendlyName,
                    errorMessage = null,
                )
            }
            val action = pendingConnectAction
            pendingConnectAction = null
            pendingConnectError = null
            action?.invoke()
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            val msg = decodeCastError(error, null, null)
            Log.w(TAG, "onSessionResumeFailed: code=$error ($msg)")
            detachMediaListeners()
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.DISCONNECTED,
                    deviceName = null,
                    mediaLoaded = false,
                    isPlaying = false,
                    isBuffering = false,
                )
            }
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            Log.w(TAG, "onSessionSuspended: reason=$reason")
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTING,
                    errorMessage = "Connection interrupted, reconnecting…",
                )
            }
        }
    }

    private val castVolumeListener = object : Cast.Listener() {
        override fun onVolumeChanged() {
            activeSession?.let { syncVolumeFromSession(it) }
        }
    }

    private val progressListener = RemoteMediaClient.ProgressListener { progressMs, durationMs ->
        _state.update { s ->
            val safePos = progressMs.coerceAtLeast(0L)
            s.copy(
                positionMs = safePos,
                durationMs = if (durationMs > 0L) durationMs else s.durationMs,
                lastSyncedPositionMs = if (safePos > 0L) safePos else s.lastSyncedPositionMs,
            )
        }
    }

    private val mediaCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() {
            syncMediaStatus(activeClient)
        }

        override fun onMetadataUpdated() {
            syncMediaStatus(activeClient)
        }

        override fun onMediaError(error: MediaError) {
            val msg = decodeCastError(CastStatusCodes.FAILED, error.detailedErrorCode, error.reason)
            Log.w(TAG, "onMediaError: code=${error.detailedErrorCode} reason=${error.reason} -> $msg")
            _state.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = msg,
                )
            }
        }
    }

    private fun attachGlobalSessionListener(appCtx: Context, mgr: SessionManager) {
        if (!globalSessionListenerAttached.compareAndSet(false, true)) return
        runCatching {
            mgr.addSessionManagerListener(sessionListener, CastSession::class.java)
        }.onFailure {
            globalSessionListenerAttached.set(false)
            Log.w(TAG, "addSessionManagerListener failed", it)
        }
    }

    private fun syncFromSession(appCtx: Context, session: CastSession?) {
        if (session == null || (!session.isConnected && !session.isConnecting)) {
            if (_state.value.connectionState == CastConnectionState.CONNECTED) {
                detachMediaListeners()
                _state.update {
                    it.copy(
                        connectionState = CastConnectionState.DISCONNECTED,
                        deviceName = null,
                        mediaLoaded = false,
                        isPlaying = false,
                        isBuffering = false,
                    )
                }
            }
            return
        }
        if (session.isConnecting) {
            _state.update {
                it.copy(
                    connectionState = CastConnectionState.CONNECTING,
                    deviceName = session.castDevice?.friendlyName,
                )
            }
            return
        }
        attachMediaListeners(session, session.remoteMediaClient)
        syncVolumeFromSession(session)
        _state.update {
            it.copy(
                connectionState = CastConnectionState.CONNECTED,
                deviceName = session.castDevice?.friendlyName,
                errorMessage = null,
            )
        }
    }

    private fun attachMediaListeners(session: CastSession, client: RemoteMediaClient?) {
        if (activeSession !== session) {
            activeSession?.let { old -> runCatching { old.removeCastListener(castVolumeListener) } }
            activeSession = session
            runCatching { session.addCastListener(castVolumeListener) }
        }
        if (activeClient !== client) {
            activeClient?.let { old ->
                runCatching {
                    old.unregisterCallback(mediaCallback)
                    old.removeProgressListener(progressListener)
                }
            }
            activeClient = client
            if (client != null) {
                runCatching {
                    client.registerCallback(mediaCallback)
                    client.addProgressListener(progressListener, 1_000L)
                }
            }
        }
        syncMediaStatus(client)
    }

    private fun detachMediaListeners() {
        activeClient?.let { old ->
            runCatching {
                old.unregisterCallback(mediaCallback)
                old.removeProgressListener(progressListener)
            }
        }
        activeClient = null
        activeSession?.let { old -> runCatching { old.removeCastListener(castVolumeListener) } }
        activeSession = null
    }

    private fun syncVolumeFromSession(session: CastSession) {
        runCatching {
            val vol = session.volume.coerceIn(0.0, 1.0)
            val muted = session.isMute
            _state.update { it.copy(volume = vol, isMuted = muted) }
        }
    }

    private fun syncMediaStatus(client: RemoteMediaClient?) {
        if (client == null) return
        runCatching {
            val status = client.mediaStatus
            val info = client.mediaInfo
            val meta = info?.metadata
            val playerState = status?.playerState ?: MediaStatus.PLAYER_STATE_UNKNOWN
            val idleReason = status?.idleReason ?: MediaStatus.IDLE_REASON_NONE
            val hasMedia = info != null &&
                playerState != MediaStatus.PLAYER_STATE_UNKNOWN &&
                !(playerState == MediaStatus.PLAYER_STATE_IDLE && idleReason == MediaStatus.IDLE_REASON_FINISHED)
            val pos = client.approximateStreamPosition.coerceAtLeast(0L)
            val dur = (info?.streamDuration ?: 0L).coerceAtLeast(0L)
            val tracks = info?.mediaTracks?.map { t ->
                CastTrackInfo(t.id, t.name ?: "Track ${t.id}", t.contentType, t.type)
            }.orEmpty()
            val activeIds = status?.activeTrackIds?.toList().orEmpty()
            val isLive = info?.streamType == MediaInfo.STREAM_TYPE_LIVE
            val title = meta?.getString(MediaMetadata.KEY_TITLE)
            val subtitle = meta?.getString(MediaMetadata.KEY_SUBTITLE)
            val poster = meta?.images?.firstOrNull()?.url?.toString()

            _state.update { s ->
                val errorText = if (playerState == MediaStatus.PLAYER_STATE_IDLE && idleReason == MediaStatus.IDLE_REASON_ERROR) {
                    s.errorMessage ?: "Playback stopped due to a TV receiver error."
                } else {
                    s.errorMessage
                }
                s.copy(
                    mediaLoaded = hasMedia,
                    mediaTitle = title ?: s.mediaTitle,
                    mediaSubtitle = subtitle ?: s.mediaSubtitle,
                    posterUrl = poster ?: s.posterUrl,
                    isPlaying = playerState == MediaStatus.PLAYER_STATE_PLAYING,
                    isBuffering = playerState == MediaStatus.PLAYER_STATE_BUFFERING || playerState == MediaStatus.PLAYER_STATE_LOADING,
                    isLive = isLive,
                    positionMs = pos,
                    durationMs = dur,
                    tracks = tracks,
                    activeTrackIds = activeIds,
                    lastSyncedPositionMs = if (pos > 0L) pos else s.lastSyncedPositionMs,
                    errorMessage = errorText,
                )
            }
        }
    }

    // endregion

    // region Subtitles

    /** One subtitle the player has: [url] is http(s), file:// or content://. */
    data class Sub(val label: String, val url: String, val headers: Map<String, String> = emptyMap())

    suspend fun prepareSubtitles(ctx: Context, subs: List<Sub>): List<Pair<String, String>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            subs.mapNotNull { sub ->
                val direct = castableSubtitles(listOf(sub.label to sub.url)).firstOrNull()
                if (direct != null && sub.headers.isEmpty() && sub.url.startsWith("http", ignoreCase = true)) {
                    return@mapNotNull sub.label to sub.url
                }
                val text = runCatching { readText(ctx, sub) }.onFailure { Log.w(TAG, "subtitle fetch", it) }.getOrNull()
                    ?: return@mapNotNull direct?.let { it.first to it.second }
                val payload = when {
                    sub.url.contains(".vtt", ignoreCase = true) || text.trimStart().startsWith("WEBVTT") -> text
                    SrtToVtt.looksLikeSrt(text) -> SrtToVtt.convert(text)
                    else -> return@mapNotNull direct?.let { it.first to it.second }
                }
                val url = CastSubtitleServer.register(payload) ?: return@mapNotNull null
                Log.i(TAG, "subtitle ${sub.label}: served as WebVTT for Cast")
                sub.label to url
            }
        }

    private fun readText(ctx: Context, sub: Sub): String? {
        val uri = Uri.parse(sub.url)
        val bytes: ByteArray = when (uri.scheme?.lowercase()) {
            "http", "https" -> {
                val req = okhttp3.Request.Builder().url(sub.url).apply { sub.headers.forEach { (k, v) -> header(k, v) } }.build()
                com.shintopc.cinova.network.NetworkClient.get(ctx).newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return null
                    val body = r.body
                    if (body.contentLength() > CastSubtitleServer.MAX_BYTES) return null
                    body.byteStream().use { it.readAtMost(CastSubtitleServer.MAX_BYTES + 1) }
                }
            }
            "file", null -> java.io.File(uri.path ?: sub.url).takeIf { it.length() in 1..CastSubtitleServer.MAX_BYTES.toLong() }?.readBytes() ?: return null
            "content" -> ctx.contentResolver.openInputStream(uri)?.use { it.readAtMost(CastSubtitleServer.MAX_BYTES + 1) } ?: return null
            else -> return null
        }
        if (bytes.size > CastSubtitleServer.MAX_BYTES) return null
        return com.shintopc.cinova.online.subtitles.SubtitleArchive.decode(bytes)
    }

    /** Subtitles a Cast receiver can show, with their MIME type (pure; unit-tested). */
    internal fun castableSubtitles(subs: List<Pair<String, String>>): List<Triple<String, String, String>> = subs.mapNotNull { (label, url) ->
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        when {
            path.endsWith(".vtt") || path.endsWith(".webvtt") -> Triple(label, url, "text/vtt")
            path.endsWith(".ttml") || path.endsWith(".dfxp") || path.endsWith(".xml") -> Triple(label, url, "application/ttml+xml")
            else -> null
        }
    }

    // endregion
}
