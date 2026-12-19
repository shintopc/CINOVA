/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import com.shintopc.cinova.ui.theme.legibleOnTheme
import com.shintopc.cinova.ui.theme.pageBackground
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.network.NetworkSettings
import com.shintopc.cinova.online.anime.AniList
import com.shintopc.cinova.online.anime.MyAnimeList
import com.shintopc.cinova.security.Privacy
import com.shintopc.cinova.tracking.Kitsu
import com.shintopc.cinova.tracking.Trakt
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.components.YumeiroMark
import com.shintopc.cinova.ui.screens.extras.PermissionCenter
import com.shintopc.cinova.ui.screens.settings.SettingsCatalog.Category
import com.shintopc.cinova.ui.theme.BrandAmber
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.DarkSurfaceVariant
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import com.shintopc.cinova.update.ui.UpdateSettingsCard

/**
 * Settings home: a search box, a quick health strip and five groups of categories. Each category
 * opens its own focused page (inside this screen) or an existing full screen via [onOpenPage].
 */
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    onRescanClick: () -> Unit,
    onNavigateToEqualizer: () -> Unit = {},
    modifier: Modifier = Modifier,
    onClearWatchHistory: () -> Unit = {},
    onClearListeningHistory: () -> Unit = {},
    onOpenPage: (String) -> Unit = {},
) {
    // A category requested from elsewhere (setup guide → Network / Notifications) opens directly.
    var openName by rememberSaveable { mutableStateOf<String?>(SettingsLaunch.take()) }
    val launchRequest by SettingsLaunch.pending.collectAsState()
    LaunchedEffect(launchRequest) { launchRequest?.let { openName = it; SettingsLaunch.consume(it) } }
    var showGuide by rememberSaveable { mutableStateOf(false) }
    val open = SettingsCatalog.fromName(openName)

    fun go(c: Category) {
        when (val r = c.route) {
            null -> openName = c.name
            "guide" -> showGuide = true
            "setup" -> com.shintopc.cinova.ui.screens.extras.SetupGuide.show()
            else -> onOpenPage(r)
        }
    }

    val reducedSettingsMotion = com.shintopc.cinova.ui.components.reducedMotion()
    Box(modifier.fillMaxSize().testTag("settings_screen_root")) {
        AnimatedContent(
            targetState = open,
            // OWN-14: a category opens and closes like every other page (the NavHost push and its mirror).
            transitionSpec = { com.shintopc.cinova.ui.components.PageMotion.pushOrPop(this, forward = targetState != null, reduced = reducedSettingsMotion).using(null) },
            label = "settings_page",
        ) { page ->
            // NAV-2 (owner report): both pages were see-through, so while a category slid in the Settings home
            // (only dimmed to 55 %, not hidden) showed under it. Each page now draws its own opaque background,
            // like every NavHost destination (OpaquePage).
            Box(Modifier.fillMaxSize().pageBackground().testTag(if (page == null) "settings_layer_home" else "settings_layer_page")) {
                if (page == null) SettingsHome(onBack = onBackClick, onOpen = ::go, onOpenPage = onOpenPage)
                else CategoryPage(
                    page, onBack = { openName = null },
                    onRescanClick = onRescanClick, onNavigateToEqualizer = onNavigateToEqualizer,
                    onClearWatchHistory = onClearWatchHistory, onClearListeningHistory = onClearListeningHistory,
                    onOpenPage = onOpenPage, onOpenCategory = ::go,
                )
            }
        }
        if (showGuide) UserGuideScreen(onBack = { showGuide = false })
    }
}

// region look of each category

internal data class CategoryLook(val icon: ImageVector, val tint: Color)

private val Rose = Color(0xFFFF8FA3)
private val Violet = Color(0xFFB59CFF)
private val Sky = Color(0xFF8EC5FF)
private val Teal = Color(0xFF6FD6C2)
private val Mint = Color(0xFF9BE59B)
private val YtRed = Color(0xFFFF4E45)

