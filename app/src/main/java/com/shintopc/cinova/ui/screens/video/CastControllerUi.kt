/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.google.android.gms.cast.MediaTrack
import com.shintopc.cinova.cast.CastSupport
import com.shintopc.cinova.cast.CastUiState
import com.shintopc.cinova.data.model.VideoItem
import com.shintopc.cinova.online.OnlineKind
import com.shintopc.cinova.online.OnlineSession
import com.shintopc.cinova.stream.StreamFormat
import com.shintopc.cinova.stream.StreamRepository
import com.shintopc.cinova.stream.StreamRequest
import com.shintopc.cinova.ui.components.DockJunctionCorner
import com.shintopc.cinova.ui.components.DockOuterCorner
import com.shintopc.cinova.ui.components.DockStandaloneCorner
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlin.math.roundToLong

/**
 * Remote playback surface shown inside VideoPlayerModal when Chromecast is active,
 * keeping play/pause, seeking, volume, and disconnect synchronized with the receiver.
 */
@Composable
fun RemoteCastPlayerOverlay(
    castState: CastUiState,
    compact: Boolean,
    onSwitchDevice: () -> Unit,
    onDisconnectAndRestoreLocal: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val p = LocalMtPalette.current
    var showTracks by remember { mutableStateOf(false) }

    var draggingSeek by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val dur = castState.durationMs.coerceAtLeast(1L)
    val currentFraction = if (draggingSeek) dragFraction else (castState.positionMs.toFloat() / dur).coerceIn(0f, 1f)

    Box(
        modifier
            .fillMaxSize()
            .background(Color(0xFF0B0C10)),
    ) {
        if (!castState.posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = castState.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.25f,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xCC0B0C10), Color(0x990B0C10), Color(0xEE0B0C10)),
                    ),
                ),
        )

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 16.dp else 28.dp, vertical = if (compact) 12.dp else 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = p.accent.copy(alpha = 0.18f),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.CastConnected, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Casting to ${castState.deviceName ?: "TV"}",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val textTracks = remember(castState.tracks) { castState.tracks.filter { it.type == MediaTrack.TYPE_TEXT } }
                    if (textTracks.isNotEmpty()) {
                        IconButton(onClick = { showTracks = !showTracks }) {
                            Icon(Icons.Default.ClosedCaption, "Subtitles", tint = Color.White)
                        }
                    }
                    IconButton(onClick = { CastSupport.openExpandedController(context) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, "Expanded controller", tint = Color.White)
                    }
                    TextButton(onClick = onSwitchDevice) {
                        Text("Switch TV", color = p.accent, fontSize = 12.sp)
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    castState.mediaTitle ?: "Casting video",
                    color = Color.White,
                    fontSize = if (compact) 15.sp else 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                castState.mediaSubtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                    Spacer(Modifier.height(2.dp))
                    Text(sub, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                castState.errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Spacer(Modifier.height(6.dp))
                    Text(err, color = Color(0xFFFF6B6B), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(if (compact) 8.dp else 16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    if (!castState.isLive) {
                        IconButton(onClick = { CastSupport.seekBy(context, -10_000L) }) {
                            Icon(Icons.Default.Replay10, "Back 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = p.accent,
                        modifier = Modifier
                            .size(if (compact) 46.dp else 56.dp)
                            .clip(CircleShape)
                            .clickable { CastSupport.togglePlayPause(context) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (castState.isBuffering) {
                                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                            } else {
                                Icon(
                                    if (castState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (castState.isPlaying) "Pause" else "Play",
                                    tint = Color.Black,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                    if (!castState.isLive) {
                        IconButton(onClick = { CastSupport.seekBy(context, 10_000L) }) {
                            Icon(Icons.Default.Forward10, "Forward 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }

            Column(Modifier.fillMaxWidth()) {
                if (!castState.isLive && castState.durationMs > 0L) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(formatCastTime((currentFraction * dur).roundToLong()), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                        Slider(
                            value = currentFraction,
                            onValueChange = {
                                draggingSeek = true
                                dragFraction = it
                            },
                            onValueChangeFinished = {
                                val target = (dragFraction * dur).roundToLong()
                                CastSupport.seekRemote(context, target)
                                draggingSeek = false
                            },
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        )
                        Text(formatCastTime(castState.durationMs), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
                    }
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = { CastSupport.setMuted(context, !castState.isMuted) }) {
                            Icon(
                                if (castState.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                "Mute",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Slider(
                            value = castState.volume.toFloat(),
                            onValueChange = { CastSupport.setVolume(context, it.toDouble()) },
                            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White.copy(alpha = 0.85f)),
                            modifier = Modifier.width(120.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val pos = CastSupport.disconnect(context, stopCasting = true)
                            onDisconnectAndRestoreLocal(pos)
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) {
                        Text("Play on phone", fontSize = 12.sp)
                    }
                }
            }
        }

        if (showTracks) {
            val textTracks = castState.tracks.filter { it.type == MediaTrack.TYPE_TEXT }
            Dialog(onDismissRequest = { showTracks = false }) {
                Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFF181A20)) {
                    Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TV Subtitles", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { CastSupport.selectTextTrack(context, null); showTracks = false }) {
                            Text("Off", color = if (castState.activeTrackIds.isEmpty()) p.accent else Color.White)
                        }
                        textTracks.forEach { t ->
                            val selected = t.id in castState.activeTrackIds
                            TextButton(onClick = { CastSupport.selectTextTrack(context, t.id); showTracks = false }) {
                                Text(t.name, color = if (selected) p.accent else Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Mini Cast Controller docked above the bottom bar while browsing CINOVA during a Cast session. */
@Composable
fun MiniCastBar(
    attachedToNav: Boolean,
    onOpenExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val castState by CastSupport.state.collectAsState()
    val p = LocalMtPalette.current
    val visible = castState.isConnected && castState.mediaLoaded

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val shape = if (attachedToNav) {
            RoundedCornerShape(topStart = DockOuterCorner, topEnd = DockOuterCorner, bottomStart = DockJunctionCorner, bottomEnd = DockJunctionCorner)
        } else {
            RoundedCornerShape(DockStandaloneCorner)
        }
        Surface(
            shape = shape,
            color = Color(0xFF181920),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (attachedToNav) 0.dp else 12.dp, vertical = if (attachedToNav) 0.dp else 6.dp)
                .clip(shape)
                .clickable(onClick = onOpenExpanded),
        ) {
            Column {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!castState.posterUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = castState.posterUrl,
                                contentDescription = castState.mediaTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Default.Tv, null, tint = p.accent, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            castState.mediaTitle ?: "Casting media",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "Casting to ${castState.deviceName ?: "TV"}",
                            color = p.accent,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { CastSupport.togglePlayPause(context) }) {
                        if (castState.isBuffering) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        } else {
                            Icon(
                                if (castState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                if (castState.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                            )
                        }
                    }
                    IconButton(onClick = { CastSupport.disconnect(context, stopCasting = true) }) {
                        Icon(Icons.Default.Close, "Stop casting", tint = Color.White.copy(alpha = 0.78f))
                    }
                }
                if (!castState.isLive && castState.durationMs > 0L) {
                    LinearProgressIndicator(
                        progress = { (castState.positionMs.toFloat() / castState.durationMs).coerceIn(0f, 1f) },
                        color = p.accent,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                    )
                }
            }
        }
    }
}

/** In-app Expanded Cast Controller sheet opened from MiniCastBar or player controls. */
@Composable
fun ExpandedCastDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val castState by CastSupport.state.collectAsState()
    LaunchedEffect(castState.isConnected) {
        if (!castState.isConnected) onDismiss()
    }
    if (!castState.isConnected) return
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF121318),
            tonalElevation = 10.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(18.dp).heightIn(max = 560.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.CastConnected, null, tint = LocalMtPalette.current.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("Expanded Cast Controller", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { CastSupport.openExpandedController(context) }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, "System Cast controller", tint = Color.White.copy(alpha = 0.85f))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, "Close", tint = Color.White.copy(alpha = 0.8f))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(340.dp).clip(RoundedCornerShape(16.dp))) {
                    RemoteCastPlayerOverlay(
                        castState = castState,
                        compact = true,
                        onSwitchDevice = {
                            val act = com.lagradost.cloudstream3.CommonActivity.activity
                            if (act != null) CastSupport.pickDevice(act)
                        },
                        onDisconnectAndRestoreLocal = { onDismiss() },
                    )
                }
            }
        }
    }
}

/**
 * Integrates Chromecast device selection, Remote Playback Mode, and Media3 state sync
 * inside [VideoPlayerModal] without inflating the main player method's register count.
 */
@Composable
fun BoxScope.VideoPlayerCastBridge(
    video: VideoItem,
    originalRequest: StreamRequest,
    player: Player,
    compact: Boolean,
    isLive: Boolean,
    showDialog: Boolean,
    onDismissDialog: () -> Unit,
    onOpenDialog: () -> Unit,
    onRestorePosition: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val castState by CastSupport.state.collectAsState()
    val onlineState by OnlineSession.state.collectAsState()
    var activeRemoteForVideo by remember(video.id) { mutableStateOf(false) }

    LaunchedEffect(castState.isConnected, castState.mediaLoaded, castState.streamUrl) {
        if (castState.isConnected && castState.mediaLoaded) {
            if (activeRemoteForVideo || castState.streamUrl == originalRequest.url || castState.streamUrl == onlineState?.link?.url) {
                activeRemoteForVideo = true
                if (player.isPlaying) player.pause()
            }
        } else if (activeRemoteForVideo && !castState.isConnected) {
            activeRemoteForVideo = false
            val pos = castState.lastSyncedPositionMs
            if (!isLive && pos > 0L) {
                onRestorePosition(pos)
            }
            player.play()
        }
    }

    if (activeRemoteForVideo && castState.isConnected) {
        RemoteCastPlayerOverlay(
            castState = castState,
            compact = compact,
            onSwitchDevice = onOpenDialog,
            onDisconnectAndRestoreLocal = { pos ->
                activeRemoteForVideo = false
                if (!isLive && pos > 0L) {
                    onRestorePosition(pos)
                }
                player.play()
            },
            onBack = onBack,
            modifier = Modifier.matchParentSize(),
        )
    }

    if (showDialog) {
        val currentReq = StreamRepository.requestFor(video.uri) ?: originalRequest
        val request = buildVideoCastRequest(
            video = video,
            streamReq = currentReq,
            onlineState = onlineState?.takeIf { video.id.startsWith("online:") },
            positionMs = player.currentPosition.coerceAtLeast(0L),
            isLive = isLive,
            onPauseLocal = { player.pause() },
            onRemoteStarted = { activeRemoteForVideo = true },
        )
        CastDeviceDialog(
            request = request,
            onDismiss = onDismissDialog,
        )
    }
}

private fun buildVideoCastRequest(
    video: VideoItem,
    streamReq: StreamRequest,
    onlineState: OnlineSession.State?,
    positionMs: Long,
    isLive: Boolean,
    onPauseLocal: () -> Unit,
    onRemoteStarted: () -> Unit,
): CastMediaRequest {
    val link = onlineState?.link
    if (link != null && onlineState != null) {
        val allHeaders = buildMap {
            putAll(link.headers)
            if (!link.referer.isNullOrBlank() && keys.none { it.equals("Referer", ignoreCase = true) }) {
                put("Referer", link.referer)
            }
        }
        return CastMediaRequest(
            url = link.url,
            title = onlineState.detail.name,
            subtitle = onlineState.episode?.let { e -> listOfNotNull(e.season?.let { "S$it" }, e.episode?.let { "E$it" }, e.name).joinToString(" ") },
            posterUrl = onlineState.detail.posterUrl,
            headers = allHeaders,
            isHls = link.isHls,
            isDash = link.isDash,
            isLive = onlineState.detail.kind == OnlineKind.LIVE || isLive,
            positionMs = positionMs,
            subtitles = onlineState.subtitles.map { CastSupport.Sub(it.language, it.url, it.headers) },
            onPauseLocal = onPauseLocal,
            onRemoteStarted = onRemoteStarted,
        )
    }
    val allHeaders = buildMap {
        putAll(streamReq.headers)
        streamReq.userAgent?.takeIf { it.isNotBlank() }?.let { if (keys.none { k -> k.equals("User-Agent", true) }) put("User-Agent", it) }
        streamReq.referer?.takeIf { it.isNotBlank() }?.let { if (keys.none { k -> k.equals("Referer", true) }) put("Referer", it) }
        streamReq.origin?.takeIf { it.isNotBlank() }?.let { if (keys.none { k -> k.equals("Origin", true) }) put("Origin", it) }
        streamReq.cookie?.takeIf { it.isNotBlank() }?.let { if (keys.none { k -> k.equals("Cookie", true) }) put("Cookie", it) }
    }
    return CastMediaRequest(
        url = streamReq.url,
        title = streamReq.title.ifBlank { video.title },
        subtitle = streamReq.group ?: video.folderName.takeIf { it.isNotBlank() },
        posterUrl = streamReq.logoUrl,
        headers = allHeaders,
        isHls = streamReq.format == StreamFormat.HLS,
        isDash = streamReq.format == StreamFormat.DASH,
        isLive = isLive,
        drmScheme = streamReq.drmScheme,
        positionMs = positionMs,
        subtitles = streamReq.subtitles.map { CastSupport.Sub(it.label, it.url, allHeaders) },
        onPauseLocal = onPauseLocal,
        onRemoteStarted = onRemoteStarted,
    )
}

private fun formatCastTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
