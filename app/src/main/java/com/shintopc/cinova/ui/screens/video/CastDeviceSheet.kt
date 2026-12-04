/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.video

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.mediarouter.media.MediaRouter
import com.shintopc.cinova.cast.CastConnectionState
import com.shintopc.cinova.cast.CastMediaProxy
import com.shintopc.cinova.cast.CastSubtitleServer
import com.shintopc.cinova.cast.CastSupport
import com.shintopc.cinova.cast.DlnaCaster
import com.shintopc.cinova.stream.DrmScheme
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CastMediaRequest(
    val url: String,
    val title: String,
    val subtitle: String? = null,
    val posterUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val isLive: Boolean = false,
    val drmScheme: DrmScheme = DrmScheme.NONE,
    val positionMs: Long = 0L,
    val subtitles: List<CastSupport.Sub> = emptyList(),
    val onPauseLocal: () -> Unit = {},
    val onRemoteStarted: () -> Unit = {},
)

@Composable
fun CastDeviceDialog(
    request: CastMediaRequest,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = com.lagradost.cloudstream3.CommonActivity.activity ?: (context as? Activity)
    val p = LocalMtPalette.current
    val scope = rememberCoroutineScope()
    val castState by CastSupport.state.collectAsState()

    var castRoutes by remember { mutableStateOf(CastSupport.discoverCastRoutes(context)) }
    var dlnaDevices by remember { mutableStateOf<List<DlnaCaster.Device>>(emptyList()) }
    var scanningDlna by remember { mutableStateOf(true) }
    var scanNonce by remember { mutableIntStateOf(0) }
    var loadingMessage by remember { mutableStateOf<String?>(null) }
    var localError by remember { mutableStateOf<String?>(null) }

    val compatibility = remember(request.url, request.headers, request.drmScheme, request.isHls, request.isDash) {
        CastSupport.checkStreamCompatibility(
            url = request.url,
            headers = request.headers,
            drmScheme = request.drmScheme,
            isHls = request.isHls,
            isDash = request.isDash,
        )
    }

    // Always re-attach MediaRouter active scan once CastContext becomes ready.
    DisposableEffect(context, castState.sdkReady, scanNonce) {
        val cc = CastSupport.get(context)
        val mr = runCatching { MediaRouter.getInstance(context.applicationContext) }.getOrNull()
        val selector = cc?.mergedSelector
        if (cc != null && selector != null) {
            castRoutes = CastSupport.discoverCastRoutes(context)
        }
        val cb = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) {
                castRoutes = CastSupport.discoverCastRoutes(context)
            }
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) {
                castRoutes = CastSupport.discoverCastRoutes(context)
            }
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) {
                castRoutes = CastSupport.discoverCastRoutes(context)
            }
        }
        if (mr != null && selector != null) {
            runCatching { mr.addCallback(selector, cb, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN) }
        }
        onDispose {
            if (mr != null) runCatching { mr.removeCallback(cb) }
        }
    }

    LaunchedEffect(scanNonce) {
        scanningDlna = true
        dlnaDevices = DlnaCaster.discover(context)
        scanningDlna = false
    }

    suspend fun registerProxyUrl(): String? = withContext(Dispatchers.IO) {
        CastMediaProxy.register(context, request.url, request.headers)
    }

    fun startChromecast(useProxy: Boolean = false) {
        if (!compatibility.supported) {
            localError = compatibility.blockingReason
            return
        }
        localError = null
        scope.launch {
            loadingMessage = if (useProxy) "Retrying via Wi-Fi proxy…" else "Loading on Chromecast…"
            val subs = CastSupport.prepareSubtitles(context, request.subtitles)
            val castUrl = if (useProxy) {
                registerProxyUrl() ?: run {
                    loadingMessage = null
                    localError = "Connect phone and TV to the same Wi-Fi to proxy this stream."
                    return@launch
                }
            } else {
                request.url
            }
            val queued = CastSupport.play(
                context,
                CastSupport.Media(
                    url = castUrl,
                    originalUrl = request.url,
                    title = request.title,
                    subtitle = request.subtitle,
                    posterUrl = request.posterUrl,
                    isHls = request.isHls || request.url.contains(".m3u8", ignoreCase = true),
                    isDash = request.isDash || request.url.contains(".mpd", ignoreCase = true),
                    isLive = request.isLive,
                    positionMs = request.positionMs,
                    subtitles = subs,
                ),
            ) { ok, err ->
                activity?.runOnUiThread {
                    val canRetryProxy = !useProxy && (
                        request.headers.isNotEmpty() ||
                            request.isHls ||
                            request.isDash ||
                            request.url.contains(".m3u8", ignoreCase = true) ||
                            request.url.contains(".mpd", ignoreCase = true)
                        )
                    if (ok) {
                        loadingMessage = null
                        localError = null
                        request.onPauseLocal()
                        request.onRemoteStarted()
                        AppMessages.success(context, "Casting ${request.title}")
                        onDismiss()
                    } else if (canRetryProxy) {
                        startChromecast(useProxy = true)
                    } else {
                        loadingMessage = null
                        localError = err?.takeIf { it.isNotBlank() } ?: "TV couldn't play this source — try another source or external cast."
                    }
                }
            }
            if (!queued) {
                loadingMessage = null
                localError = "Cast session is not ready yet. Please try tapping the TV again."
            }
        }
    }

    val statusBannerText = when {
        loadingMessage != null -> loadingMessage
        castState.connectionState == CastConnectionState.CONNECTING -> "Connecting to ${castState.deviceName ?: "TV"}…"
        castState.connectionState == CastConnectionState.DISCONNECTING -> "Disconnecting…"
        else -> null
    }
    val effectiveError = localError ?: castState.errorMessage

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF141519),
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier
                    .padding(18.dp)
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(
                        if (castState.isConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                        null,
                        tint = if (castState.isConnected) p.accent else p.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Cast to TV", color = p.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        val subStatus = when (castState.connectionState) {
                            CastConnectionState.CONNECTED -> "Connected to ${castState.deviceName ?: "TV"}"
                            CastConnectionState.CONNECTING -> "Connecting to ${castState.deviceName ?: "TV"}…"
                            CastConnectionState.DISCONNECTING -> "Disconnecting…"
                            CastConnectionState.ERROR -> "Connection error"
                            CastConnectionState.DISCONNECTED -> if (scanningDlna || !castState.sdkReady) "Searching for devices…" else "Select a device"
                        }
                        Text(subStatus, color = p.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { localError = null; scanNonce++ }) {
                        Icon(Icons.Default.Refresh, "Rescan devices", tint = p.textSecondary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "Close", tint = p.textSecondary)
                    }
                }

                if (CastSubtitleServer.localAddress() == null) {
                    BannerNotice(
                        icon = Icons.Default.Info,
                        text = "Connect phone and TV to the same Wi-Fi network for casting.",
                        tint = Color(0xFFFFB74D),
                    )
                }

                compatibility.blockingReason?.let { reason ->
                    BannerNotice(icon = Icons.Default.ErrorOutline, text = reason, tint = Color(0xFFFF6B6B))
                } ?: compatibility.warning?.let { warn ->
                    BannerNotice(icon = Icons.Default.Info, text = warn, tint = Color(0xFFFFB74D))
                }

                effectiveError?.let { err ->
                    BannerNotice(icon = Icons.Default.ErrorOutline, text = err, tint = Color(0xFFFF6B6B))
                }

                statusBannerText?.let { msg ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(msg, color = p.textSecondary, fontSize = 13.sp)
                    }
                }

                if (castState.isConnected) {
                    CastRowCard(
                        icon = Icons.Default.CastConnected,
                        title = if (compatibility.supported) "Cast to ${castState.deviceName ?: "TV"}" else "Connected to ${castState.deviceName ?: "TV"}",
                        subtitle = if (castState.mediaLoaded && castState.mediaTitle != null) "Now playing: ${castState.mediaTitle}" else "Ready to cast",
                        accent = p.accent,
                        enabled = compatibility.supported,
                        onClick = { startChromecast(useProxy = false) },
                        trailing = {
                            TextButton(onClick = { CastSupport.disconnect(context, stopCasting = true); scanNonce++ }) {
                                Text("Disconnect", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                            }
                        },
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Chromecast / Google TV", color = p.textTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (!castState.sdkReady && castState.sdkAvailable) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp, color = p.textSecondary)
                    }
                }

                when {
                    !castState.sdkAvailable -> Text(
                        "Google Cast services unavailable on this device. Use DLNA or external cast below.",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                    )
                    castRoutes.isEmpty() -> Text(
                        if (!castState.sdkReady) "Initializing Google Cast discovery…" else "Searching for Chromecast devices on Wi-Fi…",
                        color = p.textSecondary,
                        fontSize = 12.sp,
                    )
                    else -> castRoutes.forEach { route ->
                        CastRowCard(
                            icon = Icons.Default.Cast,
                            title = route.name,
                            subtitle = route.description?.takeIf { it.isNotBlank() } ?: "Google Cast",
                            accent = p.accent,
                            enabled = compatibility.supported,
                            onClick = {
                                if (!compatibility.supported) {
                                    localError = compatibility.blockingReason
                                    return@CastRowCard
                                }
                                localError = null
                                loadingMessage = "Connecting to ${route.name}…"
                                CastSupport.whenConnected(
                                    context,
                                    onError = { err ->
                                        activity?.runOnUiThread {
                                            loadingMessage = null
                                            localError = err
                                        }
                                    },
                                ) {
                                    activity?.runOnUiThread { startChromecast(useProxy = false) }
                                }
                                if (!CastSupport.selectCastRoute(context, route)) {
                                    CastSupport.cancelPendingConnect(context)
                                    loadingMessage = null
                                    localError = "Could not connect to ${route.name}"
                                }
                            },
                        )
                    }
                }

                if (activity != null && castState.sdkReady) {
                    TextButton(
                        onClick = {
                            if (!compatibility.supported) {
                                localError = compatibility.blockingReason
                                return@TextButton
                            }
                            localError = null
                            CastSupport.whenConnected(
                                context,
                                onError = { err ->
                                    activity.runOnUiThread {
                                        loadingMessage = null
                                        localError = err
                                    }
                                },
                            ) {
                                activity.runOnUiThread { startChromecast(useProxy = false) }
                            }
                            if (!CastSupport.pickDevice(activity)) {
                                CastSupport.cancelPendingConnect(context)
                                localError = "System Chromecast picker is unavailable right now."
                            }
                        },
                    ) {
                        Text("Open Google Cast system picker", color = p.accent, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Smart TVs (DLNA / UPnP)", color = p.textTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (scanningDlna) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = p.textSecondary)
                }
                if (!scanningDlna && dlnaDevices.isEmpty()) {
                    Text("No DLNA Smart TVs found on Wi-Fi.", color = p.textSecondary, fontSize = 12.sp)
                } else {
                    dlnaDevices.forEach { dev ->
                        CastRowCard(
                            icon = Icons.Default.Tv,
                            title = dev.name,
                            subtitle = dev.manufacturer.ifBlank { "DLNA Media Renderer" },
                            accent = Color(0xFF4FC3F7),
                            enabled = compatibility.supported,
                            onClick = {
                                if (!compatibility.supported) {
                                    localError = compatibility.blockingReason
                                    return@CastRowCard
                                }
                                scope.launch {
                                    localError = null
                                    loadingMessage = "Sending to ${dev.name}…"
                                    val castUrl = if (request.headers.isNotEmpty()) {
                                        registerProxyUrl() ?: request.url
                                    } else {
                                        request.url
                                    }
                                    val mime = CastSupport.resolveContentType(request.url, request.isHls, request.isDash)
                                    val res = DlnaCaster.play(context, dev, castUrl, request.title, mime)
                                    loadingMessage = null
                                    res.onSuccess {
                                        request.onPauseLocal()
                                        AppMessages.success(context, "Casting to ${dev.name}")
                                        onDismiss()
                                    }.onFailure { err ->
                                        localError = err.message ?: "DLNA cast failed"
                                    }
                                }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                CastRowCard(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    title = "Cast with external app",
                    subtitle = "Web Video Caster, BubbleUPnP, LocalCast…",
                    accent = p.textSecondary,
                    onClick = {
                        val mime = CastSupport.resolveContentType(request.url, request.isHls, request.isDash)
                        if (!CastSupport.openExternalCast(context, request.url, request.title, mime)) {
                            localError = "No external cast app found"
                        } else {
                            onDismiss()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun BannerNotice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = tint, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

@Composable
private fun CastRowCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalMtPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = if (enabled) 0.06f else 0.03f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (enabled) accent else p.textTertiary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) p.textPrimary else p.textTertiary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = p.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing()
    }
}
