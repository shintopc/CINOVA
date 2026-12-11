/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.sources

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.sources.directory.AddedSourceRecord
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.DirectoryCollection
import com.shintopc.cinova.sources.directory.DirectoryRepo
import com.shintopc.cinova.sources.directory.DirectorySort
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceDirectoryCatalog
import com.shintopc.cinova.sources.directory.SourceEcosystem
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
import com.shintopc.cinova.ui.tv.LocalTvMode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddSourceScreen(
    onBack: () -> Unit,
    onOpenMySources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tvMode = LocalTvMode.current
    val palette = LocalMtPalette.current

    val catalogState by SourceDirectoryCatalog.state.collectAsState()
    val addedSources by MySourcesStore.sources.collectAsState()
    val adultEnabled by OnlineSettings.adult.collectAsState()

    var query by rememberSaveable { mutableStateOf("") }
    var collection by rememberSaveable { mutableStateOf(DirectoryCollection.ALL) }
    var selectedEcosystem by rememberSaveable { mutableStateOf<SourceEcosystem?>(null) }
    var selectedCompatibility by rememberSaveable { mutableStateOf<Compatibility?>(null) }
    var sort by rememberSaveable { mutableStateOf(DirectorySort.POPULARITY) }

    var addingUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingThirdParty by remember { mutableStateOf<DirectoryRepo?>(null) }
    var previewAdded by remember { mutableStateOf<AddedSourceRecord?>(null) }
    var showManualUrlDialog by remember { mutableStateOf(false) }

    val devModeEnabled by com.shintopc.cinova.developer.DeveloperMode.enabled.collectAsState()

    LaunchedEffect(devModeEnabled) {
        com.shintopc.cinova.developer.DeveloperMode.init(context.applicationContext)
        MySourcesStore.start(context.applicationContext)
        MySourcesStore.reconcileFromManagers(context.applicationContext)
        if (devModeEnabled) {
            SourceDirectoryCatalog.load(context.applicationContext)
        }
    }

    val addedKeySet = remember(addedSources) {
        addedSources.map { MySourcesStore.normalizeKey(it.url) }.toSet()
    }

    fun performAdd(url: String, repo: DirectoryRepo?) {
        scope.launch {
            addingUrls = addingUrls + url
            MySourcesStore.addSource(context.applicationContext, url, repo)
                .onSuccess { rec ->
                    AppMessages.success(context, "${rec.name} added")
                    previewAdded = rec
                }
                .onFailure { err ->
                    AppMessages.error(context, OnlineErrors.friendly(err))
                }
            addingUrls = addingUrls - url
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("add_source_screen"),
    ) {
        SubPageHeader(
            title = "Add Source",
            subtitle = "Universal repository directory",
            onBack = onBack,
        ) {
            TextButton(
                onClick = onOpenMySources,
                modifier = Modifier.testTag("add_source_my_sources_btn"),
            ) {
                Text("My Sources (${addedSources.size})", color = BrandGold, fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = { showManualUrlDialog = true },
                modifier = Modifier.testTag("add_source_manual_url_btn"),
            ) {
                Icon(Icons.Default.Link, contentDescription = "Add by URL", tint = TextPrimary)
            }
            IconButton(
                onClick = { scope.launch { SourceDirectoryCatalog.load(context.applicationContext, force = true) } },
                modifier = Modifier.testTag("add_source_refresh_btn"),
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Refresh directory", tint = TextPrimary)
            }
        }

        if (catalogState is SourceDirectoryCatalog.State.Loading) {
            LinearProgressIndicator(
                color = BrandGold,
                trackColor = GlassFill,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        val ready = if (devModeEnabled) catalogState as? SourceDirectoryCatalog.State.Ready else null
        val allRepos = ready?.repos.orEmpty()
        val allProfiles by com.shintopc.cinova.profiles.Profiles.profiles.collectAsState()
        val currentProfileId by com.shintopc.cinova.profiles.Profiles.currentFlow.collectAsState()
        val nsfwOnlyProfile = remember(allProfiles, currentProfileId) {
            allProfiles.firstOrNull { it.id == currentProfileId }?.contentMode == com.shintopc.cinova.profiles.Profiles.ContentMode.NSFW_ONLY
        }
        val filtered = remember(allRepos, query, collection, selectedEcosystem, selectedCompatibility, sort, nsfwOnlyProfile) {
            SourceDirectoryCatalog.filterAndSort(
                repos = allRepos,
                query = query,
                collection = collection,
                ecosystem = selectedEcosystem,
                compatibility = selectedCompatibility,
                sort = sort,
                includeAdult = nsfwOnlyProfile,
            )
        }

        val columns = if (tvMode) 2 else 1

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxSize()
                .testTag("add_source_grid"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Search & Directory Meta
            item(span = { GridItemSpan(columns) }, key = "search_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text("Search CloudStream, Stremio, SkyStream, developers…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_source_search"),
                    )

                    if (ready?.warning != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BrandCoral.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth().testTag("add_source_offline_banner"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.CloudOff, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(ready.warning, color = TextPrimary, fontSize = 12.sp)
                            }
                        }
                    }

                    // Collections row (Featured, Popular, Recently Updated, All, Official, Community)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("add_source_collections"),
                    ) {
                        items(DirectoryCollection.entries) { col ->
                            val selected = collection == col
                            FilterChip(
                                selected = selected,
                                onClick = { collection = col },
                                label = { Text(col.label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BrandGold.copy(alpha = 0.22f),
                                    selectedLabelColor = BrandGold,
                                ),
                                modifier = Modifier.testTag("collection_${col.name.lowercase()}"),
                            )
                        }
                    }

                    // Ecosystem filter row
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("add_source_ecosystems"),
                    ) {
                        item {
                            FilterChip(
                                selected = selectedEcosystem == null,
                                onClick = { selectedEcosystem = null },
                                label = { Text("All platforms") },
                            )
                        }
                        val ecosystems = listOf(
                            SourceEcosystem.CLOUDSTREAM,
                            SourceEcosystem.STREMIO,
                            SourceEcosystem.SKYSTREAM,
                            SourceEcosystem.VEGA,
                            SourceEcosystem.NUVIO,
                            SourceEcosystem.ANIYOMI,
                            SourceEcosystem.MIHON,
                            SourceEcosystem.MANGAYOMI,
                        )
                        items(ecosystems) { eco ->
                            FilterChip(
                                selected = selectedEcosystem == eco,
                                onClick = { selectedEcosystem = if (selectedEcosystem == eco) null else eco },
                                label = { Text(eco.label, maxLines = 1) },
                                modifier = Modifier.testTag("eco_${eco.name.lowercase()}"),
                            )
                        }
                    }

                    // Compatibility & Sort row
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Compatibility.entries.filter { it != Compatibility.UNSUPPORTED }.forEach { comp ->
                            FilterChip(
                                selected = selectedCompatibility == comp,
                                onClick = { selectedCompatibility = if (selectedCompatibility == comp) null else comp },
                                label = { Text(comp.label) },
                            )
                        }
                        DirectorySort.entries.forEach { s ->
                            FilterChip(
                                selected = sort == s,
                                onClick = { sort = s },
                                label = { Text("Sort: ${s.label}") },
                                modifier = Modifier.testTag("sort_${s.name.lowercase()}"),
                            )
                        }
                    }

                    val countLabel = "${filtered.size} repositories"
                    val refreshedLabel = ready?.lastRefreshedAt?.takeIf { it > 0 }?.let {
                        " · Verified ${formatShortDate(it)}"
                    }.orEmpty()
                    val unaddedInFilter = remember(filtered, addedKeySet) {
                        filtered.filter {
                            it.compatibility != Compatibility.UNSUPPORTED &&
                                MySourcesStore.normalizeKey(it.url) !in addedKeySet
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "$countLabel$refreshedLabel",
                            color = TextTertiary,
                            fontSize = 12.sp,
                            modifier = Modifier.testTag("add_source_count"),
                        )
                        if (selectedEcosystem != null && unaddedInFilter.isNotEmpty()) {
                            TextButton(
                                enabled = addingUrls.isEmpty(),
                                onClick = {
                                    scope.launch {
                                        var added = 0
                                        for (batch in unaddedInFilter.chunked(8)) {
                                            addingUrls = addingUrls + batch.map { it.url }
                                            val ok = coroutineScope {
                                                batch.map { repo ->
                                                    async {
                                                        MySourcesStore.addSource(context.applicationContext, repo.url, repo).isSuccess
                                                    }
                                                }.awaitAll()
                                            }
                                            added += ok.count { it }
                                            addingUrls = addingUrls - batch.map { it.url }.toSet()
                                        }
                                        AppMessages.success(context, "Added $added of ${unaddedInFilter.size} sources")
                                    }
                                },
                            ) {
                                Text("Add all (${unaddedInFilter.size})", color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            if (!devModeEnabled) {
                item(span = { GridItemSpan(columns) }, key = "manual_only") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassFill,
                        modifier = Modifier.fillMaxWidth().testTag("add_source_manual_only"),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Manual repository setup", color = TextPrimary, fontWeight = FontWeight.Bold)
                            Text(
                                "Add any supported CloudStream, Stremio, Aniyomi, or JavaScript repository by URL. Built-in repositories are hidden in standard mode.",
                                color = TextSecondary,
                                fontSize = 13.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showManualUrlDialog = true }) {
                                    Text("Add by URL")
                                }
                                OutlinedButton(onClick = onOpenMySources) {
                                    Text("My Sources (${addedSources.size})")
                                }
                            }
                        }
                    }
                }
                if (addedSources.isNotEmpty()) {
                    item(span = { GridItemSpan(columns) }, key = "installed_repos_hdr") {
                        Text(
                            "Installed repositories (${addedSources.size})",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(addedSources, key = { "installed_" + it.url }) { rec ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = GlassFill,
                            modifier = Modifier.fillMaxWidth().testTag("add_source_installed_repo"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        rec.name,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${rec.ecosystem.label} · ${if (rec.enabled) "Enabled" else "Disabled"}",
                                        color = TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                androidx.compose.material3.Switch(
                                    checked = rec.enabled,
                                    onCheckedChange = { enabled ->
                                        scope.launch {
                                            MySourcesStore.setEnabled(context.applicationContext, rec.url, enabled)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            } else if (catalogState is SourceDirectoryCatalog.State.Error && filtered.isEmpty()) {
                item(span = { GridItemSpan(columns) }, key = "error") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassFill,
                        modifier = Modifier.fillMaxWidth().testTag("add_source_error"),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Couldn't load repository directory", color = TextPrimary, fontWeight = FontWeight.Bold)
                            Text((catalogState as SourceDirectoryCatalog.State.Error).message, color = TextSecondary, fontSize = 13.sp)
                            Button(onClick = { scope.launch { SourceDirectoryCatalog.load(context.applicationContext, force = true) } }) {
                                Text("Retry")
                            }
                        }
                    }
                }
            } else if (filtered.isEmpty() && catalogState !is SourceDirectoryCatalog.State.Loading) {
                item(span = { GridItemSpan(columns) }, key = "empty") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassFill,
                        modifier = Modifier.fillMaxWidth().testTag("add_source_empty"),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("No matching repositories", color = TextPrimary, fontWeight = FontWeight.Bold)
                            Text("Try clearing your search or platform filters, or add a repository URL directly.", color = TextSecondary, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    query = ""
                                    collection = DirectoryCollection.ALL
                                    selectedEcosystem = null
                                    selectedCompatibility = null
                                }) { Text("Reset filters") }
                                Button(onClick = { showManualUrlDialog = true }) { Text("Add by URL") }
                            }
                        }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { repo ->
                    val isAdded = MySourcesStore.normalizeKey(repo.url) in addedKeySet
                    val isAdding = repo.url in addingUrls
                    DirectoryRepoCard(
                        repo = repo,
                        isAdded = isAdded,
                        isAdding = isAdding,
                        accentColor = palette.accent,
                        onAddClick = {
                            if (repo.isThirdParty) {
                                pendingThirdParty = repo
                            } else {
                                performAdd(repo.url, repo)
                            }
                        },
                        onAddedClick = onOpenMySources,
                    )
                }
            }

            item(span = { GridItemSpan(columns) }, key = "bottom_spacer") {
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    // Third-party security notice before adding unverified community repositories
    pendingThirdParty?.let { repo ->
        TsukiDialog(
            onDismissRequest = { pendingThirdParty = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = BrandGold)
                    Text("Third-party repository")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${repo.name} is maintained by ${repo.developer} (${repo.ecosystem.label}), not by CINOVA.",
                        color = TextPrimary,
                        fontSize = 13.sp,
                    )
                    repo.compatibilityNote?.let {
                        Text(it, color = TextSecondary, fontSize = 12.sp)
                    }
                    Text(
                        "Only add repositories you trust. CINOVA validates the manifest over HTTPS and never silently installs addons or exposes private user data.",
                        color = TextTertiary,
                        fontSize = 12.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingThirdParty = null
                        performAdd(repo.url, repo)
                    },
                    modifier = Modifier.testTag("confirm_third_party_add"),
                ) {
                    Text("Add Source", color = BrandGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingThirdParty = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Manual URL fallback dialog (for repositories not yet in the directory)
    if (showManualUrlDialog) {
        UrlDialog(
            title = "Add source by URL",
            hint = "https://… (repo.json, manifest.json, index.min.json)",
            examples = "Supports CloudStream, Stremio, Vega, Nuvio, SkyStream, Aniyomi, Mihon, and Mangayomi HTTPS links.",
            onDismiss = { showManualUrlDialog = false },
        ) { url ->
            showManualUrlDialog = false
            performAdd(url, null)
        }
    }

    // Available addons preview after a repository is added
    previewAdded?.let { rec ->
        TsukiDialog(
            onDismissRequest = { previewAdded = null },
            title = { Text("${rec.name} added") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${rec.ecosystem.label} · ${rec.compatibility.label}",
                        color = BrandGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    rec.compatibilityNote?.let { Text(it, color = TextSecondary, fontSize = 12.sp) }
                    if (rec.addons.isNotEmpty()) {
                        Text(
                            "Available addons (${rec.addons.size}):",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        rec.addons.take(6).forEach { a ->
                            Text("• ${a.name}${if (a.version.isNotBlank()) " (v${a.version})" else ""}", color = TextSecondary, fontSize = 12.sp)
                        }
                        if (rec.addons.size > 6) {
                            Text("…and ${rec.addons.size - 6} more in My Sources.", color = TextTertiary, fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { previewAdded = null; onOpenMySources() }) {
                    Text("Open My Sources", color = BrandGold, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { previewAdded = null }) {
                    Text("Done")
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectoryRepoCard(
    repo: DirectoryRepo,
    isAdded: Boolean,
    isAdding: Boolean,
    accentColor: Color,
    onAddClick: () -> Unit,
    onAddedClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) accentColor else TextPrimary.copy(alpha = 0.08f),
        label = "repo_card_focus",
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassFill,
        modifier = Modifier
            .fillMaxWidth()
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(20.dp))
            .onFocusChanged { focused = it.isFocused }
            .testTag("directory_repo_card_${repo.id}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RepoLogoBadge(repo)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = repo.name,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (repo.isOfficial) {
                            Icon(Icons.Default.Verified, contentDescription = "Official", tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                        }
                    }
                    Text(
                        text = "${repo.developer} · ${repo.ecosystem.label}",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                when {
                    repo.compatibility == Compatibility.UNSUPPORTED -> {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.heightIn(min = 38.dp),
                        ) { Text("Unsupported", fontSize = 12.sp) }
                    }
                    isAdding -> {
                        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = BrandGold, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        }
                    }
                    isAdded -> {
                        OutlinedButton(
                            onClick = onAddedClick,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.heightIn(min = 38.dp).testTag("repo_added_btn_${repo.id}"),
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Added", color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    else -> {
                        Button(
                            onClick = onAddClick,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                            modifier = Modifier.heightIn(min = 38.dp).testTag("repo_add_btn_${repo.id}"),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Source", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (repo.description.isNotBlank()) {
                Text(
                    text = repo.description,
                    color = TextSecondary,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = repo.compatibility.label,
                    tint = when (repo.compatibility) {
                        Compatibility.SUPPORTED -> SpotifyGreen
                        Compatibility.LIMITED -> BrandGold
                        Compatibility.UNSUPPORTED -> BrandCoral
                    },
                )
                StatusPill(
                    text = if (repo.isOfficial) "Official" else "Community",
                    tint = if (repo.isOfficial) SpotifyGreen else TextSecondary,
                )
                repo.addonCount?.let { count ->
                    StatusPill(text = "$count addon${if (count == 1) "" else "s"}", tint = TextSecondary)
                }
                if (repo.updatedAt > 0L) {
                    StatusPill(text = "Updated ${formatShortDate(repo.updatedAt)}", tint = TextTertiary)
                }
            }
        }
    }
}

@Composable
private fun RepoLogoBadge(repo: DirectoryRepo) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(BrandGold.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        if (!repo.iconUrl.isNullOrBlank()) {
            AsyncImage(
                model = repo.iconUrl,
                contentDescription = repo.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = repo.name.take(1).uppercase().ifBlank { "S" },
                color = BrandGold,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
            )
        }
    }
}

@Composable
internal fun StatusPill(text: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

internal fun formatShortDate(ms: Long): String =
    runCatching { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms)) }.getOrDefault("")
