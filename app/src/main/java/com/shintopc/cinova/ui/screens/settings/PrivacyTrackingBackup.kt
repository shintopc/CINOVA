/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

import com.shintopc.cinova.ui.components.TsukiDialog
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.backup.Backup
import com.shintopc.cinova.network.NetworkClient
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.online.runCancellable
import com.shintopc.cinova.online.anime.AniList
import com.shintopc.cinova.online.anime.MyAnimeList
import com.shintopc.cinova.security.Privacy
import com.shintopc.cinova.tracking.Kitsu
import com.shintopc.cinova.tracking.Trakt
import com.shintopc.cinova.tracking.Simkl
import com.shintopc.cinova.scrobble.LastFm
import com.shintopc.cinova.scrobble.Scrobbler
import com.shintopc.cinova.lyrics.LrcLib
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Text(title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 14.dp))
    if (hint != null) Text(hint, color = TextTertiary, fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = GlassFill)) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { content() }
    }
}

// region Privacy

/** Privacy → the Privacy screen (Home shortcut) and the Privacy & security page show the same lock rows. */
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubPageHeader(title = "Privacy", onBack = onBack)
        Column(Modifier.verticalScroll(com.shintopc.cinova.ui.components.ScrollMemory.scroll("privacy")).padding(horizontal = 16.dp).padding(bottom = 48.dp)) {
            PrivacyLockSections()
        }
    }
}

/**
 * Incognito, app lock and hide-in-recents. FINAL-47: Profiles and Private downloads used to be
 * here too; they are now on Settings → Profiles and Settings → Downloads.
 */
@Composable
internal fun PrivacyLockSections() {
    val context = LocalContext.current
    val activity = context as? Activity
    val incognito by Privacy.incognito.collectAsState()
    val lock by Privacy.lockEnabled.collectAsState()
    val after by Privacy.lockAfter.collectAsState()
    val hide by Privacy.hideInRecents.collectAsState()
    Column(Modifier.testTag("privacy_lock_sections")) {
        Section("Incognito mode", "While on, nothing you watch, read or listen to is saved: no history, no Continue watching, no tracker updates.") {
            SettingsToggleRow("Incognito", if (incognito) "On — history is paused" else "Off", incognito, { Privacy.setIncognito(context, it) }, "privacy_incognito")
        }
        Section("App lock", "Ask for your fingerprint, face or screen lock when CINOVA opens.") {
            SettingsToggleRow("Lock CINOVA", if (Privacy.canAuthenticate(context)) "Uses the device's own lock" else "Set a screen lock in Android settings first", lock, { on ->
                if (activity != null) Privacy.setLockEnabled(activity, on) { ok -> if (!ok && on) AppMessages.error(context, "App lock wasn't turned on") }
            }, "privacy_lock")
            if (lock) {
                val options = listOf(0 to "Every time", 60 to "After 1 minute", 300 to "After 5 minutes", 1800 to "After 30 minutes")
                Text("Lock again", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    options.forEach { (sec, label) ->
                        com.shintopc.cinova.ui.components.FilterPill(label.removePrefix("After "), after == sec, { Privacy.setLockAfter(context, sec) })
                    }
                }
                SettingsToggleRow("Hide content in recents", "Blank preview in the app switcher and no screenshots", hide, { on -> activity?.let { Privacy.setHideInRecents(it, on) } }, "privacy_hide_recents")
            }
        }
    }
}

/** The Private downloads switch, on Settings → Downloads (FINAL-47; was inside Privacy). */
@Composable
internal fun PrivateDownloadsRows() {
    val context = LocalContext.current
    if (!com.shintopc.cinova.FeatureFlags.on(context, com.shintopc.cinova.FeatureFlags.Flag.PRIVATE_DOWNLOADS)) return
    val stealth by com.shintopc.cinova.online.download.PrivateDownloads.stealth.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { com.shintopc.cinova.online.download.PrivateDownloads.loadStealth(context) }
    SettingsToggleRow("Hide the Private entry", if (stealth) "Open it by long-pressing the storage card in Downloads" else "Private is the lock at the top of Downloads", stealth,
        { com.shintopc.cinova.online.download.PrivateDownloads.setStealth(context, it) }, "privacy_vault_stealth")
}

