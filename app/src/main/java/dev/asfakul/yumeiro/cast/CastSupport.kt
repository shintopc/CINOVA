/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package dev.asfakul.yumeiro.cast

import dev.asfakul.yumeiro.network.readAtMost
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage
import java.util.concurrent.Executors

/** Cast options: Google's default media receiver (no custom receiver app needed). */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder()
        .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
        .setStopReceiverApplicationWhenEndingSession(true)
        .setCastMediaOptions(
            com.google.android.gms.cast.framework.media.CastMediaOptions.Builder()
                .setMediaSessionEnabled(true)
                .build(),
        )
        .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/**
 * Chromecast for online videos. Optional: devices without Google Play services simply don't show
 * the Cast button. Casting hands the stream URL to the TV, so sources that need special request
 * headers (Referer, cookies) may not play there — the app says so before casting.
 */
object CastSupport {
    private const val TAG = "CastSupport"
    @Volatile private var context: CastContext? = null
    @Volatile private var unavailable = false
    @Volatile private var starting = false
    private val executor by lazy { Executors.newSingleThreadExecutor() }
    private val _ready = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Starts loading the Cast module once, without blocking. `getSharedInstance(context, executor)`
     * returns a Task that completes on [executor]; reading `.result` right away threw "Task is not
     * yet complete", which was caught and marked Cast unavailable for the whole process.
     */
    fun warm(ctx: Context) {
        if (context != null || unavailable || starting) return
        starting = true
        runCatching {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) != ConnectionResult.SUCCESS) {
                unavailable = true; starting = false; return
            }
            val task = if (ctx is Activity) {
                CastContext.getSharedInstance(ctx) { it.run() }
            } else {
                CastContext.getSharedInstance(ctx.applicationContext, executor)
            }
            task.addOnCompleteListener { t ->
                val cc = if (t.isSuccessful) t.result else null
                if (cc != null) {
                    context = cc
                    _ready.value = true
                } else {
                    Log.w(TAG, "cast init failed (will retry on next tap)", t.exception)
                }
                starting = false
            }
        }.onFailure {
            Log.w(TAG, "cast warm failed", it)
            starting = false
        }
    }

    /** True once the Cast module is loaded; starts loading it. For the Cast button. */
    fun ready(ctx: Context): kotlinx.coroutines.flow.StateFlow<Boolean> { warm(ctx); return _ready }

    fun available(ctx: Context): Boolean = get(ctx) != null

    /** The loaded CastContext, or null while it is still loading (or Cast is unavailable). */
    fun get(ctx: Context): CastContext? {
        context?.let { return it }
        warm(ctx)
        return context
    }

    @Volatile
    private var pendingListener: com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession>? = null

    fun cancelPendingConnect(ctx: Context) {
        val prev = pendingListener ?: return
        pendingListener = null
        runCatching {
            get(ctx)?.sessionManager?.removeSessionManagerListener(prev, com.google.android.gms.cast.framework.CastSession::class.java)
        }
    }

    /** Runs [block] once when a cast session starts (or right away if one is running). */
    fun whenConnected(ctx: Context, block: () -> Unit) {
        val cc = get(ctx) ?: return
        if (connected(ctx)) { block(); return }
        cancelPendingConnect(ctx)
        val mgr = cc.sessionManager
        val l = object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
            private fun fire() {
                if (pendingListener === this) pendingListener = null
                mgr.removeSessionManagerListener(this, com.google.android.gms.cast.framework.CastSession::class.java)
                block()
            }
            override fun onSessionStarted(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) = fire()
            override fun onSessionResumed(session: com.google.android.gms.cast.framework.CastSession, wasSuspended: Boolean) = fire()
            override fun onSessionStartFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {
                Log.w(TAG, "onSessionStartFailed: $error")
                if (pendingListener === this) pendingListener = null
                mgr.removeSessionManagerListener(this, com.google.android.gms.cast.framework.CastSession::class.java)
            }
            override fun onSessionStarting(session: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionEnding(session: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionEnded(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
            override fun onSessionResuming(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
            override fun onSessionSuspended(session: com.google.android.gms.cast.framework.CastSession, reason: Int) {}
        }
        pendingListener = l
        mgr.addSessionManagerListener(l, com.google.android.gms.cast.framework.CastSession::class.java)
    }

    fun connected(ctx: Context): Boolean = runCatching { get(ctx)?.sessionManager?.currentCastSession?.isConnected == true }.getOrDefault(false)

    /** Opens the official Cast device picker / controller dialog. */
    fun pickDevice(activity: Activity): Boolean {
        val cc = get(activity) ?: return false
        val selector = cc.mergedSelector ?: return false
        return runCatching {
            val themed = android.view.ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat_Dialog)
            val btn = androidx.mediarouter.app.MediaRouteButton(themed)
            com.google.android.gms.cast.framework.CastButtonFactory.setUpMediaRouteButton(activity.applicationContext, btn)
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
        }.onFailure { Log.w(TAG, "chooser", it) }.getOrDefault(false)
    }

    /** Returns non-default Cast routes currently known to MediaRouter, and triggers an active scan. */
    fun discoverCastRoutes(ctx: Context): List<androidx.mediarouter.media.MediaRouter.RouteInfo> {
        val cc = get(ctx) ?: return emptyList()
        val selector = cc.mergedSelector ?: return emptyList()
        return runCatching {
            val mr = androidx.mediarouter.media.MediaRouter.getInstance(ctx.applicationContext)
            mr.routes.filter { !it.isDefault && it.matchesSelector(selector) }
        }.getOrDefault(emptyList())
    }

    fun selectCastRoute(ctx: Context, route: androidx.mediarouter.media.MediaRouter.RouteInfo): Boolean =
        runCatching {
            route.select()
            true
        }.onFailure { Log.w(TAG, "selectCastRoute", it) }.getOrDefault(false)

    fun disconnect(ctx: Context) {
        runCatching { get(ctx)?.sessionManager?.endCurrentSession(true) }
    }

    fun connectedDeviceName(ctx: Context): String? =
        runCatching { get(ctx)?.sessionManager?.currentCastSession?.castDevice?.friendlyName }.getOrNull()

    fun openExternalCast(ctx: Context, url: String, title: String, mimeType: String): Boolean =
        runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(url), mimeType)
                putExtra("title", title)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = android.content.Intent.createChooser(intent, "Cast with app").apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        }.onFailure { Log.w(TAG, "openExternalCast", it) }.getOrDefault(false)

    data class Media(
        val url: String, val title: String, val subtitle: String?, val posterUrl: String?, val isHls: Boolean, val isDash: Boolean,
        val positionMs: Long, val subtitles: List<Pair<String, String>> = emptyList(),
    )

    internal fun resolveContentType(url: String, isHls: Boolean, isDash: Boolean): String {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            isHls || path.endsWith(".m3u8") || path.contains(".m3u8") -> "application/x-mpegURL"
            isDash || path.endsWith(".mpd") -> "application/dash+xml"
            path.endsWith(".webm") -> "video/webm"
            path.endsWith(".mkv") -> "video/x-matroska"
            else -> "video/mp4"
        }
    }

    /** Starts [media] on the connected device. Returns false when nothing is connected. */
    fun play(ctx: Context, media: Media, onResult: ((Boolean, String?) -> Unit)? = null): Boolean {
        val session = runCatching { get(ctx)?.sessionManager?.currentCastSession }.getOrNull() ?: return false
        val client = session.remoteMediaClient ?: return false
        watchSessionEnd(ctx)
        val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            putString(MediaMetadata.KEY_TITLE, media.title)
            media.subtitle?.let { putString(MediaMetadata.KEY_SUBTITLE, it) }
            media.posterUrl?.let { addImage(WebImage(Uri.parse(it))) }
        }
        // Cast receivers show only TTML, WebVTT and CEA-608/708 (developers.google.com/cast/docs/media);
        // SRT tracks were sent as application/x-subrip and never appeared. Send the formats it can show.
        val tracks = castableSubtitles(media.subtitles).mapIndexed { i, (label, url, type) ->
            MediaTrack.Builder((i + 1).toLong(), MediaTrack.TYPE_TEXT).setName(label).setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(url).setContentType(type).build()
        }
        val info = MediaInfo.Builder(media.url)
            .setContentUrl(media.url)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(resolveContentType(media.url, media.isHls, media.isDash))
            .setMetadata(meta)
            .apply { if (tracks.isNotEmpty()) setMediaTracks(tracks) }
            .build()
        return runCatching {
            val req = MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .setCurrentTime(media.positionMs.coerceAtLeast(0L))
                .build()
            client.load(req).setResultCallback { res ->
                val ok = res.status.isSuccess
                if (!ok) Log.w(TAG, "remote load failed: code=${res.status.statusCode} msg=${res.status.statusMessage}")
                onResult?.invoke(ok, res.status.statusMessage)
            }
            true
        }.onFailure { Log.w(TAG, "load", it) }.getOrDefault(false)
    }

    /** One subtitle the player has: [url] is http(s), file:// or content://. */
    data class Sub(val label: String, val url: String, val headers: Map<String, String> = emptyMap())

    /**
     * R17 (G3 proposal): makes every subtitle castable. WebVTT and TTML links pass through; SRT (and
     * links with no extension whose text is SRT) is fetched, converted to WebVTT on the phone and
     * served to the TV by [CastSubtitleServer]. A subtitle that can't be fetched or converted is left
     * out, never fatal. Runs on IO; call before [play].
     */
    suspend fun prepareSubtitles(ctx: Context, subs: List<Sub>): List<Pair<String, String>> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            subs.mapNotNull { sub ->
                if (castableSubtitles(listOf(sub.label to sub.url)).isNotEmpty()) return@mapNotNull sub.label to sub.url
                val text = runCatching { readText(ctx, sub) }.onFailure { Log.w(TAG, "subtitle fetch", it) }.getOrNull()
                    ?: return@mapNotNull null
                if (!SrtToVtt.looksLikeSrt(text)) return@mapNotNull null
                val url = CastSubtitleServer.register(SrtToVtt.convert(text)) ?: return@mapNotNull null
                Log.i(TAG, "subtitle ${sub.label}: SRT converted to WebVTT for Cast")
                // The local URL ends in .vtt, so castableSubtitles types it as text/vtt in play().
                sub.label to url
            }
        }

    private fun readText(ctx: Context, sub: Sub): String? {
        val uri = Uri.parse(sub.url)
        val bytes: ByteArray = when (uri.scheme?.lowercase()) {
            "http", "https" -> {
                val req = okhttp3.Request.Builder().url(sub.url).apply { sub.headers.forEach { (k, v) -> header(k, v) } }.build()
                dev.asfakul.yumeiro.network.NetworkClient.get(ctx).newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return null
                    val body = r.body ?: return null
                    if (body.contentLength() > CastSubtitleServer.MAX_BYTES) return null
                    body.byteStream().use { it.readAtMost(CastSubtitleServer.MAX_BYTES + 1) }
                }
            }
            "file", null -> java.io.File(uri.path ?: sub.url).takeIf { it.length() in 1..CastSubtitleServer.MAX_BYTES.toLong() }?.readBytes() ?: return null
            "content" -> ctx.contentResolver.openInputStream(uri)?.use { it.readAtMost(CastSubtitleServer.MAX_BYTES + 1) } ?: return null
            else -> return null
        }
        if (bytes.size > CastSubtitleServer.MAX_BYTES) return null
        return dev.asfakul.yumeiro.online.subtitles.SubtitleArchive.decode(bytes)
    }

    /** Stops the subtitle server when the cast session ends (added once, at the first play). */
    private val sessionEndWatch = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun watchSessionEnd(ctx: Context) {
        if (!sessionEndWatch.compareAndSet(false, true)) return
        val mgr = get(ctx)?.sessionManager ?: run { sessionEndWatch.set(false); return }
        mgr.addSessionManagerListener(object : com.google.android.gms.cast.framework.SessionManagerListener<com.google.android.gms.cast.framework.CastSession> {
            override fun onSessionEnded(session: com.google.android.gms.cast.framework.CastSession, error: Int) {
                CastSubtitleServer.stop()
                CastMediaProxy.stop()
            }
            override fun onSessionStarted(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) {}
            override fun onSessionResumed(session: com.google.android.gms.cast.framework.CastSession, wasSuspended: Boolean) {}
            override fun onSessionStartFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
            override fun onSessionStarting(session: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionEnding(session: com.google.android.gms.cast.framework.CastSession) {}
            override fun onSessionResuming(session: com.google.android.gms.cast.framework.CastSession, sessionId: String) {}
            override fun onSessionResumeFailed(session: com.google.android.gms.cast.framework.CastSession, error: Int) {}
            override fun onSessionSuspended(session: com.google.android.gms.cast.framework.CastSession, reason: Int) {}
        }, com.google.android.gms.cast.framework.CastSession::class.java)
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
}