internal fun Category.look(): CategoryLook = when (this) {
    Category.APPEARANCE -> CategoryLook(Icons.Default.Palette, Rose)
    Category.NAVIGATION -> CategoryLook(Icons.Default.ViewWeek, Sky)
    Category.PROFILES -> CategoryLook(Icons.Default.Groups, Violet)
    Category.STATS -> CategoryLook(Icons.Default.Insights, Teal)
    Category.PLAYER -> CategoryLook(Icons.Default.PlayCircle, BrandGold)
    Category.VIDEO_QUALITY -> CategoryLook(Icons.Default.Videocam, BrandCoral)
    Category.SUBTITLES -> CategoryLook(Icons.Default.ClosedCaption, Sky)
    Category.DOWNLOADS -> CategoryLook(Icons.Default.Download, Teal)
    Category.ADD_SOURCE -> CategoryLook(Icons.Default.AddCircleOutline, BrandGold)
    Category.MY_SOURCES -> CategoryLook(Icons.Default.Extension, Mint)
    Category.SOURCES -> CategoryLook(Icons.Default.Extension, Violet)
    Category.SOURCE_STATUS -> CategoryLook(Icons.Default.MonitorHeart, Mint)
    Category.TRACKING -> CategoryLook(Icons.Default.SyncAlt, Sky)
    Category.WEBSITES -> CategoryLook(Icons.Default.Public, Teal)
    Category.TOGETHER -> CategoryLook(Icons.Default.Groups, Rose)
    Category.BACKGROUND -> CategoryLook(Icons.Default.BatteryChargingFull, Mint)
    Category.NETWORK -> CategoryLook(Icons.Default.Dns, Sky)
    Category.WEB_SERVER -> CategoryLook(Icons.Default.Public, BrandGold)
    Category.PRIVACY -> CategoryLook(Icons.Default.Shield, Violet)
    Category.BACKUP -> CategoryLook(Icons.Default.Restore, Teal)
    Category.UPDATES -> CategoryLook(Icons.Default.SystemUpdate, BrandAmber)
    Category.SETUP -> CategoryLook(Icons.Filled.Explore, BrandGold)
    Category.GUIDE -> CategoryLook(Icons.AutoMirrored.Filled.MenuBook, BrandGold)
    Category.CRASHES -> CategoryLook(Icons.Default.BugReport, BrandCoral)
    Category.ABOUT -> CategoryLook(androidx.compose.material.icons.Icons.Outlined.AutoAwesome, BrandCoral)
}

/** Watermark label for a category banner (empty in English-only UI). */
internal fun Category.kana(): String = ""

/** Live status shown as a chip on a category row (null = no chip). */
private data class Status(val text: String, val ok: Boolean?)

@Composable
private fun rememberStatuses(): Map<Category, Status> {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    remember(context) { NetworkSettings.init(context); 0 }
    val dns by NetworkSettings.dns.collectAsState()
    val webState by com.shintopc.cinova.web.WebServerManager.state.collectAsState()
    val lock by Privacy.lockEnabled.collectAsState()
    val incognito by Privacy.incognito.collectAsState()
    return remember(tick, dns, webState, lock, incognito) {
        val battery = PermissionCenter.batteryUnrestricted(context)
        val linked = listOf(AniList.signedIn, MyAnimeList.signedIn, Kitsu.signedIn, Trakt.signedIn).count { it }
        buildMap {
            put(Category.BACKGROUND, if (battery) Status("Unrestricted", true) else Status("Optimised", false))
            put(Category.NETWORK, Status(if (dns.usesAlternative) dns.provider.label else if (dns.auto) "Auto" else "System", if (dns.auto || dns.usesAlternative) true else null))
            if (webState.running) put(Category.WEB_SERVER, Status(":${webState.port}", true))
            if (linked > 0) put(Category.TRACKING, Status("$linked linked", true))
            listOfNotNull(if (lock) "Locked" else null, if (incognito) "Incognito" else null).takeIf { it.isNotEmpty() }
                ?.let { put(Category.PRIVACY, Status(it.joinToString(" · "), true)) }
        }
    }
}

// endregion

// region home

