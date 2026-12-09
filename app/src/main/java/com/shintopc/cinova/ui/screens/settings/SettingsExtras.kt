/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.shintopc.cinova.ui.theme.GlassFill
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Phone
import coil.compose.AsyncImage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.R
import com.shintopc.cinova.player.PlayerSettings
import com.shintopc.cinova.ui.theme.BrandCyan
import com.shintopc.cinova.ui.theme.BrandViolet
import com.shintopc.cinova.ui.theme.DarkOutline
import com.shintopc.cinova.ui.theme.DarkSurfaceContainerHigh
import com.shintopc.cinova.ui.theme.DayPart
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import com.shintopc.cinova.ui.theme.ThemeMode
import com.shintopc.cinova.ui.theme.ThemeSettings
import com.shintopc.cinova.ui.theme.currentDayPart
import com.shintopc.cinova.ui.theme.palette

object DeveloperInfo {
    const val NAME = "Shinto PC"
    const val HANDLE = "shintopc"
    const val WEBSITE = "https://www.github.com/shintopc"
    const val GITHUB = "https://www.github.com/shintopc"
    const val SOURCE = "https://www.github.com/shintopc"
    const val AVATAR_URL = "https://avatars.githubusercontent.com/u/50198933?v=4"
    const val PHONE = "+919419927293"
}

@Composable
internal fun SettingsCard(content: @Composable () -> Unit) {
    // Same glass + moon hairline as the Settings home groups, so every page reads as one system.
    val shape = com.shintopc.cinova.ui.theme.Yume.shapeLg
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = GlassFill),
        border = androidx.compose.foundation.BorderStroke(1.dp, com.shintopc.cinova.ui.components.rememberMoonHairline()),
    ) { Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { content() } }
}

