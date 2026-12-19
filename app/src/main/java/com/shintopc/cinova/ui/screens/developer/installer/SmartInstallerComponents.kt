/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer.installer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.developer.installer.SafetyClassification
import com.shintopc.cinova.developer.installer.SafetyClassifier
import com.shintopc.cinova.developer.installer.SmartExtensionItem
import com.shintopc.cinova.developer.installer.SmartRepoItem
import com.shintopc.cinova.developer.installer.WizardStage
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.TrustClassification
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary

@Composable
fun StatusPillBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun SafetyBadge(classification: SafetyClassification) {
    val color = when (classification) {
        SafetyClassification.SAFE -> SpotifyGreen
        SafetyClassification.EIGHTEEN_PLUS -> BrandGold
        SafetyClassification.NSFW -> BrandCoral
        SafetyClassification.UNKNOWN -> Color(0xFF64B5F6)
    }
    StatusPillBadge(text = classification.label, color = color)
}

@Composable
fun CompatibilityBadge(compatibility: Compatibility) {
    val color = when (compatibility) {
        Compatibility.SUPPORTED -> SpotifyGreen
        Compatibility.LIMITED -> BrandGold
        Compatibility.UNSUPPORTED -> BrandCoral
    }
    StatusPillBadge(text = compatibility.label, color = color)
}

@Composable
fun TrustBadge(trust: TrustClassification) {
    val color = when (trust) {
        TrustClassification.OFFICIAL -> SpotifyGreen
        TrustClassification.COMMUNITY -> TextSecondary
        TrustClassification.UNVERIFIED -> BrandGold
        TrustClassification.INCOMPATIBLE, TrustClassification.UNAVAILABLE -> BrandCoral
    }
    StatusPillBadge(text = trust.label, color = color)
}

@Composable
fun WizardStepper(
    currentStage: WizardStage,
    maxReachedStage: WizardStage,
    onStageClick: (WizardStage) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WizardStage.entries.forEach { stage ->
            val isCurrent = stage == currentStage
            val isCompleted = stage.stepIndex < currentStage.stepIndex
            val isClickable = stage.stepIndex <= maxReachedStage.stepIndex && currentStage != WizardStage.INSTALL
            val bg = when {
                isCurrent -> BrandGold
                isCompleted -> SpotifyGreen.copy(alpha = 0.20f)
                else -> GlassFill
            }
            val fg = when {
                isCurrent -> OnAccent
                isCompleted -> SpotifyGreen
                else -> TextSecondary
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(bg)
                    .border(
                        1.dp,
                        if (isCurrent) BrandGold else Color.White.copy(alpha = 0.08f),
                        RoundedCornerShape(20.dp),
                    )
                    .clickable(enabled = isClickable) { onStageClick(stage) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (isCurrent) OnAccent.copy(alpha = 0.18f) else fg.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isCompleted) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
                    } else {
                        Text("${stage.stepIndex + 1}", color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(stage.title, color = fg, fontSize = 12.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartRepoCard(
    repo: SmartRepoItem,
    isLoaded: Boolean,
    isLoading: Boolean,
    isAdding: Boolean,
    onAddRepo: () -> Unit,
    onLoadExtensions: () -> Unit,
    onRemoveRepo: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GlassFill)
            .border(
                1.dp,
                if (isLoaded) BrandGold.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(14.dp),
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    repo.name,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${repo.ecosystem.label} · ${repo.developer}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (repo.isAdded) {
                StatusPillBadge("Added", SpotifyGreen)
                IconButton(onClick = onRemoveRepo, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove repository", tint = BrandCoral, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (repo.description.isNotBlank()) {
            Text(
                repo.description,
                color = TextTertiary,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CompatibilityBadge(repo.compatibility)
            TrustBadge(repo.trust)
            if (repo.adultOnly) StatusPillBadge("18+ Repo", BrandCoral)
            repo.extensionCount?.let { StatusPillBadge("$it ext", TextSecondary) }
            if (repo.installedCount > 0) StatusPillBadge("${repo.installedCount} installed", SpotifyGreen)
            repo.languages.take(3).forEach { lang ->
                StatusPillBadge(lang.uppercase(), BrandGold)
            }
            repo.syncStatus?.let { st ->
                val color = when (st) {
                    com.shintopc.cinova.sources.directory.SyncStatus.SYNCED -> SpotifyGreen
                    com.shintopc.cinova.sources.directory.SyncStatus.SYNCING -> BrandGold
                    com.shintopc.cinova.sources.directory.SyncStatus.ERROR -> BrandCoral
                    com.shintopc.cinova.sources.directory.SyncStatus.DISABLED -> TextTertiary
                }
                StatusPillBadge(st.label, color)
            }
        }
        repo.syncError?.let { err ->
            Text(err, color = BrandCoral, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!repo.isAdded) {
                OutlinedButton(
                    onClick = onAddRepo,
                    enabled = !isAdding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (isAdding) "Adding…" else "Add Repo", fontSize = 12.sp)
                }
            }
            OutlinedButton(
                onClick = onLoadExtensions,
                enabled = !isLoading,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    when {
                        isLoading -> "Loading…"
                        isLoaded -> "Reload Extensions"
                        else -> "Browse Extensions"
                    },
                    fontSize = 12.sp,
                    color = if (isLoaded) BrandGold else TextPrimary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartExtensionRow(
    item: SmartExtensionItem,
    selected: Boolean,
    unknownApproved: Boolean,
    onToggleSelect: (Boolean) -> Unit,
    onToggleUnknownApprove: (Boolean) -> Unit,
    onInspect: () -> Unit,
) {
    val canSelect = item.isCompatible && (!item.installed || item.updateAvailable)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.24f))
            .border(
                1.dp,
                if (selected) BrandGold.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f),
                RoundedCornerShape(12.dp),
            )
            .clickable { onInspect() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = selected,
            enabled = canSelect,
            onCheckedChange = { checked -> onToggleSelect(checked) },
        )
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    item.name,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.installed) {
                    StatusPillBadge(if (item.updateAvailable) "Update" else "Installed", SpotifyGreen)
                }
            }
            Text(
                "${item.ecosystem.label} · ${item.repoName} · v${item.version.ifBlank { "?" }}",
                color = TextTertiary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SafetyBadge(item.safety.classification)
                if (item.compatibility != Compatibility.SUPPORTED) {
                    CompatibilityBadge(item.compatibility)
                }
                val langLabel = if (item.normalizedLanguage.isBlank()) "LANG?" else item.normalizedLanguage.uppercase()
                StatusPillBadge(langLabel, if (item.normalizedLanguage.isBlank()) TextTertiary else BrandGold)
                item.regionalTags.take(1).forEach { tag ->
                    StatusPillBadge(tag, SpotifyGreen)
                }
                item.categories.take(2).forEach { cat ->
                    StatusPillBadge(cat, TextSecondary)
                }
            }
            if (item.safety.classification == SafetyClassification.UNKNOWN && selected) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = BrandGold, modifier = Modifier.size(14.dp))
                    Text(
                        if (unknownApproved) "Manually approved for install (kept as UNKNOWN)" else "Needs manual review approval",
                        color = BrandGold,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onToggleUnknownApprove(!unknownApproved) }) {
                        Text(if (unknownApproved) "Revoke" else "Approve", color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        IconButton(onClick = onInspect) {
            Icon(Icons.Default.Info, contentDescription = "Inspect extension", tint = TextSecondary, modifier = Modifier.size(18.dp))
        }
    }
}