@Composable
private fun SettingsHome(onBack: () -> Unit, onOpen: (Category) -> Unit, onOpenPage: (String) -> Unit = {}) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val devModeEnabled by com.shintopc.cinova.developer.DeveloperMode.enabled.collectAsState()
    LaunchedEffect(Unit) { com.shintopc.cinova.developer.DeveloperMode.init(context) }
    var query by rememberSaveable { mutableStateOf("") }
    val statuses = rememberStatuses()
    val results = remember(query) { SettingsCatalog.search(query) }

    Column(Modifier.fillMaxSize()) {
        SubPageHeader(title = "Settings", onBack = onBack, subtitle = "CINOVA ${BuildConfig.VERSION_NAME}", handleBack = false, modifier = Modifier.testTag("settings_back_button")) {
            IconButton(onClick = { onOpen(Category.GUIDE) }, modifier = Modifier.testTag("open_user_guide")) {
                Icon(Icons.AutoMirrored.Filled.MenuBook, "User guide", tint = BrandGold)
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().testTag("settings_home"), state = com.shintopc.cinova.ui.components.ScrollMemory.list("settings_home"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("hero") { SettingsHero(query = query, onQuery = { query = it }) }

            if (query.isNotBlank()) {
                item("results") {
                    if (results.isEmpty()) Text("No settings match “$query”. Try a shorter word.", color = TextTertiary, fontSize = 13.sp, modifier = Modifier.padding(8.dp).testTag("settings_no_results"))
                    else GlassGroup(Modifier.testTag("settings_results")) { CategoryList(results, statuses, onOpen) }
                }
                return@LazyColumn
            }

            item("health") { HealthStrip(statuses, onOpen) }

            SettingsCatalog.byGroup().forEach { (group, cats) ->
                item("g_${group.name}") {
                    Column {
                        GroupLabel(group.label)
                        GlassGroup(Modifier.testTag("settings_group_${group.name.lowercase()}")) { CategoryList(cats, statuses, onOpen) }
                    }
                }
            }
            if (devModeEnabled) {
                item("developer_options_entry") {
                    Column {
                        GroupLabel("Developer")
                        GlassGroup(Modifier.testTag("settings_group_developer")) {
                            CategoryRow(
                                icon = Icons.Default.BugReport,
                                tint = BrandGold,
                                title = "Developer Options",
                                summary = "Extension setup, built-in repos & diagnostics",
                                testTag = "settings_cat_developer_options",
                                status = "ACTIVE",
                                statusOk = true,
                            ) { onOpenPage("developer_options") }
                        }
                    }
                }
            }
            item("made_in") { MadeByDeveloper(Modifier.fillMaxWidth().padding(top = 8.dp)) }
        }
    }
}

/**
 * Top of Settings: the 設定 overline, a short promise and the search field, always visible (a
 * hidden search toggle was easy to miss).
 */
@Composable
private fun SettingsHero(query: String, onQuery: (String) -> Unit) {
    val p = com.shintopc.cinova.ui.theme.LocalMtPalette.current
    val shape = com.shintopc.cinova.ui.theme.Yume.shapeLg
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(p.accent.copy(alpha = if (p.isDark) 0.16f else 0.12f), BrandGold.copy(alpha = 0.06f), Color.Transparent)))
            .border(1.dp, com.shintopc.cinova.ui.components.rememberMoonHairline(), shape)
            .padding(16.dp).testTag("settings_hero_home"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            YumeiroMark()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(com.shintopc.cinova.ui.components.kanaOverline("設定", "Settings"), style = com.shintopc.cinova.ui.theme.OverlineStyle, maxLines = 1)
                Text("Make CINOVA yours", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        com.shintopc.cinova.ui.components.YuSearchField(query = query, onQuery = onQuery, placeholder = "Search settings", tag = "settings_search")
    }
}

@Composable
private fun CategoryList(cats: List<Category>, statuses: Map<Category, Status>, onOpen: (Category) -> Unit) {
    cats.forEachIndexed { i, c ->
        if (i > 0) RowDivider()
        val look = c.look()
        val s = statuses[c]
        CategoryRow(look.icon, look.tint.legibleOnTheme(), c.title, c.summary, "settings_cat_${c.name.lowercase()}", s?.text, s?.ok) { onOpen(c) }
    }
}

