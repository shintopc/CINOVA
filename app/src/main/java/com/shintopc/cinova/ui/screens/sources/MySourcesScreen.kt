/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.sources

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.sources.directory.AddedSourceRecord
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SyncStatus
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.components.TsukiDialog
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.launch

@Composable
fun MySourcesScreen(
    onBack: () -> Unit,
    onOpenAddSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalMtPalette.current

    val sources by MySourcesStore.sources.collectAsState()
    val syncingUrls by MySourcesStore.syncingUrls.collectAsState()

    var updatingAll by remember { mutableStateOf(false) }
    var inspectAddonsFor by remember { mutableStateOf<AddedSourceRecord?>(null) }
    var confirmRemove by remember { mutableStateOf<AddedSourceRecord?>(null) }

    LaunchedEffect(Unit) {
        MySourcesStore.start(context.applicationContext)
        MySourcesStore.reconcileFromManagers(context.applicationContext)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("my_sources_screen"),
    ) {
        SubPageHeader(
            title = "My Sources",
            subtitle = "${sources.size} added repositories",
            onBack = onBack,
        ) {
            TextButton(
                onClick = {
                    if (updatingAll || sources.isEmpty()) return@TextButton
                    scope.launch {
                        updatingAll = true
                        val (ok, fail) = MySourcesStore.syncAll(context.applicationContext)
                        if (fail == 0) AppMessages.success(context, "Updated $ok source${if (ok == 1) "" else "s"}")
                        else AppMessages.show(context, "Updated $ok · $fail failed")
                        updatingAll = false
                    }
                },
                enabled = !updatingAll && sources.isNotEmpty(),
                modifier = Modifier.testTag("my_sources_update_all"),
            ) {
                Text("Update all", color = BrandGold, fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onOpenAddSource,
                modifier = Modifier.testTag("my_sources_add_btn"),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Source", tint = TextPrimary)
            }
        }

        if (updatingAll) {
            LinearProgressIndicator(color = BrandGold, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("my_sources_list"),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (sources.isEmpty()) {
                item("empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = GlassFill,
                        modifier = Modifier.fillMaxWidth().testTag("my_sources_empty"),
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("No repositories added yet", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                "Browse the Universal Source Repository Directory to add CloudStream, Stremio, Vega, Nuvio, SkyStream, Aniyomi, or Mihon repositories in one click.",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                            Button(
                                onClick = onOpenAddSource,
                                colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                                modifier = Modifier.testTag("my_sources_browse_btn"),
                            ) {
                                Text("Browse Directory", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            } else {
                item("ecosystem_toggles") {
                    val byEco = remember(sources) { sources.groupBy { it.ecosystem }.entries.sortedBy { it.key.ordinal } }
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    ) {
                        byEco.forEach { (eco, list) ->
                            val allEnabled = list.any { it.enabled }
                            androidx.compose.material3.FilterChip(
                                selected = allEnabled,
                                onClick = {
                                    scope.launch {
                                        MySourcesStore.setEcosystemEnabled(context.applicationContext, eco, !allEnabled)
                                    }
                                },
                                label = { Text("${eco.label} (${list.size})") },
                                modifier = Modifier.testTag("my_sources_eco_toggle_${eco.name.lowercase()}"),
                            )
                        }
                    }
                }
                items(sources, key = { it.url }) { rec ->
                    val isSyncing = rec.url in syncingUrls
                    MySourceCard(
                        record = rec,
                        isSyncing = isSyncing,
                        accentColor = palette.accent,
                        onToggleEnabled = { enabled ->
                            scope.launch {
                                MySourcesStore.setEnabled(context.applicationContext, rec.url, enabled)
                            }
                        },
                        onSync = {
                            scope.launch {
                                MySourcesStore.syncSource(context.applicationContext, rec.url)
                                    .onSuccess { AppMessages.success(context, "${it.name} synced") }
                                    .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                            }
                        },
                        onViewAddons = { inspectAddonsFor = rec },
                        onRemove = { confirmRemove = rec },
                    )
                }
            }
        }
    }

    inspectAddonsFor?.let { rec ->
        TsukiDialog(
            onDismissRequest = { inspectAddonsFor = null },
            title = { Text("${rec.name} addons") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rec.addons.isEmpty()) {
                        Text(
                            "No cached addon list yet. Tap Update to sync this repository's manifest.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                        )
                    } else {
                        rec.addons.take(20).forEach { a ->
                            Text(
                                text = "• ${a.name}${if (a.version.isNotBlank()) " (v${a.version})" else ""}",
                                color = TextPrimary,
                                fontSize = 13.sp,
                            )
                        }
                        if (rec.addons.size > 20) {
                            Text("…and ${rec.addons.size - 20} more.", color = TextTertiary, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectAddonsFor = null }) { Text("Close") }
            },
        )
    }

    confirmRemove?.let { rec ->
        TsukiDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${rec.name}?") },
            text = { Text("This removes the repository from My Sources and its ecosystem loader.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRemove = null
                        scope.launch {
                            MySourcesStore.removeSource(context.applicationContext, rec.url)
                            AppMessages.show(context, "${rec.name} removed")
                        }
                    },
                    modifier = Modifier.testTag("confirm_remove_source"),
                ) {
                    Text("Remove", color = BrandCoral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MySourceCard(
    record: AddedSourceRecord,
    isSyncing: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    onToggleEnabled: (Boolean) -> Unit,
    onSync: () -> Unit,
    onViewAddons: () -> Unit,
    onRemove: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) accentColor else TextPrimary.copy(alpha = 0.08f),
        label = "my_source_focus",
    )
    val effectiveStatus = if (isSyncing) SyncStatus.SYNCING else record.status

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassFill,
        modifier = Modifier
            .fillMaxWidth()
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .onFocusChanged { focused = it.isFocused }
            .testTag("my_source_card_${record.name}"),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = record.name,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = record.url,
                        color = TextTertiary,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = record.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("my_source_toggle_${record.name}"),
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = effectiveStatus.label,
                    tint = when (effectiveStatus) {
                        SyncStatus.SYNCED -> SpotifyGreen
                        SyncStatus.SYNCING -> BrandGold
                        SyncStatus.ERROR -> BrandCoral
                        SyncStatus.DISABLED -> TextTertiary
                    },
                )
                StatusPill(text = record.ecosystem.label, tint = BrandGold)
                StatusPill(text = record.compatibility.label, tint = TextSecondary)
                record.addonCount?.let { count ->
                    StatusPill(text = "$count addon${if (count == 1) "" else "s"}", tint = TextSecondary)
                }
                if (record.lastSyncedAt > 0L) {
                    StatusPill(text = "Synced ${formatShortDate(record.lastSyncedAt)}", tint = TextTertiary)
                }
            }

            record.lastSyncError?.let { err ->
                Text(
                    text = "Sync error: $err",
                    color = BrandCoral,
                    fontSize = 12.sp,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onSync,
                    enabled = record.enabled && !isSyncing,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("my_source_sync_${record.name}"),
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (record.lastSyncError != null) "Retry" else "Update", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onViewAddons,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("my_source_addons_${record.name}"),
                ) {
                    Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Addons", fontSize = 12.sp)
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("my_source_remove_${record.name}"),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove ${record.name}", tint = BrandCoral)
                }
            }
        }
    }
}
