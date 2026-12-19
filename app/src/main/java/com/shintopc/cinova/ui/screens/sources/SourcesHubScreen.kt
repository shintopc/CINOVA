/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.sources

import com.shintopc.cinova.ui.components.TsukiDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.servers.DlnaTree
import com.shintopc.cinova.sources.servers.HomeServers
import com.shintopc.cinova.sources.servers.PlexClient
import com.shintopc.cinova.sources.stremio.StremioAddons
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One place for every source ecosystem besides CloudStream: Aniyomi (anime) and Mihon (manga)
 * extension repos, Stremio add-ons, Mangayomi-style JavaScript sources and home servers.
 * Everything runs on the device; nothing here needs a Yumeiro server.
 */
private enum class SourceDetailPage(val title: String, val subtitle: String) {
    JAVASCRIPT("JavaScript", "Mangayomi-format sources"),
    STREMIO("Stremio", "Catalogs and streams"),
    VEGA("Vega", "Vega JavaScript providers"),
    HIKARI("Hikari", "Hikari extensions"),
    ZANGETSU("Zangetsu", "Zangetsu extensions"),
    SKYSTREAM("SkyStream", "SkyStream provider repositories"),
    NUVIO("Nuvio", "Nuvio stream scrapers"),
    SCRIPT_REPOS("Script repos", "Vega, Nuvio & SkyStream repositories"),
    SERVERS("Home servers", "Jellyfin, Emby, Plex, DLNA, WebDAV, SMB"),
}

/**
 * Organized Sources hub overview and per-ecosystem detail views.
 */
@Composable
fun SourcesHubScreen(
    onBack: () -> Unit,
    initialTab: Int = 0,
    onOpenExtensions: () -> Unit = {},
    onOpenAddSource: () -> Unit = {},
    onOpenSourceHealth: () -> Unit = {},
) {
    val initialPage = remember(initialTab) {
        when (initialTab) {
            1 -> SourceDetailPage.STREMIO
            2 -> SourceDetailPage.JAVASCRIPT
            3 -> SourceDetailPage.SERVERS
            5 -> SourceDetailPage.SCRIPT_REPOS
            else -> null
        }
    }
    var detail by rememberSaveable { mutableStateOf(initialPage) }
    val context = LocalContext.current
    LaunchedEffect(Unit) { com.shintopc.cinova.sources.Bridges.start(context.applicationContext) }

    val handleBack: () -> Unit = {
        if (detail != null && initialPage == null) {
            detail = null
        } else {
            onBack()
        }
    }

    Column(Modifier.fillMaxSize().testTag("sources_hub")) {
        var any by remember { mutableStateOf(false) }
        val active = detail
        SubPageHeader(
            title = active?.title ?: "Sources",
            onBack = handleBack,
            subtitle = active?.subtitle ?: "Extensions, add-ons and home servers",
        ) {
            IconButton(onClick = { any = true }, modifier = Modifier.testTag("sources_add_any")) {
                Icon(Icons.Default.Add, contentDescription = "Add source", tint = BrandGold)
            }
            if (active == null) {
                IconButton(onClick = onOpenSourceHealth, modifier = Modifier.testTag("sources_help")) {
                    Icon(Icons.Default.HelpOutline, contentDescription = "Source status", tint = TextSecondary)
                }
            }
        }
        if (any) UniversalAddDialog(onDismiss = { any = false }, onServer = { out -> AppMessages.show(context, out.message); detail = SourceDetailPage.SERVERS })

        if (active == null) {
            SourcesOverview(
                onOpenExtensions = onOpenExtensions,
                onOpenAddSource = onOpenAddSource,
                onSelect = { detail = it },
            )
        } else {
            when (active) {
                SourceDetailPage.JAVASCRIPT -> JsTab()
                SourceDetailPage.STREMIO -> StremioTab()
                SourceDetailPage.VEGA -> ScriptReposTab(SourceHub.Ecosystem.VEGA, onOpenAddSource)
                SourceDetailPage.HIKARI -> ScriptReposTab(SourceHub.Ecosystem.HIKARI, onOpenAddSource)
                SourceDetailPage.ZANGETSU -> ScriptReposTab(SourceHub.Ecosystem.ZANGETSU, onOpenAddSource)
                SourceDetailPage.SKYSTREAM -> ScriptReposTab(SourceHub.Ecosystem.SKYSTREAM, onOpenAddSource)
                SourceDetailPage.NUVIO -> ScriptReposTab(SourceHub.Ecosystem.NUVIO, onOpenAddSource)
                SourceDetailPage.SCRIPT_REPOS -> ScriptReposTab(null, onOpenAddSource)
                SourceDetailPage.SERVERS -> ServersTab()
            }
        }
    }
}