/** "Find lyrics online" (LRCLIB), on Settings → Music & sound (FINAL-47; was in Tracking). */
@Composable
internal fun LyricsOnlineRow() = Unit

/** Extension pop-up blocking mode, synced with Extensions → Pop-ups from extensions. */
@Composable
internal fun ExtensionPopupsSettingsCard() {
    val context = LocalContext.current
    val mode by com.shintopc.cinova.online.ExtensionPopups.mode.collectAsState()
    SettingsCard {
        Text("Pop-ups from extensions", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(mode.description, color = TextTertiary, fontSize = 12.sp, lineHeight = 16.sp)
        FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            com.shintopc.cinova.online.ExtensionPopups.Mode.entries.forEach { m ->
                androidx.compose.material3.FilterChip(
                    selected = mode == m,
                    onClick = { com.shintopc.cinova.online.ExtensionPopups.setMode(context, m) },
                    label = { Text(m.label) },
                    modifier = Modifier.testTag("setting_ext_popups_${m.name.lowercase()}"),
                )
            }
        }
    }
}

// endregion

// region Tracking

private val AniListBlue = androidx.compose.ui.graphics.Color(0xFF3DB4F2)
private val MalBlue = androidx.compose.ui.graphics.Color(0xFF6C8EEF)
private val KitsuOrange = androidx.compose.ui.graphics.Color(0xFFFD755C)
private val TraktRed = androidx.compose.ui.graphics.Color(0xFFED1C24)
private val SimklBlue = androidx.compose.ui.graphics.Color(0xFF3D9BE9)
private val LastFmRed = androidx.compose.ui.graphics.Color(0xFFD51007)