/** Three tiles that answer "is anything wrong?" at a glance: notifications, battery, network. */
@Composable
private fun HealthStrip(statuses: Map<Category, Status>, onOpen: (Category) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Category.BACKGROUND, Category.NETWORK).forEach { c ->
            val s = statuses[c]
            val look = c.look()
            val warn = s?.ok == false
            val warnColor = com.shintopc.cinova.ui.theme.WarnTone
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(Brush.verticalGradient(listOf(look.tint.copy(alpha = if (warn) 0.10f else 0.16f), GlassFill)))
                    .border(1.dp, if (warn) warnColor.copy(alpha = 0.55f) else BrandGold.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                    .clickable { onOpen(c) }.padding(12.dp).testTag("settings_health_${c.name.lowercase()}"),
            ) {
                Icon(look.icon, null, tint = if (warn) warnColor else look.tint.legibleOnTheme(), modifier = Modifier.size(20.dp))
                Spacer(Modifier.height(6.dp))
                Text(when (c) { Category.BACKGROUND -> "Battery"; else -> c.title }, color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                Text(s?.text ?: "—", color = if (warn) warnColor else TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

// endregion

// region category pages

@Composable
private fun CategoryPage(
    c: Category, onBack: () -> Unit,
    onRescanClick: () -> Unit, onNavigateToEqualizer: () -> Unit,
    onClearWatchHistory: () -> Unit, onClearListeningHistory: () -> Unit,
    onOpenPage: (String) -> Unit, onOpenCategory: (Category) -> Unit,
) {
    val look = c.look()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().testTag("settings_page_${c.name.lowercase()}")) {
        SubPageHeader(title = c.title, onBack = onBack, subtitle = c.group.label)
        LazyColumn(
            Modifier.fillMaxSize(), state = com.shintopc.cinova.ui.components.ScrollMemory.list("settings_" + c.name),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("hero") { CategoryHero(look.icon, look.tint.legibleOnTheme(), c.title, c.summary, c.kana()) }
            when (c) {
                Category.APPEARANCE -> {
                    item("c") { AppearanceSettingsCard() }
                    item("nav_bar") {
                        GroupLabel("Navigation Bar")
                        SettingsCard {
                            SettingsActionRow("Navigation Bar", "Style, rotating golden border, animations & live preview", "appearance_nav_bar") {
                                onOpenCategory(Category.NAVIGATION)
                            }
                        }
                    }
                }
                Category.PLAYER -> {
                    item("c") { VideoPlayerSettingsCard() }
                    // PC-1 (owner list 11): the player's buttons are set where the player is (was under Video quality).
                    item("controls") { GroupLabel("Player controls"); SettingsCard { PlayerControlsCard() } }
                    item("info") { GroupLabel("Player info overlay"); PlayerInfoOverlayCard() }
                }
                Category.NAVIGATION -> item("c") { NavigationBarSettingsCard() }
                Category.PROFILES -> {
                    item("p") {
                        GroupLabel("Who's watching")
                        SettingsCard { com.shintopc.cinova.ui.screens.profiles.ProfilesSettings(context as? android.app.Activity) }
                    }
                }
                Category.VIDEO_QUALITY -> {
                    item("q") { QualityAndAudioCard() }
                    item("torrent") { GroupLabel("Torrent streaming"); TorrServerCard() }
                }
                Category.SUBTITLES -> {
                    item("cc") { GroupLabel("Captions"); SubtitleDisplayCard() }
                    item("search") { GroupLabel("Subtitle search"); OnlineSettingsCard(OnlinePart.SUBTITLES) }
                    item("skip") { GroupLabel("Intros and outros"); OnlineSettingsCard(OnlinePart.SKIP) }
                }
                Category.DOWNLOADS -> {
                    item("c") { DownloadSettingsCard() }
                    item("v") { GroupLabel("Private downloads"); SettingsCard { PrivateDownloadsRows() } }
                }
                Category.BACKGROUND -> item("c") { BackgroundActivityCard() }
                Category.NETWORK -> {
                    item("c") { NetworkSettingsCard() }
                    if (com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.APP_PROXY)) item("proxy") { GroupLabel("Proxy"); ProxySettingsCard() }
                }
                Category.WEB_SERVER -> item("c") { WebServerSettingsCard() }
                Category.PRIVACY -> {
                    item("lock") { PrivacyLockSections() }
                    item("popups") { GroupLabel("Extension pop-ups"); ExtensionPopupsSettingsCard() }
                    item("perm") { GroupLabel("Permissions"); PermissionsCard(onMediaGranted = onRescanClick) }
                    item("data") { GroupLabel("Clear data"); PrivacyDataCard(onClearWatchHistory = onClearWatchHistory, onClearListeningHistory = onClearListeningHistory) }
                }
                Category.UPDATES -> item("c") { UpdateSettingsCard() }
                Category.CRASHES -> item("c") { CrashReportsCard() }
                Category.ABOUT -> {
                    item("dev") { DeveloperCard(onOpenDeveloperAccess = { onOpenPage("developer_access") }) }
                    item("social") { GroupLabel("Community"); SocialMediaCard() }
                    item("guide") { UserGuideEntryCard(onOpen = { onOpenCategory(Category.GUIDE) }) }
                }
                // Categories with their own screens never open here; offer the jump just in case.
                else -> item("c") {
                    SettingsCard { SettingsActionRow("Open ${c.title}", c.summary, "settings_open_${c.name.lowercase()}") { onOpenCategory(c) } }
                }
            }
        }
    }
}

// endregion

// region shared rows (used by every settings card)

@Composable
fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = if (enabled) TextPrimary else TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp)
        }
        Spacer(modifier = Modifier.width(14.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = com.shintopc.cinova.ui.theme.yumeSwitchColors(),
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(0.5.dp).background(TextTertiary.copy(alpha = 0.16f)))
}

// endregion

/** One-shot request to open Settings on a given [SettingsCatalog.Category] (by enum name). */
object SettingsLaunch {
    // Round 8: a StateFlow instead of a one-shot field. Settings is reused from the back stack
    // (SubNav pops back to it), so a request made while it already existed was never read and
    // shortcuts like Home → Theme / DNS landed on the Settings list instead of the category.
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val pending: kotlinx.coroutines.flow.StateFlow<String?> = _pending
    fun request(category: SettingsCatalog.Category) { _pending.value = category.name }
    fun take(): String? = _pending.value.also { _pending.value = null }
    fun consume(name: String) { _pending.compareAndSet(name, null) }
}
