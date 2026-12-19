package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors

@Composable
fun DesktopSmbScreen(state: DesktopAppState) {
    val controller = state.smb
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(controller) {
        if (controller.shares.isEmpty() && !controller.isLoading) {
            controller.loadInitial()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "SMB Network Shares (${controller.shares.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = CinovaColors.TextPrimary,
                )
                Text(
                    text = "Browse LAN folders (smb://host/share) and stream videos directly into libmpv.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (controller.selectedShare != null) {
                    OutlinedButton(onClick = { controller.refresh() }, enabled = !controller.isLoading) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh")
                    }
                }
                Button(
                    onClick = { showAddDialog = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinovaColors.OrangePrimary,
                        contentColor = Color(0xFF0C0D10),
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Share", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (controller.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        }
        controller.errorMessage?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        controller.statusMessage?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }

        if (controller.shares.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(controller.shares, key = { it.id }) { share ->
                    val selected = controller.selectedShare?.id == share.id
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = selected,
                            onClick = { controller.openShare(share) },
                            label = { Text(share.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                                selectedLabelColor = CinovaColors.OrangeSecondary,
                                labelColor = CinovaColors.TextSecondary,
                            ),
                        )
                        IconButton(onClick = { controller.removeShare(share.id) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Remove share", tint = CinovaColors.TextTertiary, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }

        controller.selectedShare?.let { share ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinovaColors.Surface)
                    .border(1.dp, CinovaColors.Border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { controller.navigateUp() },
                    enabled = controller.currentPath.isNotBlank(),
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Up",
                        tint = if (controller.currentPath.isNotBlank()) CinovaColors.TextPrimary else CinovaColors.TextTertiary,
                    )
                }
                Text(
                    text = if (controller.currentPath.isBlank()) share.url else "${share.url}/${controller.currentPath}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(controller.entries, key = { it.path }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinovaColors.Surface)
                        .border(1.dp, CinovaColors.Border, RoundedCornerShape(10.dp))
                        .clickable {
                            if (entry.isDirectory) {
                                controller.openDirectory(entry)
                            } else if (entry.isPlayableMedia) {
                                val url = controller.streamUrlFor(entry) ?: return@clickable
                                state.playback.open(
                                    request = PlaybackRequest(url = url),
                                    metadata = PlaybackMetadata(
                                        title = entry.name,
                                        subtitle = controller.selectedShare?.name ?: "SMB Share",
                                        isLive = false,
                                        contentType = "SMB",
                                    ),
                                )
                                state.navigate(DesktopRoute.PLAYER)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                        contentDescription = null,
                        tint = if (entry.isDirectory) CinovaColors.OrangeSecondary else CinovaColors.TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, color = CinovaColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!entry.isDirectory) {
                            Text(formatBytes(entry.sizeBytes), color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (entry.isPlayableMedia) {
                        Button(
                            onClick = {
                                val url = controller.streamUrlFor(entry) ?: return@Button
                                state.playback.open(
                                    request = PlaybackRequest(url = url),
                                    metadata = PlaybackMetadata(
                                        title = entry.name,
                                        subtitle = controller.selectedShare?.name ?: "SMB Share",
                                        isLive = false,
                                        contentType = "SMB",
                                    ),
                                )
                                state.navigate(DesktopRoute.PLAYER)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CinovaColors.OrangePrimary,
                                contentColor = Color(0xFF0C0D10),
                            ),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddSmbShareDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url, user, pass ->
                if (controller.addShare(name, url, user, pass)) {
                    showAddDialog = false
                }
            },
        )
    }
}

@Composable
private fun AddSmbShareDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, url: String, user: String, pass: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("smb://") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.SurfaceElevated,
        title = { Text("Add SMB Network Share", color = CinovaColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Display name (optional)") },
                    singleLine = true,
                    colors = smbTextFieldColors(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Share URL (smb://host/share)") },
                    singleLine = true,
                    colors = smbTextFieldColors(),
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("Username (blank for anonymous, or guest)") },
                    singleLine = true,
                    colors = smbTextFieldColors(),
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Password (optional)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = smbTextFieldColors(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(name, url, user, pass) },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
            ) {
                Text("Add", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun smbTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CinovaColors.OrangePrimary,
    unfocusedBorderColor = CinovaColors.Border,
    focusedTextColor = CinovaColors.TextPrimary,
    unfocusedTextColor = CinovaColors.TextPrimary,
)

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
