/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer.installer

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.developer.installer.InstallItemStatus
import com.shintopc.cinova.developer.installer.InstallationManifest
import com.shintopc.cinova.developer.installer.InstallerCatalogs
import com.shintopc.cinova.developer.installer.InstallerProfile
import com.shintopc.cinova.developer.installer.ManifestExtensionOp
import com.shintopc.cinova.developer.installer.ManifestRepoOp
import com.shintopc.cinova.developer.installer.OneTapInstallerEngine
import com.shintopc.cinova.developer.installer.OneTapRunPhase
import com.shintopc.cinova.developer.installer.RepoInstallPhaseStatus
import com.shintopc.cinova.developer.installer.SmartExtensionItem
import com.shintopc.cinova.developer.installer.SmartRepoItem
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary

@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Simple Profile-Driven Primary Screen (Smart Installer 3.0).
 * No duplicate ecosystem selectors or confusing technical compatibility labels.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SimpleProfileSetupHome(
    profiles: List<InstallerProfile>,
    activeProfile: InstallerProfile,
    loadingRepos: Boolean,
    hasSavedIncompleteRun: Boolean,
    onSelectProfile: (String) -> Unit,
    onCreateOrEditProfile: () -> Unit,
    onOneTapInstall: () -> Unit,
    onResumePreviousRun: () -> Unit,
    onAddMoreRepositories: () -> Unit,
    onOpenAdvancedDashboard: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("smart_installer_simple_home"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Selected Profile Card
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GlassFill)
                    .border(1.dp, BrandGold.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Selected Profile", color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            activeProfile.name,
                            color = TextPrimary,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    OutlinedButton(
                        onClick = onCreateOrEditProfile,
                        modifier = Modifier.testTag("create_edit_profile_btn"),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create / Edit", fontSize = 12.sp)
                    }
                }

                if (activeProfile.description.isNotBlank()) {
                    Text(activeProfile.description, color = TextSecondary, fontSize = 12.sp)
                }

                // 2. Profile Summary (no technical compatibility labels)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SummaryChip("Country: ${InstallerCatalogs.countryName(activeProfile.countryCode)}")
                    SummaryChip(
                        "Languages: " + if (activeProfile.preferredLanguages.isEmpty()) {
                            "All"
                        } else {
                            activeProfile.preferredLanguages.joinToString(", ") { it.uppercase() }
                        },
                    )
                    SummaryChip("Priority: ${activeProfile.regionalPriority.label}")
                    SummaryChip(
                        "Ecosystems: " + if (activeProfile.ecosystems.isEmpty()) {
                            "All Supported"
                        } else {
                            activeProfile.ecosystems.joinToString(", ") { it.label }
                        },
                    )
                    SummaryChip(
                        "Categories: " + if (activeProfile.categories.isEmpty()) {
                            "All"
                        } else {
                            activeProfile.categories.joinToString(", ") { InstallerCatalogs.categoryLabel(it) }
                        },
                    )
                    SummaryChip("Content: ${activeProfile.adultContentPolicy.label}")
                }

                if (profiles.size > 1) {
                    Text("Switch Profile", color = TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        profiles.forEach { profile ->
                            FilterChip(
                                selected = profile.id == activeProfile.id,
                                onClick = { onSelectProfile(profile.id) },
                                label = { Text(profile.name, fontSize = 12.sp) },
                            )
                        }
                    }
                }
            }
        }

        // 3. Primary One-Tap Install CTA
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(BrandGold.copy(alpha = 0.12f))
                    .border(1.dp, BrandGold.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "One-Tap Complete Installation",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Text(
                    "Automatically installs all repositories and eligible extensions defined by ${activeProfile.name}.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                Button(
                    onClick = onOneTapInstall,
                    enabled = !loadingRepos,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("one_tap_install_btn"),
                ) {
                    if (loadingRepos) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = OnAccent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Preparing...", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("One-Tap Install", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
                if (hasSavedIncompleteRun) {
                    OutlinedButton(
                        onClick = onResumePreviousRun,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume / Retry Previous Installation", fontSize = 13.sp)
                    }
                }
            }
        }

        // 4. Add More Repositories & 5. Advanced Dashboard
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onAddMoreRepositories,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_more_repos_btn"),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Repositories", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenAdvancedDashboard,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("open_advanced_dashboard_btn"),
                ) {
                    Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Advanced", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SummaryChip(text: String) {
    Text(
        text = text,
        color = TextPrimary,
        fontSize = 11.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/**
 * Single-Screen Animated One-Tap Installation & Final Completion / Recovery Experience.
 */
@Composable
fun OneTapAnimatedInstallView(
    manifest: InstallationManifest,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit,
    onDone: () -> Unit,
    onManageInstalled: () -> Unit,
    onOpenAdvancedDashboard: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var showTechnicalDetails by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("one_tap_install_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Top Header: Profile, Summary, Overall Progress, Phase
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GlassFill)
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(manifest.profileName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(manifest.profileSummary, color = TextSecondary, fontSize = 11.sp)
                    }
                    if (manifest.isRunning) {
                        OutlinedButton(onClick = onCancel, modifier = Modifier.testTag("one_tap_cancel_btn")) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel", fontSize = 12.sp)
                        }
                    }
                }

                val animatedOverall by animateFloatAsState(
                    targetValue = manifest.overallFraction,
                    animationSpec = tween(durationMillis = if (reducedMotion) 0 else 280),
                    label = "overallProgress",
                )
                LinearProgressIndicator(
                    progress = { animatedOverall },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = when (manifest.phase) {
                        OneTapRunPhase.COMPLETED -> SpotifyGreen
                        OneTapRunPhase.FAILED, OneTapRunPhase.COMPLETED_WITH_ISSUES -> BrandCoral
                        else -> BrandGold
                    },
                    trackColor = Color.White.copy(alpha = 0.12f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        manifest.phase.label,
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${manifest.finishedRepos}/${manifest.totalRepos} repos · ${manifest.installedExtensions} installed",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // Final Completion Banner (ONLY when verifiedComplete is true)
        if (!manifest.isRunning && manifest.canShowFinalSuccess) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SpotifyGreen.copy(alpha = 0.14f))
                        .border(1.dp, SpotifyGreen.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(16.dp)
                        .testTag("one_tap_completion_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SpotifyGreen, modifier = Modifier.size(28.dp))
                        Column {
                            Text("Installation Complete", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                "All repositories and eligible extensions for ${manifest.profileName} are installed and verified.",
                                color = TextPrimary,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Text(
                        "Repositories: ${manifest.completedRepos} · Extensions: ${manifest.installedExtensions} · Ecosystems: ${
                            manifest.selectedEcosystems.joinToString(", ") { it.label }
                        }",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onDone,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Done", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = onManageInstalled, modifier = Modifier.weight(1f)) {
                            Text("Manage Installed", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TextButton(onClick = onOpenAdvancedDashboard, modifier = Modifier.align(Alignment.End)) {
                        Text("Open Advanced Dashboard", color = BrandGold, fontSize = 12.sp)
                    }
                }
            }
        } else if (!manifest.isRunning && manifest.phase != OneTapRunPhase.IDLE) {
            // Recovery State (never falsely claim 100% completion)
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(BrandCoral.copy(alpha = 0.12f))
                        .border(1.dp, BrandCoral.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(16.dp)
                        .testTag("one_tap_recovery_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (manifest.phase == OneTapRunPhase.CANCELLED) "Installation Cancelled" else "Action Needed",
                                color = BrandCoral,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            )
                            Text(
                                manifest.summaryError ?: "Some items could not be completed. Successful items were preserved.",
                                color = TextPrimary,
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (manifest.failedRepos > 0 || manifest.failedExtensions > 0 || manifest.phase == OneTapRunPhase.CANCELLED) {
                            Button(
                                onClick = onRetryFailed,
                                colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Retry Failed", fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(onClick = onDone, modifier = Modifier.weight(1f)) {
                            Text("Back to Setup")
                        }
                    }

                    TextButton(onClick = { showTechnicalDetails = !showTechnicalDetails }) {
                        Text(if (showTechnicalDetails) "Hide Technical Details" else "View Technical Details", fontSize = 11.sp, color = TextSecondary)
                    }
                    AnimatedVisibility(visible = showTechnicalDetails) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            manifest.preflightIssues.forEach { issue ->
                                Text("• [${issue.code}] ${issue.message}", color = TextSecondary, fontSize = 11.sp)
                            }
                            manifest.repos.filter { it.error != null }.forEach { r ->
                                Text("• ${r.repoName}: ${r.error}", color = BrandCoral, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Repository Installation List + Extension Installation Section Underneath Each Repo
        items(manifest.repos, key = { it.repoUrl }) { repoOp ->
            AnimatedRepoInstallCard(
                repoOp = repoOp,
                reducedMotion = reducedMotion,
                onRetryRepo = onRetryFailed,
            )
        }
    }
}

@Composable
private fun AnimatedRepoInstallCard(
    repoOp: ManifestRepoOp,
    reducedMotion: Boolean,
    onRetryRepo: () -> Unit,
) {
    var expanded by remember(repoOp.repoUrl) {
        mutableStateOf(repoOp.status == RepoInstallPhaseStatus.INSTALLING_EXTENSIONS || repoOp.failedExtensionCount > 0)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(GlassFill)
            .border(
                1.dp,
                when (repoOp.status) {
                    RepoInstallPhaseStatus.COMPLETED -> SpotifyGreen.copy(alpha = 0.4f)
                    RepoInstallPhaseStatus.FAILED -> BrandCoral.copy(alpha = 0.45f)
                    RepoInstallPhaseStatus.WAITING -> Color.White.copy(alpha = 0.08f)
                    else -> BrandGold.copy(alpha = 0.4f)
                },
                RoundedCornerShape(14.dp),
            )
            .padding(14.dp)
            .testTag("repo_install_card_${repoOp.repoName}"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedRepoStatusCircle(
                status = repoOp.status,
                progress = repoOp.progressFraction,
                reducedMotion = reducedMotion,
            )

            Column(Modifier.weight(1f)) {
                Text(repoOp.repoName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    buildString {
                        append(repoOp.ecosystem.label)
                        append(" · ")
                        append(repoOp.status.label)
                        if (repoOp.eligibleCount > 0) {
                            append(" (${repoOp.installedExtensionCount}/${repoOp.eligibleCount})")
                        }
                    },
                    color = when (repoOp.status) {
                        RepoInstallPhaseStatus.COMPLETED -> SpotifyGreen
                        RepoInstallPhaseStatus.FAILED -> BrandCoral
                        else -> TextSecondary
                    },
                    fontSize = 12.sp,
                )
            }

            if (repoOp.status == RepoInstallPhaseStatus.FAILED) {
                TextButton(onClick = onRetryRepo) {
                    Icon(Icons.Default.Refresh, contentDescription = "Retry", tint = BrandGold, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry", color = BrandGold, fontSize = 12.sp)
                }
            } else if (repoOp.extensions.isNotEmpty()) {
                IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = TextSecondary,
                    )
                }
            }
        }

        if (repoOp.error != null) {
            Text(repoOp.error, color = BrandCoral, fontSize = 11.sp)
        }

        // Extension Installation Section underneath corresponding repository
        if (repoOp.extensions.isNotEmpty() && (expanded || repoOp.status == RepoInstallPhaseStatus.INSTALLING_EXTENSIONS)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    "Extensions: ${repoOp.installedExtensionCount} installed · ${repoOp.discoveredCount} discovered",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                repoOp.extensions.take(25).forEach { ext ->
                    ExtensionProgressRow(ext)
                }
                if (repoOp.extensions.size > 25) {
                    Text(
                        "+${repoOp.extensions.size - 25} more extensions",
                        color = TextTertiary,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
fun AnimatedRepoStatusCircle(
    status: RepoInstallPhaseStatus,
    progress: Float,
    reducedMotion: Boolean,
) {
    val active = status == RepoInstallPhaseStatus.VALIDATING ||
        status == RepoInstallPhaseStatus.INSTALLING_REPO ||
        status == RepoInstallPhaseStatus.DISCOVERING_EXTENSIONS ||
        status == RepoInstallPhaseStatus.INSTALLING_EXTENSIONS

    val infiniteTransition = rememberInfiniteTransition(label = "repoSpin")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "repoAngle",
    )
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 250),
        label = "repoProgress",
    )
    val checkScale by animateFloatAsState(
        targetValue = if (status == RepoInstallPhaseStatus.COMPLETED) 1f else 0.7f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 260),
        label = "checkScale",
    )

    Box(
        modifier = Modifier
            .size(34.dp)
            .semantics { contentDescription = "Repository status: ${status.label}" },
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            RepoInstallPhaseStatus.WAITING -> {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                }
            }
            RepoInstallPhaseStatus.COMPLETED -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .scale(checkScale)
                        .clip(CircleShape)
                        .background(SpotifyGreen.copy(alpha = 0.2f))
                        .border(2.dp, SpotifyGreen, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Completed", tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                }
            }
            RepoInstallPhaseStatus.FAILED -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(BrandCoral.copy(alpha = 0.18f))
                        .border(2.dp, BrandCoral, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = "Failed", tint = BrandCoral, modifier = Modifier.size(18.dp))
                }
            }
            else -> {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(color = Color.White.copy(alpha = 0.12f), style = stroke)
                    if (active) {
                        val sweep = (animatedProgress * 360f).coerceAtLeast(60f)
                        val start = if (reducedMotion) -90f else rotation - 90f
                        drawArc(
                            color = BrandGold,
                            startAngle = start,
                            sweepAngle = sweep.coerceAtMost(330f),
                            useCenter = false,
                            style = stroke,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionProgressRow(ext: ManifestExtensionOp) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (ext.status) {
            InstallItemStatus.INSTALLED -> Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
            InstallItemStatus.FAILED -> Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(14.dp))
            InstallItemStatus.INSTALLING -> CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = BrandGold)
            else -> Icon(Icons.Default.Extension, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(14.dp))
        }
        Text(
            ext.name,
            color = TextPrimary,
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            ext.message ?: ext.status.name.lowercase().replaceFirstChar { it.uppercase() },
            color = when (ext.status) {
                InstallItemStatus.INSTALLED -> SpotifyGreen
                InstallItemStatus.FAILED -> BrandCoral
                else -> TextSecondary
            },
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Section 8: Add More Repositories & Manage Repository Extensions independently of Profile installation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddMoreRepositoriesView(
    repos: List<SmartRepoItem>,
    supportedEcosystems: List<SourceEcosystem>,
    addingRepoUrl: String?,
    loadedExtensionsByRepo: Map<String, List<SmartExtensionItem>>,
    onAddRepo: (SmartRepoItem) -> Unit,
    onAddManualUrl: () -> Unit,
    onLoadRepoExtensions: (SmartRepoItem) -> Unit,
    onInstallExtension: (SmartExtensionItem) -> Unit,
    onRemoveRepo: (SmartRepoItem) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var ecoFilter by remember { mutableStateOf<SourceEcosystem?>(null) }
    var expandedRepoUrl by remember { mutableStateOf<String?>(null) }

    val filtered = remember(repos, query, ecoFilter) {
        repos.filter { r ->
            (ecoFilter == null || r.ecosystem == ecoFilter) &&
                (query.isBlank() || r.name.contains(query, ignoreCase = true) || r.url.contains(query, ignoreCase = true))
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("add_more_repositories_view"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Repositories", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "Add repositories or manage individual extensions without altering your saved Profile.",
                        color = TextSecondary,
                        fontSize = 11.sp,
                    )
                }
                Button(
                    onClick = onAddManualUrl,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                    modifier = Modifier.testTag("add_manual_repo_url_btn"),
                ) {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add URL", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search repositories") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = ecoFilter == null,
                    onClick = { ecoFilter = null },
                    label = { Text("All", fontSize = 11.sp) },
                )
                supportedEcosystems.forEach { eco ->
                    FilterChip(
                        selected = ecoFilter == eco,
                        onClick = { ecoFilter = if (ecoFilter == eco) null else eco },
                        label = { Text(eco.label, fontSize = 11.sp) },
                    )
                }
            }
        }

        items(filtered, key = { it.url }) { repo ->
            val norm = OneTapInstallerEngine.let { com.shintopc.cinova.developer.installer.SmartInstallerEngine.normalizeUrl(repo.url) }
            val isExpanded = expandedRepoUrl == norm
            val repoExts = loadedExtensionsByRepo[norm].orEmpty()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassFill)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(repo.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(
                            "${repo.ecosystem.label}${if (repo.isAdded) " · Added" else ""}",
                            color = if (repo.isAdded) SpotifyGreen else TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    if (!repo.isAdded) {
                        Button(
                            onClick = { onAddRepo(repo) },
                            enabled = addingRepoUrl != norm,
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                        ) {
                            if (addingRepoUrl == norm) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = OnAccent)
                            } else {
                                Text("Add", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                if (!isExpanded) {
                                    expandedRepoUrl = norm
                                    onLoadRepoExtensions(repo)
                                } else {
                                    expandedRepoUrl = null
                                }
                            },
                        ) {
                            Text(if (isExpanded) "Hide" else "Extensions", fontSize = 11.sp)
                        }
                        IconButton(onClick = { onRemoveRepo(repo) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Remove repository", tint = BrandCoral, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (isExpanded) {
                    if (repoExts.isEmpty()) {
                        Text("Loading extensions...", color = TextSecondary, fontSize = 11.sp)
                    } else {
                        repoExts.take(30).forEach { ext ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    ext.name,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (ext.installed && !ext.updateAvailable) {
                                    Text("Installed", color = SpotifyGreen, fontSize = 11.sp)
                                } else {
                                    TextButton(onClick = { onInstallExtension(ext) }) {
                                        Text(if (ext.updateAvailable) "Update" else "Install", color = BrandGold, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
