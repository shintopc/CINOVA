package com.shintopc.cinova.desktop.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopPlaybackController
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import java.awt.Canvas
import java.io.File
import javax.swing.JFileChooser

/** Reusable desktop playback surface for IPTV, VOD and local media requests. */
@Composable
fun DesktopPlayerPane(
    controller: DesktopPlaybackController,
    request: PlaybackRequest,
    metadata: PlaybackMetadata,
    onClose: () -> Unit,
    onToggleFavourite: (() -> Unit)? = null,
    isFavourite: Boolean = false,
) {
    var canvas by remember { mutableStateOf<Canvas?>(null) }
    var engine by remember { mutableStateOf<DesktopMediaPlayer?>(null) }
    var logo by remember(metadata.logoUrl) { mutableStateOf<ImageBitmap?>(DesktopNetwork.imageCache.peek(metadata.logoUrl)) }

    LaunchedEffect(metadata.logoUrl) {
        if (logo == null && !metadata.logoUrl.isNullOrBlank()) logo = DesktopNetwork.imageCache.load(metadata.logoUrl)
    }
    LaunchedEffect(canvas) {
        val target = canvas ?: return@LaunchedEffect
        if (!target.isDisplayable || engine != null) return@LaunchedEffect
        val created: DesktopMediaPlayer = MpvEmbeddedPlayer(target)
        engine = created
        controller.attach(created)
    }
    LaunchedEffect(request, metadata) { controller.open(request, metadata) }
    DisposableEffect(engine) {
        val attached = engine
        onDispose { if (attached != null) controller.detach(attached) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullscreen = controller.isFullscreen
        val compact = !fullscreen && maxWidth < 950.dp
        val outer = Modifier
            .then(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(if (compact) 440.dp else 340.dp))
            .clip(RoundedCornerShape(if (fullscreen) 0.dp else 14.dp))
            .background(Color(0xFF0C0D10))
            .border(if (fullscreen) 0.dp else 1.dp, CinovaColors.Border, RoundedCornerShape(if (fullscreen) 0.dp else 14.dp))
            .padding(if (fullscreen) 14.dp else 10.dp)

        // Keep PlayerVideoSurface in a single stable Layout node across compact/wide transitions so
        // SwingPanel never tears down its AWT Canvas / Windows HWND on resize.
        Layout(
            modifier = outer,
            content = {
                PlayerVideoSurface(controller, onCanvas = { canvas = it }, modifier = Modifier.fillMaxSize())
                PlayerControls(controller, metadata, logo, onClose, onToggleFavourite, isFavourite, Modifier.fillMaxSize())
            },
        ) { measurables, constraints ->
            val gap = (if (compact) 8.dp else 12.dp).roundToPx()
            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            if (compact) {
                val controlsMinH = measurables[1].minIntrinsicHeight(maxW).coerceAtLeast(180.dp.roundToPx())
                val controlsH = controlsMinH.coerceAtMost((maxH * 0.52f).toInt()).coerceAtLeast(1)
                val videoH = (maxH - controlsH - gap).coerceAtLeast(1)
                val videoPlaceable = measurables[0].measure(Constraints.fixed(maxW, videoH))
                val controlsPlaceable = measurables[1].measure(Constraints.fixed(maxW, controlsH))
                layout(maxW, maxH) {
                    videoPlaceable.placeRelative(0, 0)
                    controlsPlaceable.placeRelative(0, videoH + gap)
                }
            } else {
                val availW = (maxW - gap).coerceAtLeast(2)
                val videoW = ((availW * 2.2f) / 3.2f).toInt().coerceAtLeast(1)
                val controlsW = (availW - videoW).coerceAtLeast(1)
                val videoPlaceable = measurables[0].measure(Constraints.fixed(videoW, maxH))
                val controlsPlaceable = measurables[1].measure(Constraints.fixed(controlsW, maxH))
                layout(maxW, maxH) {
                    videoPlaceable.placeRelative(0, 0)
                    controlsPlaceable.placeRelative(videoW + gap, 0)
                }
            }
        }
    }
}

@Composable
private fun PlayerVideoSurface(
    controller: DesktopPlaybackController,
    onCanvas: (Canvas) -> Unit,
    modifier: Modifier,
) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
        MpvPlayerSurface(Modifier.fillMaxSize()) { if (it.isDisplayable) onCanvas(it) }
        if (controller.state == PlaybackState.LOADING || controller.state == PlaybackState.BUFFERING) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = CinovaColors.OrangePrimary)
        }
        controller.error?.let { error ->
            Column(Modifier.align(Alignment.Center).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(error.message, color = Color(0xFFFFA6A6), maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = controller::reconnect) { Text("Reconnect", color = CinovaColors.OrangeSecondary) }
            }
        }
    }
}

