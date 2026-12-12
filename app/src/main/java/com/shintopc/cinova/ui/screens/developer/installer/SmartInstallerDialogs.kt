/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer.installer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.developer.installer.InstallerProfile
import com.shintopc.cinova.developer.installer.SafetyClassifier
import com.shintopc.cinova.developer.installer.SafetyPolicy
import com.shintopc.cinova.developer.installer.SmartExtensionItem
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionInspectorDialog(
    item: SmartExtensionItem,
    onDismiss: () -> Unit,
    onInstallOrUpdate: () -> Unit,
    onToggleEnabled: ((Boolean) -> Unit)?,
    onUninstall: () -> Unit,
    onViewRepository: () -> Unit,
    onRecheckMetadata: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${item.ecosystem.label} · ${item.repoName}", color = TextSecondary, fontSize = 12.sp)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SafetyBadge(item.safety.classification)
                    CompatibilityBadge(item.compatibility)
                    TrustBadge(item.trust)
                    if (item.installed) {
                        StatusPillBadge(if (item.updateAvailable) "Update Available" else "Installed", SpotifyGreen)
                    }
                }

                InspectorField("Identity", item.identity)
                InspectorField("Developer", item.developer?.takeIf { it.isNotBlank() } ?: "Not declared in manifest")
                InspectorField("Version", item.version.ifBlank { "Unknown" } + (item.installedVersion?.let { " (Installed: v$it)" } ?: ""))
                InspectorField(
                    "Language",
                    if (item.normalizedLanguage.isBlank()) {
                        "Unknown (missing language metadata)"
                    } else {
                        "${SafetyClassifier.languageDisplayName(item.normalizedLanguage)} — discovery hint only; streams may vary."
                    },
                )
                InspectorField(
                    "Categories",
                    item.categories.ifEmpty { listOf("Unclassified") }.joinToString(", "),
                )
                if (item.regionalTags.isNotEmpty()) {
                    InspectorField("Regional", item.regionalTags.joinToString(", "))
                }
                InspectorField("Safety Classification Reason", item.safety.reason)
                if (item.safety.conflictingMetadata) {
                    Text(
                        "Conflicting safety metadata detected; restrictive classification applied.",
                        color = BrandCoral,
                        fontSize = 11.sp,
                    )
                }
                item.compatibilityReason?.let { InspectorField("Compatibility Detail", it) }
                InspectorField(
                    "Dependencies",
                    if (item.dependencies.isEmpty()) "None declared" else item.dependencies.joinToString(", "),
                )
                InspectorField("Description", item.description?.takeIf { it.isNotBlank() } ?: "No description provided")

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = onViewRepository) { Text("View Repository", fontSize = 12.sp) }
                    OutlinedButton(onClick = onRecheckMetadata) { Text("Recheck Metadata", fontSize = 12.sp) }
                    if (item.installed && onToggleEnabled != null && item.enabled != null) {
                        OutlinedButton(onClick = { onToggleEnabled(!item.enabled) }) {
                            Text(if (item.enabled) "Disable" else "Enable", fontSize = 12.sp)
                        }
                    }
                    if (item.installed) {
                        OutlinedButton(onClick = onUninstall) {
                            Text("Uninstall", color = BrandCoral, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!item.installed || item.updateAvailable) {
                Button(
                    onClick = onInstallOrUpdate,
                    enabled = item.isCompatible,
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                ) {
                    Text(if (item.updateAvailable) "Update" else "Install", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun InspectorField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(value, color = TextPrimary, fontSize = 12.sp)
    }
}

@Composable
fun AddRepositoryDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Repository", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Enter a repository or manifest URL (CloudStream, SkyStream, Vega, Nuvio, Hikari, Zangetsu, Mangayomi, Aniyomi, Mihon, Stremio).",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Repository URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(url.trim()) },
                enabled = url.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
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
fun RemoveRepositoryConfirmDialog(
    repoName: String,
    warningText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove $repoName?", fontWeight = FontWeight.Bold) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = BrandCoral)
                Text(warningText, color = TextPrimary, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = BrandCoral, contentColor = OnAccent),
            ) {
                Text("Remove Repository", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileManagerDialog(
    profiles: List<InstallerProfile>,
    activeProfileId: String,
    defaultProfileId: String,
    supportedEcosystems: List<SourceEcosystem>,
    onDismiss: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onSetDefault: (String) -> Unit,
    onSaveCustom: (InstallerProfile) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<InstallerProfile?>(null) }
    var pendingPolicyConfirm by remember { mutableStateOf<InstallerProfile?>(null) }

    if (pendingPolicyConfirm != null) {
        val target = pendingPolicyConfirm!!
        AlertDialog(
            onDismissRequest = { pendingPolicyConfirm = null },
            title = { Text("Confirm Safety Policy Change", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "You are changing '${target.name}' to '${target.safetyPolicy.label}'. " +
                        "This weakens the default India Safe protection and may expose 18+ or NSFW extensions. " +
                        "UNKNOWN extensions will still require manual review.",
                    color = TextPrimary,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCustom(target)
                        pendingPolicyConfirm = null
                        editing = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BrandCoral, contentColor = OnAccent),
                ) {
                    Text("Confirm Change", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPolicyConfirm = null }) { Text("Cancel") }
            },
        )
    }

    if (editing != null) {
        val draft0 = editing!!
        var name by remember(draft0.id) { mutableStateOf(draft0.name) }
        var langs by remember(draft0.id) { mutableStateOf(draft0.preferredLanguages.toSet()) }
        var indianRegional by remember(draft0.id) { mutableStateOf(draft0.prioritizeIndianRegional) }
        var ecos by remember(draft0.id) { mutableStateOf(draft0.ecosystems) }
        var policy by remember(draft0.id) { mutableStateOf(draft0.safetyPolicy) }
        var includeLimited by remember(draft0.id) { mutableStateOf(draft0.includeLimitedCompatibility) }

        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (draft0.id.isBlank()) "New Custom Profile" else "Edit Profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Preferred Languages", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("ml", "en", "ta", "hi", "te", "kn", "ja", "ko", "es").forEach { code ->
                            val sel = code in langs
                            FilterChip(
                                selected = sel,
                                onClick = { langs = if (sel) langs - code else langs + code },
                                label = { Text(code.uppercase()) },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Prioritize Indian Regional Content", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(checked = indianRegional, onCheckedChange = { indianRegional = it })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Include Limited Compatibility", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Switch(checked = includeLimited, onCheckedChange = { includeLimited = it })
                    }
                    Text("Ecosystems (empty = all)", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        supportedEcosystems.forEach { eco ->
                            val sel = eco in ecos
                            FilterChip(
                                selected = sel,
                                onClick = { ecos = if (sel) ecos - eco else ecos + eco },
                                label = { Text(eco.label) },
                            )
                        }
                    }
                    Text("Safety Policy", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    SafetyPolicy.entries.forEach { p ->
                        val sel = policy == p
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) BrandGold.copy(alpha = 0.16f) else GlassFill)
                                .clickable { policy = p }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(p.label, color = if (sel) BrandGold else TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(p.description, color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = draft0.copy(
                            name = name.trim().ifBlank { "Custom Profile" },
                            preferredLanguages = langs.toList(),
                            prioritizeIndianRegional = indianRegional,
                            ecosystems = ecos,
                            safetyPolicy = policy,
                            includeLimitedCompatibility = includeLimited,
                        )
                        if (policy != SafetyPolicy.STRICT_SAFE) {
                            pendingPolicyConfirm = updated
                        } else {
                            onSaveCustom(updated)
                            editing = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel") }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Installation Profiles", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Switching profiles never uninstalls existing extensions.",
                    color = TextSecondary,
                    fontSize = 11.sp,
                )
                profiles.forEach { profile ->
                    val isActive = profile.id == activeProfileId
                    val isDef = profile.id == defaultProfileId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isActive) BrandGold.copy(alpha = 0.14f) else GlassFill)
                            .border(
                                1.dp,
                                if (isActive) BrandGold else Color.White.copy(alpha = 0.08f),
                                RoundedCornerShape(12.dp),
                            )
                            .clickable { onSelectProfile(profile.id) }
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    profile.name + if (isDef) " (Default)" else "",
                                    color = if (isActive) BrandGold else TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                )
                                Text(
                                    "${profile.safetyPolicy.label} · ${profile.preferredLanguages.joinToString(", ") { it.uppercase() }.ifBlank { "All langs" }}",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            if (!isDef) {
                                IconButton(onClick = { onSetDefault(profile.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Star, contentDescription = "Set default", tint = BrandGold, modifier = Modifier.size(16.dp))
                                }
                            }
                            IconButton(onClick = { onDuplicate(profile.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            }
                            if (!profile.isBuiltIn) {
                                IconButton(onClick = { editing = profile }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit", tint = TextSecondary, modifier = Modifier.size(16.dp))
                                }
                                IconButton(onClick = { onDelete(profile.id) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = BrandCoral, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        editing = InstallerProfile(
                            id = "",
                            name = "Custom Profile",
                            preferredLanguages = listOf("ml", "en", "ta", "hi"),
                            prioritizeIndianRegional = true,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Create Custom Profile")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