@Composable
fun TrackingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var kitsuForm by remember { mutableStateOf(false) }
    var traktKeys by remember { mutableStateOf(false) }
    var traktCode by remember { mutableStateOf<Trakt.DeviceCode?>(null) }
    var traktLastCheck by remember { mutableStateOf<com.shintopc.cinova.web.TraktDiscoveryService.ConnectionCheckResult?>(null) }
    var simklKeys by remember { mutableStateOf(false) }
    var simklCode by remember { mutableStateOf<Simkl.DeviceCode?>(null) }
    var lastfmUrl by remember { mutableStateOf<String?>(null) }
    var lastfmJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var editId by remember { mutableStateOf<String?>(null) }
    fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { AppMessages.error(context, "No browser to sign in with") }

    Column(Modifier.fillMaxSize().testTag("tracking_screen")) {
        SubPageHeader(title = "Tracking", onBack = onBack, subtitle = "Watched episodes update your lists automatically")
        androidx.compose.runtime.key(refresh) {
            Column(Modifier.verticalScroll(com.shintopc.cinova.ui.components.ScrollMemory.scroll("tracking")).padding(horizontal = 16.dp).padding(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Every tracker is free. Kitsu, Simkl and Last.fm only need a sign-in; AniList, MyAnimeList and Trakt need a free key you create once. CINOVA has no server, so your sign-in goes straight to the tracker. Each card has step-by-step instructions.",
                    color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                TrackingV2Card()

                GroupLabel("Anime")
                val aniId = AniList.clientId().isNotBlank()
                TrackerCard(
                    name = "AniList", tint = AniListBlue, user = AniList.user(), configured = aniId, tag = "anilist",
                    onSetUp = { editId = "anilist" }, onSignIn = { AniList.loginUrl(context)?.let { open(it) } },
                    onSignOut = { AniList.signOut(context); refresh++ },
                )
                GuideCard(SetupGuides.anilist)

                val malId = MyAnimeList.clientId().isNotBlank()
                TrackerCard(
                    name = "MyAnimeList", tint = MalBlue, user = MyAnimeList.user(), configured = malId, tag = "mal",
                    onSetUp = { editId = "mal" }, onSignIn = { MyAnimeList.loginUrl(context)?.let { open(it) } },
                    onSignOut = { MyAnimeList.signOut(context); refresh++ },
                )
                GuideCard(SetupGuides.myAnimeList)

                TrackerCard(
                    name = "Kitsu", tint = KitsuOrange, user = Kitsu.user(), configured = true, tag = "kitsu",
                    onSetUp = null, onSignIn = { kitsuForm = true }, onSignOut = { Kitsu.signOut(context); refresh++ },
                )
                GuideCard(SetupGuides.kitsu)

                GroupLabel("Movies & shows")
                run {
                    val traktDiscoveryOn by OnlineSettings.traktDiscoveryEnabled.collectAsState()
                    val statusLabel = remember(traktDiscoveryOn, refresh, traktLastCheck) {
                        when {
                            !traktDiscoveryOn -> com.shintopc.cinova.web.TraktDiscoveryService.ConnectionStatus.DISABLED.label
                            com.shintopc.cinova.web.TraktDiscoveryService.resolveClientId(context).isBlank() ->
                                com.shintopc.cinova.web.TraktDiscoveryService.ConnectionStatus.NOT_CONFIGURED.label
                            traktLastCheck != null -> traktLastCheck!!.status.label
                            else -> com.shintopc.cinova.web.TraktDiscoveryService.ConnectionStatus.READY.label
                        }
                    }
                    GlassGroup {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                            SettingsToggleRow(
                                "Trakt Discovery",
                                "Trending, Popular and Anticipated Movies & Series · Status: $statusLabel",
                                traktDiscoveryOn,
                                { on ->
                                    OnlineSettings.setTraktDiscoveryEnabled(context, on)
                                    com.shintopc.cinova.web.TraktDiscoveryService.clearCache()
                                    if (!on) traktLastCheck = null
                                },
                                "trakt_discovery_toggle",
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                TextButton(onClick = { traktKeys = true }) {
                                    Text(
                                        if (com.shintopc.cinova.web.TraktDiscoveryService.resolveClientId(context).isBlank()) {
                                            "Add Client ID"
                                        } else {
                                            "Configure & Test"
                                        },
                                        color = SpotifyGreen,
                                    )
                                }
                            }
                        }
                    }
                }
                TrackerCard(
                    name = "Trakt", tint = TraktRed, user = Trakt.user(), configured = Trakt.configured, tag = "trakt",
                    onSetUp = { traktKeys = true },
                    onSignIn = {
                        scope.launch {
                            runCancellable { withContext(Dispatchers.IO) { Trakt.deviceCode(NetworkClient.get(context)) } }
                                .onSuccess { c -> traktCode = c; open(c.verificationUrl)
                                    runCancellable { Trakt.awaitToken(context, NetworkClient.get(context), c) }
                                        .onSuccess { AppMessages.success(context, "Signed in to Trakt as $it") }
                                        .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                                    traktCode = null; refresh++ }
                                .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                        }
                    },
                    onSignOut = { Trakt.signOut(context); refresh++ },
                )
                GuideCard(SetupGuides.trakt)

                TrackerCard(
                    name = "Simkl", tint = SimklBlue, user = Simkl.user(), configured = Simkl.configured, tag = "simkl",
                    onSetUp = { simklKeys = true },
                    onSignIn = {
                        scope.launch {
                            runCancellable { withContext(Dispatchers.IO) { Simkl.deviceCode(NetworkClient.get(context)) } }
                                .onSuccess { c -> simklCode = c; open(c.verificationUrl)
                                    runCancellable { Simkl.awaitToken(context, NetworkClient.get(context), c) }
                                        .onSuccess { AppMessages.success(context, "Signed in to Simkl as $it") }
                                        .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                                    simklCode = null; refresh++ }
                                .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                        }
                    },
                    onSignOut = { Simkl.signOut(context); refresh++ },
                )
                GuideCard(SetupGuides.simkl)

                GroupLabel("Music")
                TrackerCard(
                    name = "Last.fm", tint = LastFmRed, user = LastFm.user(), configured = LastFm.configured, tag = "lastfm",
                    onSetUp = null,
                    onSignIn = {
                        lastfmJob?.cancel()
                        lastfmJob = scope.launch {
                            runCancellable { withContext(Dispatchers.IO) { LastFm.requestToken(NetworkClient.get(context)) } }
                                .onSuccess { (token, url) -> lastfmUrl = url; open(url)
                                    runCancellable { withContext(Dispatchers.IO) { LastFm.awaitSession(context, NetworkClient.get(context), token) } }
                                        .onSuccess { AppMessages.success(context, "Scrobbling to Last.fm as $it"); Scrobbler.flush(context) }
                                        .onFailure { if (it !is kotlinx.coroutines.CancellationException) AppMessages.error(context, OnlineErrors.friendly(it)) }
                                    lastfmUrl = null; refresh++ }
                                .onFailure { AppMessages.error(context, OnlineErrors.friendly(it)) }
                        }
                    },
                    onSignOut = { LastFm.signOut(context); refresh++ },
                )
                if (LastFm.user() != null) {
                    remember { Scrobbler.init(context); true }
                    val on by Scrobbler.enabled.collectAsState()
                    val pending by Scrobbler.pending.collectAsState()
                    GlassGroup {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            SettingsToggleRow("Scrobble what I play", if (pending > 0) "$pending waiting to be sent" else "Paused while incognito", on, { Scrobbler.setEnabled(context, it) }, "lastfm_scrobble_toggle")
                        }
                    }
                }
                GuideCard(SetupGuides.lastfm)
                Text("Tokens and keys are encrypted with the Android Keystore and never leave the device except to talk to the tracker. They're not included in backups.",
                    color = TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }

    editId?.let { which ->
        val isAni = which == "anilist"
        var text by remember(which) { mutableStateOf(OnlineSettings.secret(if (isAni) "anilist_client" else "mal_client").orEmpty()) }
        TsukiDialog(
            onDismissRequest = { editId = null },
            title = { Text(if (isAni) "AniList client ID" else "MyAnimeList client ID") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (isAni) "Paste the Client ID from anilist.co/settings/developer. Its redirect URL must be:" else "Paste the Client ID from myanimelist.net/apiconfig (App Type: Android). Its redirect URL must be:",
                        color = TextSecondary, fontSize = 13.sp)
                    val redirect = if (isAni) AniList.REDIRECT else MyAnimeList.REDIRECT
                    TextButton(onClick = { copyToClipboard(context, "Redirect URL", redirect) }) { Text(redirect + "  ·  Copy", color = SpotifyGreen, fontSize = 13.sp) }
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Client ID") }, modifier = Modifier.fillMaxWidth().testTag("tracker_client_id"))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    OnlineSettings.setSecret(context, if (isAni) "anilist_client" else "mal_client", text.trim().ifBlank { null })
                    editId = null; refresh++
                    if (text.isNotBlank()) AppMessages.success(context, "Saved. Now tap Sign in")
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editId = null }) { Text("Cancel") } },
        )
    }
    if (kitsuForm) {
        var email by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        // ER-19: the form stays open on failure; a bottom message would sit behind it and the keyboard.
        var error by remember { mutableStateOf<String?>(null) }
        TsukiDialog(
            onDismissRequest = { if (!busy) kitsuForm = false },
            title = { Text("Sign in to Kitsu") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(email, { email = it }, singleLine = true, label = { Text("E-mail") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth().testTag("kitsu_email"))
                    OutlinedTextField(pass, { pass = it }, singleLine = true, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth().testTag("kitsu_pass"))
                    Text("Your password goes to Kitsu once; only the token is kept.", color = TextTertiary, fontSize = 12.sp)
                    error?.let { e ->
                        Text(e, color = com.shintopc.cinova.ui.theme.WarnTone, fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth().testTag("kitsu_error").semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
                    }
                    if (busy) LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && email.isNotBlank() && pass.isNotBlank(), onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        withContext(Dispatchers.IO) { Kitsu.login(context, NetworkClient.get(context), email, pass) }
                            .onSuccess { AppMessages.success(context, "Signed in to Kitsu as $it"); kitsuForm = false; refresh++ }
                            .onFailure { error = OnlineErrors.friendly(it) }
                        busy = false
                    }
                }) { Text(if (error != null) "Retry" else "Sign in") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { kitsuForm = false }) { Text("Cancel") } },
        )
    }
    if (traktKeys) {
        var id by remember { mutableStateOf(OnlineSettings.secret("trakt_client").orEmpty()) }
        var secret by remember { mutableStateOf(OnlineSettings.secret("trakt_secret").orEmpty()) }
        var showClientId by remember { mutableStateOf(false) }
        var testing by remember { mutableStateOf(false) }
        var testResult by remember { mutableStateOf<com.shintopc.cinova.web.TraktDiscoveryService.ConnectionCheckResult?>(null) }
        TsukiDialog(
            onDismissRequest = { if (!testing) traktKeys = false },
            title = { Text("Trakt Discovery & API app") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Enter your Trakt Client ID for read-only Trending, Popular & Anticipated discovery (no login or secret needed).",
                        color = TextSecondary,
                        fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value = id,
                        onValueChange = { id = it; testResult = null },
                        singleLine = true,
                        label = { Text("Trakt Client ID") },
                        visualTransformation = if (showClientId) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showClientId = !showClientId }) {
                                Icon(
                                    imageVector = if (showClientId) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showClientId) "Hide Client ID" else "Show Client ID",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("trakt_client_id_field"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (testing) return@OutlinedButton
                                testing = true
                                scope.launch {
                                    val res = com.shintopc.cinova.web.TraktDiscoveryService.testConnection(context, id.trim())
                                    testResult = res
                                    traktLastCheck = res
                                    testing = false
                                }
                            },
                            enabled = !testing,
                            modifier = Modifier.testTag("trakt_test_connection_btn"),
                        ) {
                            Text(if (testing) "Testing…" else "Test Connection")
                        }
                        if (OnlineSettings.secret("trakt_client")?.isNotBlank() == true) {
                            TextButton(
                                onClick = {
                                    OnlineSettings.setSecret(context, "trakt_client", null)
                                    OnlineSettings.setSecret(context, "trakt_secret", null)
                                    com.shintopc.cinova.web.TraktDiscoveryService.clearCache()
                                    id = ""
                                    secret = ""
                                    testResult = null
                                    traktLastCheck = null
                                    refresh++
                                    traktKeys = false
                                },
                                modifier = Modifier.testTag("trakt_remove_client_btn"),
                            ) {
                                Text("Remove", color = com.shintopc.cinova.ui.theme.DangerTone)
                            }
                        }
                    }
                    testResult?.let { res ->
                        val ok = res.status == com.shintopc.cinova.web.TraktDiscoveryService.ConnectionStatus.CONNECTED
                        Text(
                            text = "${res.status.label}: ${res.message}",
                            color = if (ok) SpotifyGreen else com.shintopc.cinova.ui.theme.DangerTone,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    TextButton(onClick = { copyToClipboard(context, "Redirect URI", SetupGuides.TRAKT_REDIRECT) }) {
                        Text(SetupGuides.TRAKT_REDIRECT + "  ·  Copy (for OAuth sign-in)", color = SpotifyGreen, fontSize = 12.sp)
                    }
                    OutlinedTextField(
                        secret,
                        { secret = it },
                        singleLine = true,
                        label = { Text("Client secret (optional, legacy OAuth only)") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleanId = id.trim()
                        OnlineSettings.setSecret(context, "trakt_client", cleanId.ifBlank { null })
                        OnlineSettings.setSecret(context, "trakt_secret", secret.trim().ifBlank { null })
                        com.shintopc.cinova.web.TraktDiscoveryService.clearCache()
                        traktLastCheck = testResult
                        traktKeys = false
                        refresh++
                    },
                    enabled = !testing,
                    modifier = Modifier.testTag("trakt_save_client_btn"),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { if (!testing) traktKeys = false }) { Text("Cancel") } },
        )
    }
    if (simklKeys) {
        var id by remember { mutableStateOf(OnlineSettings.secret("simkl_client").orEmpty()) }
        TsukiDialog(
            onDismissRequest = { simklKeys = false },
            title = { Text("Your own Simkl app") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Optional. Leave empty to use CINOVA's built-in app. To use your own, create one at simkl.com/settings/developer and paste its Client ID.", color = TextSecondary, fontSize = 13.sp)
                    OutlinedTextField(id, { id = it }, singleLine = true, label = { Text("Client ID") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { TextButton(onClick = {
                OnlineSettings.setSecret(context, "simkl_client", id.trim().ifBlank { null })
                simklKeys = false; refresh++
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { simklKeys = false }) { Text("Cancel") } },
        )
    }
    simklCode?.let { c ->
        TsukiDialog(
            tone = com.shintopc.cinova.ui.components.DialogTone.INFO,
            onDismissRequest = {},
            title = { Text("Approve on Simkl") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("Open ${c.verificationUrl} on any device and enter", color = TextSecondary)
                Text(c.userCode, color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
                LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { TextButton(onClick = { open(c.verificationUrl) }) { Text("Open Simkl") } },
        )
    }
    lastfmUrl?.let { url ->
        TsukiDialog(
            tone = com.shintopc.cinova.ui.components.DialogTone.INFO,
            onDismissRequest = {},
            title = { Text("Approve on Last.fm") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("Tap \"Yes, allow access\" on Last.fm, then come back. This finishes on its own.", color = TextSecondary)
                Spacer(Modifier.size(12.dp))
                LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { TextButton(onClick = { open(url) }) { Text("Open Last.fm") } },
            dismissButton = { TextButton(onClick = { lastfmJob?.cancel(); lastfmUrl = null }) { Text("Cancel") } },
        )
    }
    traktCode?.let { c ->
        TsukiDialog(
            tone = com.shintopc.cinova.ui.components.DialogTone.INFO,
            onDismissRequest = {},
            title = { Text("Approve on Trakt") },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("Open ${c.verificationUrl} on any device and enter", color = TextSecondary)
                Text(c.userCode, color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp))
                LinearProgressIndicator(color = SpotifyGreen, trackColor = GlassFill, modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { TextButton(onClick = { open(c.verificationUrl) }) { Text("Open Trakt") } },
        )
    }
}

@Composable
private fun TrackerCard(
    name: String, tint: androidx.compose.ui.graphics.Color, user: String?, configured: Boolean, tag: String,
    onSetUp: (() -> Unit)?, onSignIn: () -> Unit, onSignOut: () -> Unit,
) {
    GlassGroup(Modifier.testTag("tracker_$tag")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(tint.copy(alpha = 0.22f))
                    .border(1.dp, tint.copy(alpha = 0.45f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(name.take(1), color = tint, fontWeight = FontWeight.Black, fontSize = 18.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(name, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when { user != null -> "Signed in as $user"; !configured -> "Needs a free key. See the guide below"; else -> "Ready to sign in" },
                    color = TextTertiary, fontSize = 12.sp,
                )
            }
            StatusChip(when { user != null -> "Linked"; !configured -> "Set up"; else -> "Ready" }, when { user != null -> true; !configured -> false; else -> null })
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (onSetUp != null && user == null) {
                if (configured) TextButton(onClick = onSetUp, modifier = Modifier.testTag("tracker_${tag}_change")) { Text("Change key", color = TextSecondary) }
                else Button(onClick = onSetUp, shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                    modifier = Modifier.testTag("tracker_${tag}_setup")) { Text("Set up") }
            }
            when {
                user != null -> OutlinedButton(onClick = onSignOut, shape = RoundedCornerShape(18.dp), modifier = Modifier.testTag("tracker_${tag}_signout")) { Text("Sign out") }
                configured -> Button(onClick = onSignIn, shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                    modifier = Modifier.testTag("tracker_${tag}_signin")) { Text("Sign in") }
            }
        }
    }
}

// endregion

// Backup moved to BackupCenterScreen.kt (Round 12).