@Composable
private fun SourcesOverview(
    onOpenExtensions: () -> Unit,
    onOpenAddSource: () -> Unit,
    onSelect: (SourceDetailPage) -> Unit,
) {
    val extState by ExtensionManager.state.collectAsState()
    val jsState by JsSources.state.collectAsState()
    val jsEnabled by JsSources.enabled.collectAsState()
    val stremioAddons by StremioAddons.addons.collectAsState()
    val stremioEnabled by StremioAddons.enabled.collectAsState()
    val scriptState by EcosystemRegistry.state.collectAsState()
    val scriptProblems by EcosystemRegistry.problems.collectAsState()
    val homeServers by HomeServers.servers.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val csHasAny = extState.installed.isNotEmpty() || extState.repos.isNotEmpty()
    val csEnabled = extState.installed.any { it.enabled } || extState.repos.any { it.enabled }
    val jsHasAny = jsState.installed.isNotEmpty() || jsState.repos.isNotEmpty()
    val stremioHasAny = stremioAddons.isNotEmpty()
    val vegaExt = scriptState.installed.count { it.ecosystem == SourceHub.Ecosystem.VEGA }
    val vegaRepos = scriptState.repos.count { it.ecosystem == SourceHub.Ecosystem.VEGA }
    val vegaEnabled = remember(scriptState) { EcosystemRegistry.isEcosystemEnabled(SourceHub.Ecosystem.VEGA) }
    val hikariExt = scriptState.installed.count { it.ecosystem == SourceHub.Ecosystem.HIKARI }
    val hikariRepos = scriptState.repos.count { it.ecosystem == SourceHub.Ecosystem.HIKARI }
    val hikariEnabled = remember(scriptState) { EcosystemRegistry.isEcosystemEnabled(SourceHub.Ecosystem.HIKARI) }
    val zangetsuExt = scriptState.installed.count { it.ecosystem == SourceHub.Ecosystem.ZANGETSU }
    val zangetsuRepos = scriptState.repos.count { it.ecosystem == SourceHub.Ecosystem.ZANGETSU }
    val zangetsuEnabled = remember(scriptState) { EcosystemRegistry.isEcosystemEnabled(SourceHub.Ecosystem.ZANGETSU) }
    val skyExt = scriptState.installed.count { it.ecosystem == SourceHub.Ecosystem.SKYSTREAM }
    val skyRepos = scriptState.repos.count { it.ecosystem == SourceHub.Ecosystem.SKYSTREAM }
    val skyEnabled = remember(scriptState) { EcosystemRegistry.isEcosystemEnabled(SourceHub.Ecosystem.SKYSTREAM) }
    val nuvioExt = scriptState.installed.count { it.ecosystem == SourceHub.Ecosystem.NUVIO }
    val nuvioRepos = scriptState.repos.count { it.ecosystem == SourceHub.Ecosystem.NUVIO }
    val nuvioEnabled = remember(scriptState) { EcosystemRegistry.isEcosystemEnabled(SourceHub.Ecosystem.NUVIO) }

    fun countLabel(items: Int, repos: Int, singular: String, plural: String, fallback: String = "Not set up"): String {
        if (items == 0 && repos == 0) return fallback
        val iText = "$items ${if (items == 1) singular else plural}"
        val rText = "$repos ${if (repos == 1) "repository" else "repositories"}"
        return "$iText · $rText"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("sources_overview"),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("sec_extensions") { OverviewSectionHeader("Extensions") }
        item("card_cloudstream") {
            val csStatus = if (extState.installed.isEmpty() && extState.repos.isEmpty()) {
                "Extensions and repositories"
            } else {
                countLabel(extState.installed.size, extState.repos.size, "extension", "extensions")
            }
            SourceOverviewCard(
                icon = Icons.Default.Movie,
                title = "CloudStream",
                subtitle = "Movies, series, anime and live TV",
                status = csStatus,
                enabled = if (csHasAny) csEnabled else null,
                onToggleEnabled = if (csHasAny) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.CLOUDSTREAM,
                            on,
                        )
                    }
                } else null,
                onClick = onOpenExtensions,
            )
        }
        item("card_javascript") {
            SourceOverviewCard(
                icon = Icons.Default.Code,
                title = "JavaScript",
                subtitle = "Mangayomi-format sources",
                status = countLabel(jsState.installed.size, jsState.repos.size, "source", "sources"),
                enabled = if (jsHasAny) jsEnabled else null,
                onToggleEnabled = if (jsHasAny) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.MANGAYOMI,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.JAVASCRIPT) },
            )
        }
        item("card_vega") {
            SourceOverviewCard(
                icon = Icons.Default.Terminal,
                title = "Vega",
                subtitle = "Vega JavaScript providers",
                status = countLabel(vegaExt, vegaRepos, "source", "sources"),
                enabled = if (vegaExt > 0 || vegaRepos > 0) vegaEnabled else null,
                onToggleEnabled = if (vegaExt > 0 || vegaRepos > 0) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.VEGA,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.VEGA) },
            )
        }
        item("card_hikari") {
            SourceOverviewCard(
                icon = Icons.Default.Extension,
                title = "Hikari",
                subtitle = "Hikari .hiki extensions",
                status = countLabel(hikariExt, hikariRepos, "extension", "extensions"),
                enabled = if (hikariExt > 0 || hikariRepos > 0) hikariEnabled else null,
                onToggleEnabled = if (hikariExt > 0 || hikariRepos > 0) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.HIKARI,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.HIKARI) },
            )
        }
        item("card_zangetsu") {
            SourceOverviewCard(
                icon = Icons.Default.Extension,
                title = "Zangetsu",
                subtitle = "Zangetsu JavaScript providers",
                status = countLabel(zangetsuExt, zangetsuRepos, "source", "sources"),
                enabled = if (zangetsuExt > 0 || zangetsuRepos > 0) zangetsuEnabled else null,
                onToggleEnabled = if (zangetsuExt > 0 || zangetsuRepos > 0) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.ZANGETSU,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.ZANGETSU) },
            )
        }

        item("sec_addons") {
            Spacer(Modifier.height(6.dp))
            OverviewSectionHeader("Add-ons and scripts")
        }
        item("card_stremio") {
            val stStatus = if (stremioAddons.isEmpty()) "Not set up" else "${stremioAddons.size} add-on${if (stremioAddons.size == 1) "" else "s"}"
            SourceOverviewCard(
                icon = Icons.Default.Hub,
                title = "Stremio",
                subtitle = "Catalogs and streams",
                status = stStatus,
                enabled = if (stremioHasAny) stremioEnabled else null,
                onToggleEnabled = if (stremioHasAny) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.STREMIO,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.STREMIO) },
            )
        }
        item("card_skystream") {
            SourceOverviewCard(
                icon = Icons.Default.CloudQueue,
                title = "SkyStream",
                subtitle = "SkyStream provider repositories",
                status = countLabel(skyExt, skyRepos, "source", "sources"),
                enabled = if (skyExt > 0 || skyRepos > 0) skyEnabled else null,
                onToggleEnabled = if (skyExt > 0 || skyRepos > 0) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.SKYSTREAM,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.SKYSTREAM) },
            )
        }
        item("card_nuvio") {
            SourceOverviewCard(
                icon = Icons.Default.AutoAwesome,
                title = "Nuvio",
                subtitle = "Nuvio stream scrapers",
                status = countLabel(nuvioExt, nuvioRepos, "source", "sources"),
                enabled = if (nuvioExt > 0 || nuvioRepos > 0) nuvioEnabled else null,
                onToggleEnabled = if (nuvioExt > 0 || nuvioRepos > 0) { on ->
                    scope.launch {
                        com.shintopc.cinova.sources.directory.MySourcesStore.setEcosystemEnabled(
                            context.applicationContext,
                            com.shintopc.cinova.sources.directory.SourceEcosystem.NUVIO,
                            on,
                        )
                    }
                } else null,
                onClick = { onSelect(SourceDetailPage.NUVIO) },
            )
        }
        item("card_script_repos") {
            SourceOverviewCard(
                icon = Icons.Default.Terminal,
                title = "Script repos",
                subtitle = "Vega, Nuvio & SkyStream repositories",
                status = countLabel(scriptState.installed.size, scriptState.repos.size, "source", "sources"),
                warningPill = if (scriptProblems.isNotEmpty()) "${scriptProblems.size} not loaded" else null,
                onClick = { onSelect(SourceDetailPage.SCRIPT_REPOS) },
            )
        }

        item("sec_media") {
            Spacer(Modifier.height(6.dp))
            OverviewSectionHeader("Your media")
        }
        item("card_home_servers") {
            val hsStatus = if (homeServers.isEmpty()) "Not set up" else "${homeServers.size} server${if (homeServers.size == 1) "" else "s"}"
            SourceOverviewCard(
                icon = Icons.Default.Folder,
                title = "Home servers",
                subtitle = "Jellyfin, Emby, Plex, DLNA, WebDAV, SMB",
                status = hsStatus,
                onClick = { onSelect(SourceDetailPage.SERVERS) },
            )
        }
        item("card_directory") {
            SourceOverviewCard(
                icon = Icons.Default.Search,
                title = "Source Directory",
                subtitle = "Browse & add CloudStream, Stremio, Aniyomi, Mihon, SkyStream & Nuvio",
                status = "Universal repository catalog",
                onClick = onOpenAddSource,
            )
        }
    }
}

