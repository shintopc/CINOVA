/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package dev.asfakul.yumeiro.ui.screens.video

import android.app.Activity
import android.content.Context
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
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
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
import dev.asfakul.yumeiro.cast.CastMediaProxy
import dev.asfakul.yumeiro.cast.CastSubtitleServer
import dev.asfakul.yumeiro.cast.CastSupport
import dev.asfakul.yumeiro.cast.DlnaCaster
import dev.asfakul.yumeiro.ui.components.AppMessages
import dev.asfakul.yumeiro.ui.theme.LocalMtPalette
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
    val positionMs: Long = 0L,
    val subtitles: List<CastSupport.Sub> = emptyList(),
    val onPauseLocal: () -> Unit = {},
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

    var castRoutes by remember { mutableStateOf(CastSupport.discoverCastRoutes(context)) }
    var dlnaDevices by remember { mutableStateOf<List<DlnaCaster.Device>>(emptyList()) }
    var scanningDlna by remember { mutableStateOf(true) }
    var scanNonce by remember { mutableIntStateOf(0) }
    var busyMessage by remember { mutableStateOf<String?>(null) }

    val connectedName = remember(castRoutes, scanNonce) {
        if (CastSupport.connected(context)) CastSupport.connectedDeviceName(context) ?: "Chromecast" else null
    }

    DisposableEffect(context) {
        val cc = CastSupport.get(context)
        val mr = runCatching { MediaRouter.getInstance(context.applicationContext) }.getOrNull()
        val selector = cc?.mergedSelector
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

    suspend fun prepareUrl(useProxyAlways: Boolean = false): String {
        val needsProxy = useProxyAlways || request.headers.isNotEmpty()
        if (!needsProxy) return request.url
        return withContext(Dispatchers.IO) {
            CastMediaProxy.register(context, request.url, request.headers)
        } ?: request.url
    }

    fun startChromecast(useProxy: Boolean = false) {
        scope.launch {
            busyMessage = if (useProxy) "Retrying via local proxy…" else "Starting Chromecast…"
            val subs = CastSupport.prepareSubtitles(context, request.subtitles)
            val castUrl = if (useProxy) prepareUrl(useProxyAlways = true) else request.url
            val queued = CastSupport.play(
                context,
                CastSupport.Media(
                    url = castUrl,
                    title = request.title,
                    subtitle = request.subtitle,
                    posterUrl = request.posterUrl,
                    isHls = request.isHls || request.url.contains(".m3u8", ignoreCase = true),
                    isDash = request.isDash || request.url.contains(".mpd", ignoreCase = true),
                    positionMs = request.positionMs,
                    subtitles = subs,
                ),
            ) { ok, err ->
                activity?.runOnUiThread {
                    if (ok) {
                        busyMessage = null
                        request.onPauseLocal()
                        AppMessages.success(context, "Casting ${request.title}")
                        onDismiss()
                    } else if (!useProxy && request.headers.isNotEmpty()) {
                        startChromecast(useProxy = true)
                    } else {
                        busyMessage = null
                        AppMessages.error(context, err?.takeIf { it.isNotBlank() } ?: "TV couldn't play this source — try DLNA or another source")
                    }
                }
            }
            if (!queued) {
                busyMessage = null
                AppMessages.error(context, "Couldn't start Chromecast playback")
            }
        }
    }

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
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Cast, null, tint = p.accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Cast to TV", color = p.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { scanNonce++ }, enabled = !scanningDlna) {
                        Icon(Icons.Default.Refresh, "Rescan", tint = p.textSecondary)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "Close", tint = p.textSecondary)
                    }
                }

                if (CastSubtitleServer.localAddress() == null) {
                    Text(
                        "Connect phone and TV to the same Wi-Fi network for casting.",
                        color = Color(0xFFFFB74D),
                        fontSize = 12.sp,
                    )
                }

                if (busyMessage != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = p.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(busyMessage!!, color = p.textSecondary, fontSize = 13.sp)
                    }
                }

                if (connectedName != null) {
                    CastRowCard(
                        icon = Icons.Default.CastConnected,
                        title = "Play on $connectedName",
                        subtitle = "Connected via Chromecast",
                        accent = p.accent,
                        onClick = { startChromecast() },
                        trailing = {
                            TextButton(onClick = { CastSupport.disconnect(context); scanNonce++ }) {
                                Text("Disconnect", color = Color(0xFFFF6B6B), fontSize = 12.sp)
                            }
                        },
                    )
                }

                Text("Chromecast / Google TV", color = p.textTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                if (castRoutes.isEmpty()) {
                    Text("No Chromecast devices found yet.", color = p.textSecondary, fontSize = 12.sp)
                } else {
                    castRoutes.forEach { route ->
                        CastRowCard(
                            icon = Icons.Default.Cast,
                            title = route.name,
                            subtitle = route.description?.takeIf { it.isNotBlank() } ?: "Chromecast",
                            accent = p.accent,
                            onClick = {
                                busyMessage = "Connecting to ${route.name}…"
                                CastSupport.whenConnected(context) {
                                    activity?.runOnUiThread { startChromecast() }
                                }
                                if (!CastSupport.selectCastRoute(context, route)) {
                                    CastSupport.cancelPendingConnect(context)
                                    busyMessage = null
                                    AppMessages.error(context, "Could not connect to ${route.name}")
                                }
                            },
                        )
                    }
                }

                if (activity != null && CastSupport.available(context)) {
                    TextButton(
                        onClick = {
                            CastSupport.whenConnected(context) {
                                activity.runOnUiThread { startChromecast() }
                            }
                            if (!CastSupport.pickDevice(activity)) {
                                CastSupport.cancelPendingConnect(context)
                                AppMessages.error(context, "Chromecast picker unavailable")
                            }
                        },
                    ) {
                        Text("Open system Chromecast picker", color = p.accent, fontSize = 12.sp)
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Smart TVs (DLNA / UPnP)", color = p.textTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (scanningDlna) CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.5.dp, color = p.textSecondary)
                }
                if (!scanningDlna && dlnaDevices.isEmpty()) {
                    Text("No DLNA TVs found on Wi-Fi.", color = p.textSecondary, fontSize = 12.sp)
                } else {
                    dlnaDevices.forEach { dev ->
                        CastRowCard(
                            icon = Icons.Default.Tv,
                            title = dev.name,
                            subtitle = dev.manufacturer.ifBlank { "DLNA Media Renderer" },
                            accent = Color(0xFF4FC3F7),
                            onClick = {
                                scope.launch {
                                    busyMessage = "Sending to ${dev.name}…"
                                    val castUrl = request.url
                                    val mime = CastSupport.resolveContentType(castUrl, request.isHls, request.isDash)
                                    val res = DlnaCaster.play(context, dev, castUrl, request.title, mime)
                                    busyMessage = null
                                    res.onSuccess {
                                        request.onPauseLocal()
                                        AppMessages.success(context, "Casting to ${dev.name}")
                                        onDismiss()
                                    }.onFailure { err ->
                                        AppMessages.error(context, err.message ?: "DLNA cast failed")
                                    }
                                }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                CastRowCard(
                    icon = Icons.Default.OpenInNew,
                    title = "Cast with external app",
                    subtitle = "Web Video Caster, BubbleUPnP, LocalCast…",
                    accent = p.textSecondary,
                    onClick = {
                        scope.launch {
                            val castUrl = request.url
                            val mime = CastSupport.resolveContentType(castUrl, request.isHls, request.isDash)
                            if (!CastSupport.openExternalCast(context, castUrl, request.title, mime)) {
                                AppMessages.error(context, "No external cast app found")
                            } else {
                                onDismiss()
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun CastRowCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalMtPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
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
            Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = p.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = p.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) trailing()
    }
}
