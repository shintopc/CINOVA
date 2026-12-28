package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.player.DesktopPlayerPane
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.MediaDetailsTarget
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.model.CinovaMediaType
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
fun DesktopPlayerScreen(state: DesktopAppState) {
    var streamUrl by remember { mutableStateOf("") }
    var streamTitle by remember { mutableStateOf("") }
    var userAgent by remember { mutableStateOf("") }
    var inputError by remember { mutableStateOf<String?>(null) }

    val activeRequest = state.playback.request
    val activeMetadata = state.playback.metadata

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.playback.isFullscreen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CinovaColors.Surface)
                    .border(1.dp, CinovaColors.Border, RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Open Local Video or Stream URL",
                            style = MaterialTheme.typography.titleMedium,
                            color = CinovaColors.TextPrimary,
                        )
                        Text(
                            text = "Plays MP4, MKV, HLS (.m3u8), MPEG-TS, and HTTP streams via embedded libmpv.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val chosen = chooseLocalVideoFile() ?: return@OutlinedButton
                            inputError = null
                            state.playback.open(
                                request = PlaybackRequest(url = chosen.absolutePath),
                                metadata = PlaybackMetadata(
                                    title = chosen.nameWithoutExtension,
                                    subtitle = chosen.absolutePath,
                                    isLive = false,
                                    contentType = "Local Video",
                                ),
                            )
                        },
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Local File…")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = streamUrl,
                        onValueChange = { streamUrl = it; inputError = null },
                        label = { Text("Stream URL or local path") },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                        colors = textFieldColors(),
                    )
                    OutlinedTextField(
                        value = streamTitle,
                        onValueChange = { streamTitle = it },
                        label = { Text("Title (optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = textFieldColors(),
                    )
                    OutlinedTextField(
                        value = userAgent,
                        onValueChange = { userAgent = it },
                        label = { Text("User-Agent (optional)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = textFieldColors(),
                    )
                    Button(
                        onClick = {
                            val target = streamUrl.trim()
                            if (target.isEmpty()) {
                                inputError = "Enter a stream URL or local file path."
                                return@Button
                            }
                            inputError = null
                            val isLive = target.contains(".m3u8", ignoreCase = true) ||
                                target.endsWith(".ts", ignoreCase = true)
                            state.playback.open(
                                request = PlaybackRequest(
                                    url = target,
                                    userAgent = userAgent.trim().ifBlank { null },
                                ),
                                metadata = PlaybackMetadata(
                                    title = streamTitle.trim().ifBlank { target },
                                    subtitle = target,
                                    isLive = isLive,
                                    contentType = if (isLive) "Stream" else "Video",
                                ),
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinovaColors.OrangePrimary,
                            contentColor = Color(0xFF0C0D10),
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play", fontWeight = FontWeight.Bold)
                    }
                }

                inputError?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF6B6B))
                }
            }
        }

        state.mediaDetails.nextEpisodePrompt?.let { prompt ->
            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                elevated = true,
                borderColor = CinovaColors.OrangePrimary.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Up Next · ${prompt.seriesTitle}",
                            style = MaterialTheme.typography.titleSmall,
                            color = CinovaColors.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "S${prompt.nextSeason} E${prompt.nextEpisode} · ${prompt.nextTitle}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                        )
                    }
                    GlassButton(
                        onClick = {
                            state.mediaDetails.dismissNextEpisodePrompt()
                            state.openDetails(
                                MediaDetailsTarget(
                                    stableMediaId = prompt.seriesId,
                                    mediaType = CinovaMediaType.SERIES,
                                    fallbackTitle = prompt.seriesTitle,
                                ),
                            )
                            state.mediaDetails.selectSeason(prompt.nextSeason)
                        },
                        primary = true,
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play Next Episode", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = state.mediaDetails::dismissNextEpisodePrompt) {
                        Text("Dismiss")
                    }
                }
            }
        }

        if (activeRequest != null && activeMetadata != null) {
            DesktopPlayerPane(
                controller = state.playback,
                request = activeRequest,
                metadata = activeMetadata,
                onClose = {
                    state.playback.requestFullscreen(false)
                    state.playback.stop()
                },
            )
        }
    }
}

@Composable
private fun textFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CinovaColors.OrangePrimary,
    unfocusedBorderColor = CinovaColors.Border,
    focusedTextColor = CinovaColors.TextPrimary,
    unfocusedTextColor = CinovaColors.TextPrimary,
)

private fun chooseLocalVideoFile(): File? {
    val chooser = JFileChooser().apply {
        dialogTitle = "Open Video File"
        fileFilter = FileNameExtensionFilter(
            "Video & Stream Files (mp4, mkv, webm, ts, m3u8, mov, avi)",
            "mp4", "mkv", "webm", "ts", "m3u8", "mov", "avi",
        )
    }
    val result = chooser.showOpenDialog(null)
    return if (result == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}
