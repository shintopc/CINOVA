/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.ecosystem.PluginEntry
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.TsukiDialog
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ADR-047: Sources → Script repos. One list for every script ecosystem the registry runs (Vega in
 * this version); each source carries its ecosystem as a text badge. Nothing is suggested or built
 * in: the user pastes a repository they trust. Rows are the hub's [HubCard]s, so D-pad focus works
 * the same as in the other tabs; removal asks first, with Cancel focused on TV by the dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScriptReposTab(
    filterEcosystem: com.shintopc.cinova.sources.SourceHub.Ecosystem? = null,
    onBrowseDirectory: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by EcosystemRegistry.state.collectAsState()
    val problems by EcosystemRegistry.problems.collectAsState()
    val devModeEnabled by com.shintopc.cinova.developer.DeveloperMode.enabled.collectAsState()
    LaunchedEffect(Unit) { com.shintopc.cinova.developer.DeveloperMode.init(context.applicationContext) }
    val dirState by com.shintopc.cinova.sources.directory.SourceDirectoryCatalog.state.collectAsState()
    LaunchedEffect(devModeEnabled) {
        if (devModeEnabled) com.shintopc.cinova.sources.directory.SourceDirectoryCatalog.load(context.applicationContext)
    }
    var available by remember { mutableStateOf<List<Pair<EcosystemRegistry.Repo, PluginEntry>>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<EcosystemRegistry.Repo?>(null) }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    val discoverRepos = remember(dirState, filterEcosystem, devModeEnabled) {
        if (!devModeEnabled) emptyList() else {
            val all = (dirState as? com.shintopc.cinova.sources.directory.SourceDirectoryCatalog.State.Ready)?.repos
                ?: com.shintopc.cinova.sources.directory.SourceDirectoryCatalog.seedRepos()
            val targetEco = when (filterEcosystem) {
                com.shintopc.cinova.sources.SourceHub.Ecosystem.SKYSTREAM -> setOf(com.shintopc.cinova.sources.directory.SourceEcosystem.SKYSTREAM)
                com.shintopc.cinova.sources.SourceHub.Ecosystem.NUVIO -> setOf(com.shintopc.cinova.sources.directory.SourceEcosystem.NUVIO)
                com.shintopc.cinova.sources.SourceHub.Ecosystem.VEGA -> setOf(com.shintopc.cinova.sources.directory.SourceEcosystem.VEGA)
                com.shintopc.cinova.sources.SourceHub.Ecosystem.HIKARI -> setOf(com.shintopc.cinova.sources.directory.SourceEcosystem.HIKARI)
                com.shintopc.cinova.sources.SourceHub.Ecosystem.ZANGETSU -> setOf(com.shintopc.cinova.sources.directory.SourceEcosystem.ZANGETSU)
                else -> setOf(
                    com.shintopc.cinova.sources.directory.SourceEcosystem.VEGA,
                    com.shintopc.cinova.sources.directory.SourceEcosystem.NUVIO,
                    com.shintopc.cinova.sources.directory.SourceEcosystem.SKYSTREAM,
                    com.shintopc.cinova.sources.directory.SourceEcosystem.HIKARI,
                    com.shintopc.cinova.sources.directory.SourceEcosystem.ZANGETSU,
                )
            }
            all.filter { it.ecosystem in targetEco }
        }
    }
    val shownRepos = remember(state.repos, filterEcosystem) {
        if (filterEcosystem == null) state.repos else state.repos.filter { it.ecosystem == filterEcosystem }
    }
    val shownInstalled = remember(state.installed, filterEcosystem) {
        if (filterEcosystem == null) state.installed else state.installed.filter { it.ecosystem == filterEcosystem }
    }
    val shownAvailable = remember(available, filterEcosystem) {
        if (filterEcosystem == null) available else available.filter { it.first.ecosystem == filterEcosystem }
    }
    suspend fun refresh() { loading = true; available = runCatching { EcosystemRegistry.available(context) }.getOrDefault(available); loading = false }
    LaunchedEffect(state.repos.size) { if (state.repos.isNotEmpty()) refresh() }
    fun addRepo(url: String): kotlinx.coroutines.Job = scope.launch {
        loading = true
        EcosystemRegistry.addRepo(context, url)
            .onSuccess { AppMessages.success(context, "${it.name} added · ${it.plugins.size} providers"); refresh() }
            .onFailure { AppMessages.error(context, OnlineErrors.friendly(it), "Retry") { addRepo(url) } }
        loading = false
    }
    fun addAllRepos(urls: List<String>) {
        if (urls.isEmpty()) return
        scope.launch {
            loading = true
            var added = 0
            for (u in urls) {
                EcosystemRegistry.addRepo(context, u).onSuccess { added++ }
            }
            refresh()
            loading = false
            AppMessages.success(context, "Added $added of ${urls.size} repositories")
        }
    }
    fun installAllProviders(items: List<Pair<EcosystemRegistry.Repo, PluginEntry>>) {
        if (items.isEmpty()) return
        scope.launch {
            loading = true
            var count = 0
            for ((r, e) in items) {
                EcosystemRegistry.install(context, r, e).onSuccess { count++ }
            }
            OnlineRepository.clearCaches()
            loading = false
            AppMessages.success(context, "Installed $count of ${items.size} sources")
        }
    }
    val installed = state.installed.associateBy { it.repoUrl to it.id }

    Column(Modifier.fillMaxSize()) {
        if (loading) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize().testTag("hub_scripts"), state = com.shintopc.cinova.ui.components.ScrollMemory.list("hub_scripts"),
            contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("about") {
                val ecoLabel = filterEcosystem?.label
                Text(
                    if (ecoLabel != null) "$ecoLabel repositories you add are listed here. Paste a repository manifest link or browse the Source Directory."
                    else "Vega provider repositories run in a sandboxed JavaScript engine: no access to your files, your apps or your home network, " +
                        "and each call is time-limited. Nuvio and SkyStream repositories are also managed here. " +
                        "Streams that need DRM keys from a provider are not played.",
                    color = TextSecondary, fontSize = 13.sp,
                )
            }
            item("repos") {
                SectionTitle(
                    "Your repositories",
                    if (filterEcosystem != null) "Paste a ${filterEcosystem.label} repository link" else "Paste a manifest.json or repository link you trust",
                    "Add" to { add = true },
                )
            }
            if (onBrowseDirectory != null) {
                item("browse_dir") {
                    TextButton(onClick = onBrowseDirectory) { Text("Browse Source Directory", color = SpotifyGreen) }
                }
            }
            if (shownRepos.isEmpty()) item("norepo") {
                Text("No repositories yet.", color = TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
            items(shownRepos, key = { "r" + it.url }) { r ->
                val repoEnabled = EcosystemRegistry.isRepoEnabled(r.url)
                HubCard(r.name, r.url, badge = r.ecosystem.label, modifier = Modifier.testTag("script_repo")) {
                    androidx.compose.material3.Switch(
                        checked = repoEnabled,
                        onCheckedChange = { on ->
                            scope.launch {
                                withContext(Dispatchers.IO) { EcosystemRegistry.setRepoEnabled(context, r.url, on) }
                                com.shintopc.cinova.sources.directory.MySourcesStore.setEnabled(context.applicationContext, r.url, on)
                            }
                        },
                        modifier = Modifier.testTag("script_repo_toggle"),
                    )
                    IconButton(onClick = { confirmRemove = r }) { Icon(Icons.Default.Delete, "Remove ${r.name}", tint = TextSecondary) }
                }
            }
            if (devModeEnabled) {
                val addedUrls = state.repos.map { it.url.trimEnd('/').lowercase() }.toSet()
                val unaddedDiscover = discoverRepos.filter { it.url.trimEnd('/').lowercase() !in addedUrls }
                item("discover_hdr") {
                    SectionTitle(
                        "Discover repositories",
                        "Prebuilt ${filterEcosystem?.label ?: "script"} repositories ready to add",
                        action = if (unaddedDiscover.isNotEmpty() && !loading) ("Add all (${unaddedDiscover.size})" to { addAllRepos(unaddedDiscover.map { it.url }) }) else null,
                    )
                }
                items(discoverRepos, key = { "d" + it.id }) { repo ->
                    val isAdded = repo.url.trimEnd('/').lowercase() in addedUrls
                    HubCard(
                        title = repo.name,
                        subtitle = "${repo.developer} · ${repo.description}",
                        badge = repo.ecosystem.label,
                        modifier = Modifier.testTag("script_discover_repo"),
                    ) {
                        TextButton(onClick = { addRepo(repo.url) }, enabled = !isAdded && !loading) {
                            Text(if (isAdded) "Added" else "Add", color = if (isAdded) TextTertiary else SpotifyGreen)
                        }
                    }
                }
            }
            item("inst") { SectionTitle("Installed", "${shownInstalled.size} sources") }
            items(shownInstalled, key = { "i" + it.key }) { p ->
                HubCard(p.name, "v${p.version}", badge = p.ecosystem.label, warning = problems[p.key]?.let { "Not loaded: $it" },
                    modifier = Modifier.testTag("script_installed")) {
                    IconButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { EcosystemRegistry.uninstall(context, p.key) }; OnlineRepository.clearCaches() }
                    }) { Icon(Icons.Default.Delete, "Uninstall ${p.name}", tint = TextSecondary) }
                }
            }
            if (shownRepos.isNotEmpty()) {
                fun categoryOf(e: PluginEntry): List<String> = e.types.map { t ->
                    when (t.trim().lowercase()) {
                        "movie", "movies", "film" -> "Movies"
                        "series", "tv", "tvseries", "show", "shows" -> "Series"
                        "anime", "animemovie", "ova" -> "Anime"
                        "live", "iptv" -> "Live"
                        "manga" -> "Manga"
                        else -> t.trim().replaceFirstChar { c -> c.uppercase() }
                    }
                }.distinct().ifEmpty { listOf("Other") }

                val availCategories = shownAvailable.flatMap { (_, e) -> categoryOf(e) }.distinct()
                val filteredAvail = if (selectedCategory == null) shownAvailable
                else shownAvailable.filter { (_, e) -> selectedCategory in categoryOf(e) }
                val pendingAvail = filteredAvail.filter { (r, e) ->
                    val have = installed[r.url to e.id]
                    have == null || have.version != e.version
                }
                item("avail") {
                    SectionTitle(
                        "Available",
                        "${filteredAvail.size} providers",
                        action = if (pendingAvail.isNotEmpty() && !loading) (
                            "Install ${selectedCategory ?: "all"} (${pendingAvail.size})" to { installAllProviders(pendingAvail) }
                        ) else null,
                        secondaryAction = "Refresh" to { scope.launch { refresh() } },
                    )
                    if (availCategories.size > 1) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        ) {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                label = { Text("All (${shownAvailable.size})") },
                                modifier = Modifier.testTag("script_cat_all"),
                            )
                            availCategories.forEach { cat ->
                                FilterChip(
                                    selected = selectedCategory == cat,
                                    onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                    label = { Text(cat) },
                                    modifier = Modifier.testTag("script_cat_${cat.lowercase()}"),
                                )
                            }
                        }
                    }
                }
                items(filteredAvail.take(400), key = { (r, e) -> "a" + r.url + "|" + e.id }) { (r, e) ->
                    val have = installed[r.url to e.id]
                    val upd = have != null && have.version != e.version
                    HubCard(e.name, "${r.ecosystem.label} · v${e.version}" + (e.types.firstOrNull()?.let { " · $it" } ?: ""),
                        badge = if (have != null && !upd) "Installed" else null, modifier = Modifier.testTag("script_available")) {
                        if (have == null || upd) IconButton(onClick = {
                            scope.launch {
                                loading = true
                                EcosystemRegistry.install(context, r, e)
                                    .onSuccess { AppMessages.success(context, "${e.name} installed"); OnlineRepository.clearCaches() }
                                    .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                                loading = false
                            }
                        }) { Icon(if (upd) Icons.Default.Refresh else Icons.Default.Download, if (upd) "Update ${e.name}" else "Install ${e.name}", tint = SpotifyGreen) }
                    }
                }
            }
        }
    }
    if (add) UrlDialog("Add script repository", "manifest.json link", "Vega provider repositories (manifest.json). Only add repositories you trust.", { add = false }) { url ->
        add = false
        addRepo(url)
    }
    confirmRemove?.let { r ->
        TsukiDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove ${r.name}?") },
            text = { Text("Installed sources from it stay until you uninstall them.") },
            confirmButton = { TextButton(onClick = { confirmRemove = null; scope.launch(Dispatchers.IO) { EcosystemRegistry.removeRepo(context, r.url) } }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancel") } },
        )
    }
}