@Composable
private fun OverviewSectionHeader(title: String) {
    Text(
        text = title,
        color = TextPrimary,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun SourceOverviewCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    status: String,
    warningPill: String? = null,
    enabled: Boolean? = null,
    onToggleEnabled: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassFill,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("source_card_${title.lowercase().replace(' ', '_')}"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BrandGold.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = BrandGold, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(status, color = TextTertiary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (warningPill != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = BrandGold.copy(alpha = 0.18f),
                        ) {
                            Text(
                                text = warningPill,
                                color = BrandGold,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            if (enabled != null && onToggleEnabled != null) {
                androidx.compose.material3.Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("source_toggle_${title.lowercase().replace(' ', '_')}"),
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = TextTertiary,
            )
        }
    }
}

// region shared bits

/**
 * Detail page for extension ecosystems without a native runtime adapter yet, explaining compatible
 * formats and linking to Source Directory and CloudStream.
 */
@Composable
private fun ExternalExtensionInfoTab(
    name: String,
    summary: String,
    formatNote: String,
    onOpenAddSource: () -> Unit,
    onOpenExtensions: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("hub_${name.lowercase()}"),
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 48.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("info") {
            Surface(shape = RoundedCornerShape(20.dp), color = GlassFill, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$name extensions", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(summary, color = TextSecondary, fontSize = 13.sp)
                    Text(formatNote, color = TextTertiary, fontSize = 12.sp)
                }
            }
        }
        item("actions") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenAddSource,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                    modifier = Modifier.weight(1f).testTag("hub_${name.lowercase()}_directory"),
                ) { Text("Source Directory", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                Button(
                    onClick = onOpenExtensions,
                    colors = ButtonDefaults.buttonColors(containerColor = GlassFill, contentColor = TextPrimary),
                    modifier = Modifier.weight(1f).testTag("hub_${name.lowercase()}_cloudstream"),
                ) { Text("CloudStream", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
internal fun HubCard(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    badge: String? = null,
    warning: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    Surface(shape = RoundedCornerShape(18.dp), color = GlassFill, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(shape = RoundedCornerShape(8.dp), color = SpotifyGreen.copy(alpha = 0.16f)) {
                            Text(badge, color = SpotifyGreen, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = TextTertiary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (warning != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(Icons.Default.Warning, null, tint = com.shintopc.cinova.ui.theme.WarnTone, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(warning, color = com.shintopc.cinova.ui.theme.WarnTone, fontSize = 11.sp, maxLines = 3)
                }
            }
            trailing()
        }
    }
}

@Composable
internal fun SectionTitle(
    text: String,
    hint: String? = null,
    action: Pair<String, () -> Unit>? = null,
    secondaryAction: Pair<String, () -> Unit>? = null,
) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (hint != null) Text(hint, color = TextTertiary, fontSize = 11.sp)
        }
        if (action != null) TextButton(onClick = action.second) { Text(action.first, color = SpotifyGreen) }
        if (secondaryAction != null) TextButton(onClick = secondaryAction.second) { Text(secondaryAction.first, color = SpotifyGreen) }
    }
}

@Composable
internal fun UrlDialog(title: String, hint: String, examples: String?, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    TsukiDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(hint) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("hub_url_field"))
                if (examples != null) Text(examples, color = TextTertiary, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { if (text.isNotBlank()) onSubmit(text.trim()) }, enabled = text.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun LazyListScope.note(key: String, text: String) = item(key) {
    Text(text, color = TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
}

private fun afterChange() = OnlineRepository.clearCaches()

// endregion

// region Stremio

@Composable
private fun StremioTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val addons by StremioAddons.addons.collectAsState()
    var busy by remember { mutableStateOf(false) }
    suspend fun addAddon(url: String): Boolean {
        busy = true
        val r = StremioAddons.add(context, url)
        r.onSuccess { AppMessages.success(context, "${it.name} added"); afterChange() }
            .onFailure { AppMessages.error(context, OnlineErrors.friendly(it), "Retry") { scope.launch { addAddon(url) } } }
        busy = false
        return r.isSuccess
    }
    fun addUrl(url: String) { scope.launch { addAddon(url) } }
    fun addAllAddons(urls: List<String>) {
        if (urls.isEmpty()) return
        scope.launch {
            busy = true
            var added = 0
            for (batch in urls.chunked(10)) {
                val results = coroutineScope {
                    batch.map { u ->
                        async(Dispatchers.IO) { StremioAddons.add(context, u).isSuccess }
                    }.awaitAll()
                }
                added += results.count { it }
            }
            afterChange()
            busy = false
            AppMessages.success(context, "Added $added of ${urls.size} add-ons")
        }
    }
    // SRC-HUB-1: add-ons have no repositories, so two parts: what you added, and where to get more.
    var picked by rememberSaveable { mutableStateOf<HubPart?>(null) }
    val part = picked ?: if (addons.isNotEmpty()) HubPart.INSTALLED else HubPart.BROWSE
    Column(Modifier.fillMaxSize()) {
        HubPartRow(part, mapOf(HubPart.INSTALLED to addons.size), parts = listOf(HubPart.INSTALLED, HubPart.BROWSE)) { picked = it }
        if (busy) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize().testTag("hub_stremio"), state = com.shintopc.cinova.ui.components.ScrollMemory.list("hub_stremio" + part.tag), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (part == HubPart.INSTALLED) {
                item("head") {
                    SectionTitle(
                        "Your add-ons",
                        "${addons.size} added",
                        action = "Browse add-ons" to { picked = HubPart.BROWSE },
                    )
                }
                if (addons.isEmpty()) item("none") { HubEmpty("No add-ons yet.", "Get add-ons" to { picked = HubPart.BROWSE }) }
                items(addons, key = { it.manifestUrl }) { a ->
                    val res = a.resources.joinToString(" · ") { it.name }
                    HubCard(a.name, "v${a.version} · ${a.types.joinToString()} · $res", badge = if (a.catalogs.isNotEmpty()) "${a.catalogs.size} catalogs" else null) {
                        IconButton(onClick = { scope.launch { withContext(Dispatchers.IO) { StremioAddons.remove(context, a.manifestUrl) }; afterChange() } }) { Icon(Icons.Default.Delete, "Remove", tint = TextSecondary) }
                    }
                }
            } else {
                item("about") {
                    Text("Stremio add-ons give catalogs (movies, series, channels, sports, anime) and streams. Pick one from Discover or paste any add-on's manifest link. HTTP streams and subtitles are supported; torrent-only streams are skipped.",
                        color = TextSecondary, fontSize = 13.sp)
                }
                item("add") { AddLinkField("Add a Stremio add-on", "https://…/manifest.json", "stremio:// links work too.", "hub_stremio_add") { addAddon(it) } }
                if (addons.none { it.manifestUrl == StremioAddons.CINEMETA }) item("cinemeta") {
                    HubCard("Cinemeta", "Official Stremio catalog of movies and series (metadata only). Good base for other stream add-ons.", badge = "Suggested") {
                        TextButton(onClick = { addUrl(StremioAddons.CINEMETA) }) { Text("Add", color = SpotifyGreen) }
                    }
                }
                item("market") {
                    val have = addons.map { it.manifestUrl }.toSet()
                    AddonMarket(isAdded = { StremioAddons.normalize(it) in have }, startExpanded = true, onAdd = { addUrl(it) }, onAddAll = { addAllAddons(it) })
                }
                item("guide") { com.shintopc.cinova.ui.screens.settings.GuideCard(com.shintopc.cinova.ui.screens.settings.SetupGuides.stremio) }
            }
        }
    }
}

// endregion

// region JavaScript

@Composable
private fun JsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by JsSources.state.collectAsState()
    val adult by OnlineSettings.adult.collectAsState()
    var available by remember { mutableStateOf<List<JsSources.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<Int?>(null) }
    suspend fun refresh() { loading = true; available = runCatching { JsSources.available(context) }.getOrDefault(available); loading = false }
    LaunchedEffect(state.repos.size) { if (state.repos.isNotEmpty()) refresh() }
    suspend fun addRepo(url: String): Boolean {
        loading = true
        val r = JsSources.addRepo(context, url)
        r.onSuccess { AppMessages.success(context, "Repository added · $it sources"); refresh() }
            .onFailure { AppMessages.error(context, OnlineErrors.friendly(it), "Retry") { scope.launch { addRepo(url) } } }
        loading = false
        return r.isSuccess
    }
    fun addRepoUrl(url: String) { scope.launch { addRepo(url) } }
    fun addAllJsRepos(urls: List<String>) {
        if (urls.isEmpty()) return
        scope.launch {
            loading = true
            var added = 0
            for (u in urls) {
                JsSources.addRepo(context, u).onSuccess { added++ }
            }
            refresh()
            loading = false
            AppMessages.success(context, "Added $added of ${urls.size} repositories")
        }
    }
    fun installAllJsSources(list: List<JsSources.Entry>) {
        if (list.isEmpty()) return
        scope.launch {
            loading = true
            var count = 0
            for (e in list) {
                JsSources.install(context, e).onSuccess { count++ }
            }
            afterChange()
            loading = false
            AppMessages.success(context, "Installed $count of ${list.size} sources")
        }
    }
    val installedIds = state.installed.associateBy { it.id }
    val shown = available.filter { it.isJs && (adult || !it.nsfw) && (query.isBlank() || it.name.contains(query, true) || it.lang.equals(query, true)) }.sortedBy { it.name.lowercase() }
    // SRC-HUB-1: Installed / Browse / Repositories.
    var picked by rememberSaveable { mutableStateOf<HubPart?>(null) }
    val part = picked ?: HubParts.default(state.installed.size, state.repos.size)

    Column(Modifier.fillMaxSize()) {
        HubPartRow(part, mapOf(HubPart.INSTALLED to state.installed.size, HubPart.BROWSE to available.count { it.isJs }.takeIf { state.repos.isNotEmpty() }, HubPart.REPOS to state.repos.size)) { picked = it }
        if (loading) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize().testTag("hub_js"), state = com.shintopc.cinova.ui.components.ScrollMemory.list("hub_js" + part.tag), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (part) {
                HubPart.INSTALLED -> {
                    item("inst") { SectionTitle("Installed", "${state.installed.size} sources") }
                    if (state.installed.isEmpty()) item("noinst") {
                        HubEmpty("Nothing installed yet.", if (state.repos.isEmpty()) "Add a repository" to { picked = HubPart.REPOS } else "Browse sources" to { picked = HubPart.BROWSE })
                    }
                    items(state.installed, key = { "i" + it.id }) { e ->
                        HubCard(e.name, "${e.kindLabel} · ${e.lang.uppercase()} · v${e.version}") {
                            IconButton(onClick = { scope.launch { withContext(Dispatchers.IO) { JsSources.uninstall(context, e.id) }; afterChange() } }) { Icon(Icons.Default.Delete, "Uninstall", tint = TextSecondary) }
                        }
                    }
                }
                HubPart.BROWSE -> {
                    if (state.repos.isEmpty()) item("nobrowse") { HubEmpty("Add a repository first; its sources are listed here.", "Add a repository" to { picked = HubPart.REPOS }) }
                    else {
                        val filteredShown = if (selectedType == null) shown else shown.filter { it.itemType == selectedType }
                        item("avail") {
                            val pending = filteredShown.filter { e ->
                                val have = installedIds[e.id]
                                have == null || have.version != e.version
                            }
                            val typeLabel = when (selectedType) {
                                1 -> "Anime / Video"
                                0 -> "Manga"
                                else -> "all"
                            }
                            SectionTitle(
                                "Available",
                                "${filteredShown.size} JavaScript sources",
                                action = if (pending.isNotEmpty() && !loading) ("Install $typeLabel (${pending.size})" to { installAllJsSources(pending) }) else null,
                                secondaryAction = "Refresh" to { scope.launch { refresh() } },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                androidx.compose.material3.FilterChip(
                                    selected = selectedType == null,
                                    onClick = { selectedType = null },
                                    label = { Text("All (${shown.size})") },
                                )
                                androidx.compose.material3.FilterChip(
                                    selected = selectedType == 1,
                                    onClick = { selectedType = if (selectedType == 1) null else 1 },
                                    label = { Text("Anime / Video") },
                                )
                                androidx.compose.material3.FilterChip(
                                    selected = selectedType == 0,
                                    onClick = { selectedType = if (selectedType == 0) null else 0 },
                                    label = { Text("Manga") },
                                )
                            }
                            OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
                                placeholder = { Text("Filter by name or language") }, modifier = Modifier.fillMaxWidth())
                        }
                        if (filteredShown.isEmpty() && !loading) note("noavail", if (query.isBlank()) "Your repositories list no JavaScript sources yet." else "Nothing matches \"$query\".")
                        items(filteredShown.take(400), key = { "a" + it.id }) { e ->
                            val have = installedIds[e.id]
                            val upd = have != null && have.version != e.version
                            HubCard(e.name, "${e.kindLabel} · ${e.lang.uppercase()} · v${e.version}" + if (e.nsfw) " · 18+" else "", badge = if (have != null && !upd) "Installed" else null) {
                                if (have == null || upd) IconButton(onClick = {
                                    scope.launch {
                                        JsSources.install(context, e)
                                            .onSuccess { AppMessages.success(context, "${e.name} installed"); afterChange() }
                                            .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                                    }
                                }) { Icon(if (upd) Icons.Default.Refresh else Icons.Default.Download, if (upd) "Update" else "Install", tint = SpotifyGreen) }
                            }
                        }
                    }
                }
                HubPart.REPOS -> {
                    item("about") {
                        Text("JavaScript sources in the Mangayomi format run in a sandboxed QuickJS engine (no file or app access). Manga sources show in the Manga section; anime and video sources in Videos → Online.",
                            color = TextSecondary, fontSize = 13.sp)
                    }
                    item("add") {
                        AddLinkField("Add a JavaScript repository", "https://…/index.json", "Mangayomi-format repositories. Only JavaScript sources are used.", "hub_js_add") { addRepo(it) }
                    }
                    item("repos") { SectionTitle("Your repositories", "${state.repos.size} added") }
                    if (state.repos.isEmpty()) note("norepo", "No repositories yet. Paste a link above, or pick one from Discover below.")
                    items(state.repos, key = { "r$it" }) { r ->
                        HubCard(r.substringAfter("://").substringBefore("/"), r) {
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { JsSources.removeRepo(context, r) } }) { Icon(Icons.Default.Delete, "Remove", tint = TextSecondary) }
                        }
                    }
                    item("market") {
                        val have = state.repos.toSet()
                        RepoMarket(
                            kind = com.shintopc.cinova.sources.SourceMarket.Kind.MANGAYOMI, label = "Mangayomi",
                            isAdded = { runCatching { JsSources.normalizeRepo(it) in have }.getOrDefault(false) },
                            startExpanded = true,
                            onAdd = { addRepoUrl(it) },
                            onAddAll = { addAllJsRepos(it) },
                        )
                    }
                    item("guide") { com.shintopc.cinova.ui.screens.settings.GuideCard(com.shintopc.cinova.ui.screens.settings.SetupGuides.javascript) }
                }
            }
        }
    }
}