@Composable
private fun PlayerControls(
    controller: DesktopPlaybackController,
    metadata: PlaybackMetadata,
    logo: ImageBitmap?,
    onClose: () -> Unit,
    onToggleFavourite: (() -> Unit)?,
    isFavourite: Boolean,
    modifier: Modifier,
) {
    var showAudioMenu by remember { mutableStateOf(false) }
    var showSubtitleMenu by remember { mutableStateOf(false) }
    var showAspectMenu by remember { mutableStateOf(false) }
    var showDecoderMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableStateOf(-1f) }
    val snapshot = controller.snapshot
    val duration = snapshot.durationMs?.takeIf { it > 0L }
    val seekable = !metadata.isLive && snapshot.seekable && duration != null
    val state = controller.state

    LaunchedEffect(controller.request) { sliderPosition = -1f }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            logo?.let { Image(it, metadata.title, Modifier.size(34.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Fit) }
            Column(Modifier.weight(1f)) {
                Text(metadata.title, color = CinovaColors.TextPrimary, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(metadata.subtitle.ifBlank { metadata.contentType }, color = CinovaColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            onToggleFavourite?.let { TextButton(onClick = it) { Text(if (isFavourite) "★" else "☆", color = CinovaColors.OrangePrimary) } }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Back to list", tint = CinovaColors.TextSecondary) }
        }

        val stateText = when {
            controller.error != null -> "Playback error"
            state == PlaybackState.LOADING -> "Connecting…"
            state == PlaybackState.BUFFERING -> "Buffering…"
            state == PlaybackState.PLAYING && metadata.isLive -> "Live · Playing"
            state == PlaybackState.PLAYING -> "Playing"
            state == PlaybackState.PAUSED -> "Paused"
            state == PlaybackState.ENDED -> "Ended"
            state == PlaybackState.STOPPED -> "Stopped"
            else -> "Ready"
        }
        Text(stateText, color = if (controller.error != null) Color(0xFFFF7777) else CinovaColors.OrangeSecondary,
            style = MaterialTheme.typography.bodySmall)
        Text("Decoder: ${snapshot.hardwareDecoder?.let { if (it == "no") "Software" else it } ?: "detecting"}",
            color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)

        if (seekable) {
            val seconds = duration!! / 1000f
            val position = snapshot.positionMs?.div(1000f)?.coerceIn(0f, seconds) ?: 0f
            Slider(value = sliderPosition.takeIf { it >= 0f } ?: position,
                onValueChange = { sliderPosition = it },
                onValueChangeFinished = { controller.seekTo((sliderPosition * 1000).toLong()); sliderPosition = -1f },
                valueRange = 0f..seconds)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(snapshot.positionMs ?: 0), color = CinovaColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                Text(formatTime(duration), color = CinovaColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            IconButton(onClick = controller::playPause) {
                Icon(if (state == PlaybackState.PLAYING || state == PlaybackState.BUFFERING) Icons.Default.Pause else Icons.Default.PlayArrow,
                    "Play or pause", tint = CinovaColors.OrangePrimary)
            }
            IconButton(onClick = controller::stop) { Icon(Icons.Default.Stop, "Stop", tint = CinovaColors.TextSecondary) }
            if (seekable) {
                IconButton(onClick = { controller.skipBy(-10_000) }) { Icon(Icons.Default.FastRewind, "Back 10 seconds", tint = CinovaColors.TextSecondary) }
                IconButton(onClick = { controller.skipBy(10_000) }) { Icon(Icons.Default.FastForward, "Forward 10 seconds", tint = CinovaColors.TextSecondary) }
            }
            Text("${snapshot.volume}", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Slider(value = snapshot.volume.toFloat(), onValueChange = { controller.setVolume(it.toInt()) }, valueRange = 0f..100f, modifier = Modifier.weight(1f))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { controller.setMuted(!snapshot.muted) }) { Text(if (snapshot.muted) "Unmute" else "Mute") }
            Box {
                TextButton(onClick = { showAspectMenu = true }) { Text("Aspect") }
                DropdownMenu(expanded = showAspectMenu, onDismissRequest = { showAspectMenu = false }) {
                    listOf("Auto" to null, "16:9" to "16:9", "4:3" to "4:3", "2.35:1" to "2.35:1", "1:1" to "1:1").forEach { (label, ratio) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { controller.updateAspectRatio(ratio); showAspectMenu = false })
                    }
                    DesktopPlaybackController.SCALE_MODES.forEach { mode ->
                        val suffix = if (controller.scaleMode == mode) " ✓" else ""
                        DropdownMenuItem(
                            text = { Text("Scale: ${mode.replaceFirstChar(Char::uppercase)}$suffix") },
                            onClick = { controller.updateScaleMode(mode); showAspectMenu = false },
                        )
                    }
                }
            }
            Box {
                TextButton(onClick = { showSpeedMenu = true }) {
                    Text("${"%.2f".format(controller.playbackSpeed).trimEnd('0').trimEnd('.')}x")
                }
                DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                    DesktopPlaybackController.PLAYBACK_SPEEDS.forEach { sp ->
                        val label = "${sp}x" + if (controller.playbackSpeed == sp) " ✓" else ""
                        DropdownMenuItem(text = { Text(label) }, onClick = { controller.updatePlaybackSpeed(sp); showSpeedMenu = false })
                    }
                }
            }
            Box {
                TextButton(onClick = { showAudioMenu = true }) { Text("Audio") }
                DropdownMenu(expanded = showAudioMenu, onDismissRequest = { showAudioMenu = false }) {
                    val tracks = snapshot.tracks.filter { it.type == "audio" }
                    if (tracks.isEmpty()) DropdownMenuItem(text = { Text("No audio tracks reported") }, enabled = false, onClick = {})
                    tracks.forEach { track -> DropdownMenuItem(text = { Text(trackLabel(track)) }, onClick = { controller.selectAudioTrack(track); showAudioMenu = false }) }
                    DropdownMenuItem(text = { Text("Audio delay −0.1 s (${controller.audioDelayMs} ms)") }, onClick = { controller.adjustAudioDelay(-100); showAudioMenu = false })
                    DropdownMenuItem(text = { Text("Audio delay +0.1 s (${controller.audioDelayMs} ms)") }, onClick = { controller.adjustAudioDelay(100); showAudioMenu = false })
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { showSubtitleMenu = true }) { Text("Subtitles") }
                DropdownMenu(expanded = showSubtitleMenu, onDismissRequest = { showSubtitleMenu = false }) {
                    val tracks = snapshot.tracks.filter { it.type == "sub" }
                    DropdownMenuItem(text = { Text("Off") }, onClick = { controller.disableSubtitles(); showSubtitleMenu = false })
                    tracks.forEach { track -> DropdownMenuItem(text = { Text(trackLabel(track) + if (track.external) " · external" else "") }, onClick = { controller.selectSubtitleTrack(track); showSubtitleMenu = false }) }
                    DropdownMenuItem(text = { Text("Load subtitle file…") }, onClick = { chooseSubtitle()?.let(controller::loadSubtitleFile); showSubtitleMenu = false })
                    DropdownMenuItem(text = { Text("Subtitle delay −0.25 s (${controller.subtitleDelayMs} ms)") }, onClick = { controller.adjustSubtitleDelay(-250); showSubtitleMenu = false })
                    DropdownMenuItem(text = { Text("Subtitle delay +0.25 s (${controller.subtitleDelayMs} ms)") }, onClick = { controller.adjustSubtitleDelay(250); showSubtitleMenu = false })
                    DropdownMenuItem(text = { Text("Reset subtitle delay") }, onClick = { controller.resetSubtitleDelay(); showSubtitleMenu = false })
                    DropdownMenuItem(text = { Text("Font size − (${controller.subtitleFontSize})") }, onClick = { controller.updateSubtitleFontSize(controller.subtitleFontSize - 4) })
                    DropdownMenuItem(text = { Text("Font size + (${controller.subtitleFontSize})") }, onClick = { controller.updateSubtitleFontSize(controller.subtitleFontSize + 4) })
                }
            }
            Box {
                TextButton(onClick = { showDecoderMenu = true }) { Text("Decode") }
                DropdownMenu(expanded = showDecoderMenu, onDismissRequest = { showDecoderMenu = false }) {
                    listOf("Automatic" to "auto-safe", "Hardware auto" to "auto", "Software only" to "no").forEach { (label, mode) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { controller.setHardwareDecoding(mode); showDecoderMenu = false })
                    }
                }
            }
            IconButton(onClick = controller::toggleFullscreen) {
                Icon(if (controller.isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    if (controller.isFullscreen) "Exit fullscreen" else "Fullscreen", tint = CinovaColors.TextSecondary)
            }
        }
    }
}

private fun trackLabel(track: MediaTrack): String = listOfNotNull(track.title, track.language, track.type.replaceFirstChar(Char::uppercase))
    .distinct().joinToString(" · ") + " (#${track.id})" + if (track.selected) " · selected" else ""

private fun formatTime(milliseconds: Long): String {
    val total = (milliseconds / 1000).coerceAtLeast(0)
    return "%02d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60)
}

private fun chooseSubtitle(): String? {
    val picker = JFileChooser().apply {
        dialogTitle = "Choose subtitle file"
        isAcceptAllFileFilterUsed = true
        fileFilter = javax.swing.filechooser.FileNameExtensionFilter("Subtitle files", "srt", "ass", "ssa", "vtt", "sub")
    }
    return picker.takeIf { it.showOpenDialog(null) == JFileChooser.APPROVE_OPTION }?.selectedFile?.absolutePath
}
