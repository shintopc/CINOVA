package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.profiles.ProfilesStore

@Composable
fun DesktopProfilesScreen(state: DesktopAppState) {
    val controller = state.profiles
    var showAddDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ProfilesStore.ProfileRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<ProfilesStore.ProfileRecord?>(null) }
    var pinPromptProfile by remember { mutableStateOf<ProfilesStore.ProfileRecord?>(null) }
    var pinConfigProfile by remember { mutableStateOf<ProfilesStore.ProfileRecord?>(null) }

    LaunchedEffect(controller) {
        controller.refresh()
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Local Profiles (${controller.profiles.size}/${ProfilesStore.MAX_PROFILES})",
                    style = MaterialTheme.typography.titleMedium,
                    color = CinovaColors.TextPrimary,
                )
                Text(
                    text = "Each profile keeps its own watch history, bookmarks, and content filtering mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
            Button(
                onClick = { showAddDialog = true },
                enabled = controller.profiles.size < ProfilesStore.MAX_PROFILES,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Profile", fontWeight = FontWeight.Bold)
            }
        }

        controller.errorMessage?.let { msg ->
            StatusBanner(text = msg, isError = true)
        }
        controller.statusMessage?.let { msg ->
            StatusBanner(text = msg, isError = false)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(controller.profiles, key = { it.id }) { profile ->
                val isActive = profile.id == controller.activeProfileId
                ProfileCard(
                    profile = profile,
                    isActive = isActive,
                    onSwitch = {
                        if (profile.pinHash != null) {
                            pinPromptProfile = profile
                        } else {
                            controller.switchProfile(profile.id)
                        }
                    },
                    onContentModeChange = { mode -> controller.setContentMode(profile.id, mode) },
                    onConfigurePin = { pinConfigProfile = profile },
                    onRename = { renameTarget = profile },
                    onDelete = { deleteTarget = profile },
                )
            }
        }
    }

    if (showAddDialog) {
        CreateProfileDialog(
            onDismiss = { showAddDialog = false },
            onCreate = { name ->
                if (controller.addProfile(name)) {
                    showAddDialog = false
                }
            },
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = CinovaColors.SurfaceElevated,
            title = { Text("Rename Profile", color = CinovaColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Profile name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(onClick = { if (controller.renameProfile(target.id, newName)) renameTarget = null }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = CinovaColors.SurfaceElevated,
            title = { Text("Delete \"${target.name}\"?", color = CinovaColors.TextPrimary) },
            text = {
                Text(
                    "This removes the profile record. Shared downloaded media files are preserved.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            },
            confirmButton = {
                Button(onClick = { controller.deleteProfile(target.id); deleteTarget = null }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    pinPromptProfile?.let { target ->
        PinEntryDialog(
            title = "Unlock ${target.name}",
            subtitle = "Enter the 4–8 digit PIN to switch to this profile.",
            onDismiss = { pinPromptProfile = null },
            onSubmit = { pin ->
                if (controller.switchProfile(target.id, pin) == ProfilesStore.PinCheck.OK) {
                    pinPromptProfile = null
                }
            },
        )
    }

    pinConfigProfile?.let { target ->
        PinConfigDialog(
            profile = target,
            onDismiss = { pinConfigProfile = null },
            onSavePin = { newPin ->
                if (controller.setPin(target.id, newPin)) {
                    pinConfigProfile = null
                }
            },
            onClearPin = {
                if (controller.setPin(target.id, null)) {
                    pinConfigProfile = null
                }
            },
        )
    }
}

@Composable
private fun ProfileCard(
    profile: ProfilesStore.ProfileRecord,
    isActive: Boolean,
    onSwitch: () -> Unit,
    onContentModeChange: (ProfilesStore.ContentMode) -> Unit,
    onConfigurePin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (isActive) CinovaColors.OrangePrimary else CinovaColors.Border
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isActive) CinovaColors.SurfaceElevated else CinovaColors.Surface)
            .border(1.dp, borderColor, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(CinovaColors.OrangePrimary.copy(alpha = if (isActive) 1f else 0.25f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = profile.initial,
                    color = if (isActive) Color(0xFF0C0D10) else CinovaColors.OrangeSecondary,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = CinovaColors.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    if (isActive) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Active",
                            tint = CinovaColors.OrangeSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (profile.hasPin) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "PIN locked",
                            tint = CinovaColors.TextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                Text(
                    text = "Content mode: ${profile.contentMode.label} — ${profile.contentMode.detail}",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onRename) {
                    Text("Rename")
                }
                OutlinedButton(onClick = onConfigurePin) {
                    Icon(
                        if (profile.hasPin) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (profile.hasPin) "Manage PIN" else "Set PIN")
                }
                if (!isActive) {
                    Button(
                        onClick = onSwitch,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CinovaColors.OrangePrimary,
                            contentColor = Color(0xFF0C0D10),
                        ),
                    ) {
                        Text("Switch", fontWeight = FontWeight.Bold)
                    }
                }
                if (profile.id != ProfilesStore.DEFAULT) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete profile", tint = CinovaColors.TextSecondary)
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ProfilesStore.ContentMode.entries.forEach { mode ->
                val selected = profile.contentMode == mode
                FilterChip(
                    selected = selected,
                    onClick = { onContentModeChange(mode) },
                    label = { Text(mode.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                        selectedLabelColor = CinovaColors.OrangeSecondary,
                        labelColor = CinovaColors.TextSecondary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun StatusBanner(text: String, isError: Boolean) {
    val bg = if (isError) Color(0xFF3A161A) else Color(0xFF1A2D1E)
    val border = if (isError) Color(0xFFD64550) else Color(0xFF34A853)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextPrimary)
    }
}

@Composable
private fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.SurfaceElevated,
        title = { Text("Create Profile", color = CinovaColors.TextPrimary) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                label = { Text("Profile name") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinovaColors.OrangePrimary,
                    unfocusedBorderColor = CinovaColors.Border,
                    focusedTextColor = CinovaColors.TextPrimary,
                    unfocusedTextColor = CinovaColors.TextPrimary,
                ),
            )
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name) },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
            ) {
                Text("Create", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PinEntryDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.SurfaceElevated,
        title = { Text(title, color = CinovaColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("PIN (4–8 digits)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CinovaColors.OrangePrimary,
                        unfocusedBorderColor = CinovaColors.Border,
                        focusedTextColor = CinovaColors.TextPrimary,
                        unfocusedTextColor = CinovaColors.TextPrimary,
                    ),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = pin.length in 4..8,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
            ) {
                Text("Unlock", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PinConfigDialog(
    profile: ProfilesStore.ProfileRecord,
    onDismiss: () -> Unit,
    onSavePin: (String) -> Unit,
    onClearPin: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.SurfaceElevated,
        title = { Text("PIN for ${profile.name}", color = CinovaColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Set a 4–8 digit PIN to protect switching into this profile.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("New PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CinovaColors.OrangePrimary,
                        unfocusedBorderColor = CinovaColors.Border,
                        focusedTextColor = CinovaColors.TextPrimary,
                        unfocusedTextColor = CinovaColors.TextPrimary,
                    ),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSavePin(pin) },
                enabled = pin.length in 4..8,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
            ) {
                Text("Save PIN", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (profile.hasPin) {
                    TextButton(onClick = onClearPin) { Text("Remove PIN") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