@Composable
fun AppearanceSettingsCard() {
    val context = LocalContext.current
    remember(context) { ThemeSettings.init(context); ThemeSettings }
    val mode by ThemeSettings.mode.collectAsState()
    val amoled by ThemeSettings.amoled.collectAsState()
    val ambient by ThemeSettings.ambient.collectAsState()
    SettingsCard {
        ThemeMode.entries.forEach { m ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable { ThemeSettings.setMode(context, m) }
                    .padding(vertical = 4.dp)
                    .testTag("theme_${m.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = mode == m, onClick = { ThemeSettings.setMode(context, m) },
                    colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen))
                Column(Modifier.weight(1f)) {
                    Text(m.label, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Text(m.description, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                // Each theme's own 夢色 scene, so the vibe is visible before choosing it.
                val preview = com.shintopc.cinova.ui.theme.previewPaletteFor(m, androidx.compose.foundation.isSystemInDarkTheme(), com.shintopc.cinova.ui.theme.LocalMtPalette.current)
                Box(
                    Modifier.padding(start = 8.dp).size(width = 36.dp, height = 48.dp).clip(RoundedCornerShape(10.dp))
                        .dreamScenePreview(preview)
                        .border(if (mode == m) 2.dp else 1.dp, if (mode == m) SpotifyGreen else TextPrimary.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                )
            }
        }
        if (mode == ThemeMode.TIME) {
            Spacer(Modifier.height(8.dp))
            val now = currentDayPart()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                DayPart.entries.forEach { part ->
                    val p = part.palette()
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape)
                                .background(Brush.linearGradient(listOf(p.background, p.accent)))
                                .then(if (part == now) Modifier.border(2.dp, SpotifyGreen, CircleShape) else Modifier),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(part.label, color = if (part == now) SpotifyGreen else TextTertiary, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
        SettingsDivider()
        AccentToneSection(mode)
        SettingsDivider()
        BackdropSettingsSection()
        SettingsDivider()
        SettingsToggleRow(
            title = "Pure black (AMOLED)",
            subtitle = "Use true black backgrounds in dark themes",
            checked = amoled,
            onCheckedChange = { ThemeSettings.setAmoled(context, it) },
            testTag = "toggle_amoled",
        )
        SettingsDivider()
        SettingsToggleRow(
            title = "Ambient colour from artwork",
            subtitle = "Tint the background glow with the colour of what's playing",
            checked = ambient,
            onCheckedChange = { ThemeSettings.setAmbient(context, it) },
            testTag = "toggle_ambient",
        )
    }
}

/** TH-1: accent colour over the theme. Round moon swatches (48 dp targets) with their kana. */
@Composable
private fun AccentToneSection(mode: ThemeMode) {
    val context = LocalContext.current
    val accent by ThemeSettings.accent.collectAsState()
    Text("Accent colour", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
    Text(
        if (mode == ThemeMode.DYNAMIC) "Material You uses your wallpaper colours; the accent applies to the other themes"
        else "Buttons, highlights and the selected tab",
        color = TextSecondary, style = MaterialTheme.typography.bodySmall,
    )
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        com.shintopc.cinova.ui.theme.AccentTone.entries.forEach { t ->
            val selected = accent == t
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = t.label) { ThemeSettings.setAccent(context, t) }
                    .padding(vertical = 4.dp).testTag("accent_${t.name.lowercase()}")
                    .semantics { this.selected = selected },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(t.swatch, t.swatch.copy(alpha = 0.55f))))
                        .border(if (selected) 3.dp else 1.dp, if (selected) TextPrimary else TextPrimary.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {}
                Spacer(Modifier.height(4.dp))
                Text(t.label.substringBefore(' '), color = if (selected) TextPrimary else TextTertiary, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

/** Settings → Subtitles & intros: captions on by default and the subtitle look (FINAL-47: was on the Player page). */
@Composable
fun SubtitleDisplayCard() {
    val context = LocalContext.current
    remember(context) { PlayerSettings.init(context); PlayerSettings }
    val cc by PlayerSettings.captionsDefault.collectAsState()
    SettingsCard {
        SettingsToggleRow("Captions on by default", "Show embedded or loaded subtitles automatically (CC)", cc,
            { PlayerSettings.setCaptionsDefault(context, it) }, "toggle_cc_default")
        SettingsDivider()
        var subStyleOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .clickable { subStyleOpen = true }
                .padding(vertical = 8.dp)
                .testTag("settings_subtitle_style"),
        ) {
            Text("Subtitle style", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
            Text("Size, colour, outline or box, and height above the bottom. Also in the player's subtitle menu", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        if (subStyleOpen) com.shintopc.cinova.ui.screens.video.SubtitleStyleDialog(onDismiss = { subStyleOpen = false })
    }
}

@Composable
fun VideoPlayerSettingsCard() {
    val context = LocalContext.current
    remember(context) { PlayerSettings.init(context); PlayerSettings }
    val bg by PlayerSettings.backgroundPlay.collectAsState()
    val pip by PlayerSettings.autoPip.collectAsState()
    SettingsCard {
        SettingsToggleRow("Background play", "Keep videos playing with the screen off or in other apps, with controls in the notification. Off: the video pauses when you leave the app", bg,
            { PlayerSettings.setBackgroundPlay(context, it) }, "toggle_bg_play")
        SettingsDivider()
        SettingsToggleRow("Picture-in-picture", "Show the PiP button and shrink the video into a floating window when you leave the app. Off: PiP is disabled", pip,
            { PlayerSettings.setAutoPip(context, it) }, "toggle_auto_pip")
        SettingsDivider()
        if (!com.shintopc.cinova.Edition.isTv) {
            val boostOn by PlayerSettings.volumeBoost.collectAsState()
            SettingsToggleRow("Volume boost up to 200 %", "Swipe up past full volume to make quiet videos louder. It resets for every video. Loud sound can damage your hearing and small speakers", boostOn,
                { PlayerSettings.setVolumeBoost(context, it) }, "toggle_volume_boost")
            SettingsDivider()
        }
        val back by PlayerSettings.backAction.collectAsState()
        Text("Back button while a video plays", color = TextPrimary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        Text("You can also swipe down on the video to shrink it", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        PlayerSettings.BackAction.entries.forEach { a ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .clickable { PlayerSettings.setBackAction(context, a) }
                    .padding(vertical = 2.dp)
                    .testTag("back_action_${a.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = back == a, onClick = { PlayerSettings.setBackAction(context, a) },
                    colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen))
                Column(Modifier.weight(1f)) {
                    Text(a.label, color = TextPrimary, style = MaterialTheme.typography.bodyLarge)
                    Text(a.detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DeveloperCard(onOpenDeveloperAccess: () -> Unit = {}) {
    val context = LocalContext.current
    var versionTaps by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }
    fun open(url: String) = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    SettingsCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(R.drawable.ic_app_logo),
                contentDescription = null,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("CINOVA", color = TextPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .clickable {
                            val now = System.currentTimeMillis()
                            versionTaps = if (now - lastTapMs <= 2_500L) versionTaps + 1 else 1
                            lastTapMs = now
                            if (versionTaps >= com.shintopc.cinova.developer.DeveloperMode.REQUIRED_VERSION_TAPS) {
                                versionTaps = 0
                                onOpenDeveloperAccess()
                            }
                        }
                        .testTag("about_version_text"),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(BrandViolet.copy(alpha = 0.16f), BrandCyan.copy(alpha = 0.06f))))
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = DeveloperInfo.AVATAR_URL,
                    contentDescription = DeveloperInfo.NAME,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Developer", color = TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(DeveloperInfo.NAME, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("@${DeveloperInfo.HANDLE}", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DevLink(null, R.drawable.ic_brand_github, "GitHub", "dev_github") { open(DeveloperInfo.GITHUB) }
            DevLink(Icons.Default.Phone, null, "Call ${DeveloperInfo.PHONE}", "dev_phone") { open("tel:${DeveloperInfo.PHONE}") }
        }
        Spacer(Modifier.height(12.dp))
        MadeByDeveloper()
        Spacer(Modifier.height(8.dp))
        Text(
            "Independent GPL-3.0 fork · Original Yumeiro upstream by siamform · Media3 / CloudStream / Aniyomi contributors (see NOTICE).",
            color = TextTertiary,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
    }
}


/** Indian flag + "made by shintopc" + phone icon and number +919419927293. */
@Composable
fun MadeByDeveloper(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier
            .clickable {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${DeveloperInfo.PHONE}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            .testTag("made_in_india"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Indian tricolor flag (Saffron, White with Ashoka Chakra, Green)
        Column(
            Modifier.size(width = 22.dp, height = 14.dp).clip(RoundedCornerShape(2.dp)),
        ) {
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFFFF9933)))
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.White), contentAlignment = Alignment.Center) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFF000080)))
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF138808)))
        }
        Spacer(Modifier.width(8.dp))
        Text("made by shintopc", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        Icon(Icons.Default.Phone, contentDescription = "Phone", tint = TextSecondary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(DeveloperInfo.PHONE, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** Round icon link in the developer card (portfolio, GitHub, social profiles). */
@Composable
private fun DevLink(vector: androidx.compose.ui.graphics.vector.ImageVector?, drawable: Int?, label: String, tag: String, onClick: () -> Unit) {
    Box(
        Modifier.minimumInteractiveComponentSize().size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(GlassFill)
            .clickable(onClickLabel = label, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        if (vector != null) Icon(vector, label, tint = TextPrimary, modifier = Modifier.size(20.dp))
        else if (drawable != null) Icon(painterResource(drawable), label, tint = TextPrimary, modifier = Modifier.size(20.dp))
    }
}