// endregion

// region Home servers

@Composable
private fun ServersTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val servers by HomeServers.servers.collectAsState()
    var form by remember { mutableStateOf<HomeServers.Kind?>(null) }
    var found by remember { mutableStateOf<List<DlnaTree.Companion.Found>?>(null) }
    var scanning by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        if (scanning) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize().testTag("hub_servers"), state = com.shintopc.cinova.ui.components.ScrollMemory.list("hub_servers"), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("about") {
                Text("Play your own media from Jellyfin, Emby, Plex, DLNA/UPnP, WebDAV or SMB shares. CINOVA talks to your server directly; passwords and tokens are encrypted with the Android Keystore.",
                    color = TextSecondary, fontSize = 13.sp)
            }
            item("guide") { com.shintopc.cinova.ui.screens.settings.GuideCard(com.shintopc.cinova.ui.screens.settings.SetupGuides.servers) }
            item("add") {
                SectionTitle("Add a server")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(HomeServers.Kind.JELLYFIN, HomeServers.Kind.EMBY, HomeServers.Kind.PLEX).forEach { k ->
                        Button(onClick = { form = k }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GlassFill, contentColor = TextPrimary)) { Text(k.label, maxLines = 1, fontSize = 13.sp) }
                    }
                }
                Spacer(Modifier.size(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = {
                        scope.launch {
                            scanning = true
                            found = runCatching { DlnaTree.discover(context) }.getOrElse { AppMessages.error(context, OnlineErrors.friendly(it)); null }
                            scanning = false
                        }
                    }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = GlassFill, contentColor = TextPrimary)) { Text("DLNA", maxLines = 1, fontSize = 13.sp) }
                    listOf(HomeServers.Kind.WEBDAV, HomeServers.Kind.SMB).forEach { k ->
                        Button(onClick = { form = k }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GlassFill, contentColor = TextPrimary)) { Text(k.label, maxLines = 1, fontSize = 13.sp) }
                    }
                }
            }
            item("saved") { SectionTitle("Your servers", "${servers.size} saved") }
            if (servers.isEmpty()) note("none", "No servers yet.")
            items(servers, key = { it.id }) { s ->
                HubCard(s.name, s.url, badge = s.kind.label) {
                    IconButton(onClick = { scope.launch { withContext(Dispatchers.IO) { HomeServers.remove(context, s.id) }; afterChange() } }) { Icon(Icons.Default.Delete, "Remove", tint = TextSecondary) }
                }
            }
            note("tls", "Servers with self-signed HTTPS certificates aren't supported yet; use plain HTTP on your home network or a real certificate.")
        }
    }
    form?.let { k -> ServerForm(k, onDismiss = { form = null }) { form = null; afterChange() } }
    found?.let { list ->
        TsukiDialog(
            onDismissRequest = { found = null },
            title = { Text("DLNA servers nearby") },
            text = {
                if (list.isEmpty()) Text("Nothing answered. Make sure you're on the same Wi-Fi and the server has DLNA turned on.")
                else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEach { f ->
                        TextButton(onClick = {
                            found = null
                            scope.launch {
                                HomeServers.add(context, HomeServers.Kind.DLNA, f.name, f.location, "", "")
                                    .onSuccess { AppMessages.success(context, "${it.name} added"); afterChange() }
                                    .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text(f.name, color = TextPrimary, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { found = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun ServerForm(kind: HomeServers.Kind, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(if (kind == HomeServers.Kind.SMB) "smb://" else "") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var plexCode by remember { mutableStateOf<String?>(null) }
    val needsUser = kind != HomeServers.Kind.PLEX

    // ER-19 (run 43985787392, both phones): this dialog stays open on failure, so a bottom message sat
    // behind it and the keyboard: the reason was never seen and its Retry could not be tapped. The
    // reason now shows inside the form and the confirm button becomes Retry.
    var error by remember { mutableStateOf<String?>(null) }

    fun save(secret: String): kotlinx.coroutines.Job = scope.launch {
        busy = true
        error = null
        HomeServers.add(context, kind, name, url, user, secret)
            .onSuccess { AppMessages.success(context, "${it.name} connected"); onSaved() }
            .onFailure { error = OnlineErrors.friendly(it) }
        busy = false
    }

    TsukiDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Add ${kind.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text(if (kind == HomeServers.Kind.SMB) "smb://host/share/folder" else "Server address") },
                    placeholder = { Text(when (kind) { HomeServers.Kind.PLEX -> "http://192.168.1.10:32400"; HomeServers.Kind.WEBDAV -> "https://cloud.example/remote.php/dav/files/me"; else -> "http://192.168.1.10:8096" }) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth().testTag("server_url"))
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name (optional)") }, modifier = Modifier.fillMaxWidth())
                if (needsUser) {
                    OutlinedTextField(user, { user = it }, singleLine = true, label = { Text("User name") }, modifier = Modifier.fillMaxWidth().testTag("server_user"))
                    OutlinedTextField(pass, { pass = it }, singleLine = true, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().testTag("server_pass"))
                } else {
                    Text(plexCode?.let { "Waiting for you to approve code $it in the browser…" } ?: "Sign in with your Plex account in the browser. CINOVA only stores the token Plex gives back.",
                        color = TextSecondary, fontSize = 13.sp)
                }
                error?.let { e ->
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().testTag("server_error")
                        .semantics(mergeDescendants = true) { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) {
                        Icon(Icons.Default.Warning, null, tint = com.shintopc.cinova.ui.theme.WarnTone, modifier = Modifier.padding(top = 2.dp).size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(e, color = com.shintopc.cinova.ui.theme.WarnTone, fontSize = 13.sp)
                    }
                }
                if (busy) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && url.isNotBlank(), modifier = Modifier.testTag("server_connect"), onClick = {
                if (kind != HomeServers.Kind.PLEX) save(pass)
                else scope.launch {
                    busy = true
                    runCatching {
                        val pin = PlexClient.createPin(context)
                        plexCode = pin.code
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pin.authUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        PlexClient.awaitToken(context, pin)
                    }.onSuccess { token -> busy = false; save(token) }
                        .onFailure { busy = false; plexCode = null; error = OnlineErrors.friendly(it) }
                }
            }) { Text(if (error != null) "Retry" else if (kind == HomeServers.Kind.PLEX) "Sign in with Plex" else "Connect") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } },
    )
}

// endregion
