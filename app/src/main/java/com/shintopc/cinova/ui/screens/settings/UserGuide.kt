/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.settings

import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.pageBackground

/** One guide chapter: an illustration, a short intro and numbered steps. */
private data class GuideChapter(
    val key: String,
    val icon: ImageVector,
    val title: String,
    val intro: String,
    val steps: List<String>,
    val tip: String? = null,
    val diagram: @Composable () -> Unit,
)

/** Settings entry that opens the guide. */
@Composable
fun UserGuideEntryCard(onOpen: () -> Unit) {
    val p = LocalMtPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.glass)
            .clickable(onClick = onOpen).padding(16.dp).testTag("open_user_guide"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(p.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.MenuBook, null, tint = p.accent)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("How CINOVA works", color = p.textPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Illustrated guide to every section, gesture and fix", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = p.textSecondary)
    }
}

@Composable
fun UserGuideScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val p = LocalMtPalette.current
    val chapters = guideChapters()
    Box(Modifier.fillMaxSize().pageBackground().testTag("user_guide_screen")) {
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(), state = com.shintopc.cinova.ui.components.ScrollMemory.list("user_guide"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "top") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.minimumInteractiveComponentSize().size(44.dp).clip(CircleShape).background(p.glass).clickable(onClick = onBack).testTag("user_guide_back"),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = p.textPrimary) }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("User guide", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text("How CINOVA works", color = p.textPrimary, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            item(key = "map") { AppMapCard() }
            items(chapters, key = { it.key }) { ChapterCard(it) }
            item(key = "foot") {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    MadeByDeveloper()
                }
            }
        }
    }
}

// ---- Chapter card ---------------------------------------------------------------------------------

@Composable
private fun ChapterCard(c: GuideChapter) {
    val p = LocalMtPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.glass)
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(24.dp))
            .padding(16.dp).testTag("guide_${c.key}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(c.icon, null, tint = p.accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(c.title, color = p.textPrimary, style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = if (p.isDark) 0.35f else 0.06f)).padding(14.dp),
            contentAlignment = Alignment.Center,
        ) { c.diagram() }
        Spacer(Modifier.height(12.dp))
        Text(c.intro, color = p.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        c.steps.forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = p.onAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                Text(s, color = p.textPrimary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        if (c.tip != null) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.10f)).padding(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Outlined.Lightbulb, null, tint = p.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(c.tip, color = p.textPrimary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ---- Diagram building blocks ------------------------------------------------------------------------

@Composable
private fun Block(label: String, icon: ImageVector, modifier: Modifier = Modifier, strong: Boolean = false) {
    val p = LocalMtPalette.current
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(if (strong) p.accent else Color.White.copy(alpha = 0.08f)).padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (strong) p.onAccent else p.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (strong) p.onAccent else p.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 12.sp, maxLines = 2)
    }
}

@Composable
private fun RowScope.Arrow() {
    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = LocalMtPalette.current.textSecondary, modifier = Modifier.size(14.dp).align(Alignment.CenterVertically))
}

/** A horizontal flow: block → block → block. */
@Composable
private fun Flow(vararg steps: Pair<String, ImageVector>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        steps.forEachIndexed { i, (label, icon) ->
            Block(label, icon, Modifier.weight(1f), strong = i == steps.lastIndex)
            if (i != steps.lastIndex) Arrow()
        }
    }
}

@Composable
private fun Bar(fraction: Float, height: Int = 8, alpha: Float = 0.12f, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(fraction).height(height.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = alpha)))
}

/** Bottom navigation map: the five tabs and what lives in each. */
@Composable
private fun AppMapCard() {
    val p = LocalMtPalette.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.glass).padding(16.dp).testTag("guide_map"),
    ) {
        Text("The app at a glance", color = p.textPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text("Four tabs in the floating dock at the bottom. The bar above it is the music player.", color = p.textSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(14.dp))
        // Mock dock
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(alpha = if (p.isDark) 0.35f else 0.06f)).padding(10.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp, 16.dp, 6.dp, 6.dp)).background(Color.White.copy(alpha = 0.08f)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(p.accent.copy(alpha = 0.5f)))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) { Bar(0.6f, 8, 0.3f); Spacer(Modifier.height(4.dp)); Bar(0.4f, 6) }
                Box(Modifier.size(28.dp).clip(CircleShape).background(p.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, null, tint = p.onAccent, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp, 6.dp, 16.dp, 16.dp)).background(Color.White.copy(alpha = 0.08f)).padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                listOf(Icons.Default.Home to "Home", Icons.Default.MusicNote to "Music", Icons.Default.VideoLibrary to "Videos", Icons.Default.LibraryMusic to "Library").forEach { (i, l) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(i, null, tint = p.accent, modifier = Modifier.size(18.dp))
                        Text(l, color = p.textPrimary, fontSize = 9.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        listOf(
            "Home" to "Continue, new episodes, Spaces, moods, most played and an endless Yumix random",
            "Music" to "Songs, albums, artists, folders and YouTube Music",
            "Videos" to "Yumix (extensions), YouTube, device videos and Live TV — links, IPTV and the playlist market live in Live TV",
            "Library" to "Your collection overview, playlists, favourites and history",
        ).forEach { (t, d) ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text(t, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                Text(d, color = p.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** The video player with its gesture zones. */
@Composable
private fun GestureDiagram() {
    val p = LocalMtPalette.current
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        Row(Modifier.fillMaxSize()) {
            Zone("Brightness\nswipe up/down", Icons.Default.BrightnessMedium, p.accent.copy(alpha = 0.18f))
            Zone("Swipe down\nto shrink", Icons.Default.KeyboardArrowDown, Color.White.copy(alpha = 0.06f))
            Zone("Volume\nswipe up/down", Icons.AutoMirrored.Filled.VolumeUp, p.accent.copy(alpha = 0.18f))
        }
        Text(
            "← drag sideways to seek →   ·   double-tap a side: ±10 s",
            color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
        )
    }
}

@Composable
private fun RowScope.Zone(label: String, icon: ImageVector, tint: Color) {
    Column(
        Modifier.weight(1f).fillMaxHeight().background(tint).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 10.sp, textAlign = TextAlign.Center, lineHeight = 12.sp)
    }
}

/** Mock of the home page sections. */
@Composable
private fun HomeDiagram() {
    val p = LocalMtPalette.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Continue", color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MockTile(Modifier.weight(1f), Icons.Default.MusicNote, "Last song")
            MockTile(Modifier.weight(1f), Icons.Default.SmartDisplay, "Last video")
        }
        Text("Spaces", color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Icons.Default.MusicNote, Icons.Default.Equalizer, Icons.Default.Extension, Icons.Default.LiveTv).forEach {
                Box(Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                    Icon(it, null, tint = p.accent, modifier = Modifier.size(16.dp))
                }
            }
        }
        Text("Yumix random  ·  keeps loading as you scroll ↓", color = p.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        repeat(2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.35f)))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) { Bar(0.7f, 6, 0.25f); Spacer(Modifier.height(3.dp)); Bar(0.4f, 5) }
            }
        }
    }
}

@Composable
private fun MockTile(modifier: Modifier, icon: ImageVector, label: String) {
    val p = LocalMtPalette.current
    Row(modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(label, color = p.textPrimary, fontSize = 10.sp)
    }
}

/** Floating player: the picture shrinks into a corner while you browse. */
@Composable
private fun FloatingDiagram() {
    val p = LocalMtPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PhoneMock(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White)
            }
            Column(Modifier.padding(6.dp)) { Bar(0.8f, 6, 0.25f); Spacer(Modifier.height(4.dp)); Bar(0.5f, 5) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.KeyboardArrowDown, null, tint = p.accent)
            Text("Back or\nswipe down", color = p.textSecondary, fontSize = 9.sp, textAlign = TextAlign.Center)
        }
        PhoneMock(Modifier.weight(1f)) {
            Column(Modifier.padding(6.dp)) { repeat(4) { Bar(0.9f, 6); Spacer(Modifier.height(5.dp)) } }
            Box(Modifier.fillMaxWidth().padding(6.dp), contentAlignment = Alignment.BottomEnd) {
                Box(Modifier.width(52.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(5.dp)).background(Color.Black).border(1.dp, p.accent, RoundedCornerShape(5.dp)))
            }
        }
    }
}

@Composable
private fun PhoneMock(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.aspectRatio(0.62f).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
    ) { content() }
}

@Composable
private fun guideChapters(): List<GuideChapter> = listOf(
    GuideChapter(
        "home", Icons.Default.Home, "Home navigation",
        "Your starting point for movies, series, music moods, and quick shortcuts.",
        listOf(
            "Tap Continue at the top to resume your last watched item.",
            "Use Spaces tiles to jump straight to Movies & Series, Videos, Live TV, Search, or Settings.",
            "Mood of the hour picks music for the time of day, while New episodes and New arrivals surface fresh picks from your installed extensions.",
        ),
        tip = "Use Customize home at the bottom to toggle sections. Search, notifications, and Settings sit in the top-right corner.",
    ) { HomeDiagram() },
    GuideChapter(
        "movies_series", Icons.Default.Extension, "Movies, series & extensions",
        "Browse movies, shows, and anime from CloudStream, Stremio, Aniyomi, and JavaScript sources.",
        listOf(
            "Open Settings → Add Source (or Market) to add a repository URL or browse compatible repositories.",
            "Install extensions you trust and open Videos → Online to browse catalogs and episodes.",
            "CINOVA picks the best stream and lets you switch servers or open-as modes on the watch page.",
        ),
        tip = "Only add repositories and extensions from sources you trust.",
    ) { Flow("Add repo" to Icons.Default.Link, "Install extension" to Icons.Default.Extension, "Pick title" to Icons.Default.Search, "Watch" to Icons.Default.PlayArrow) },
    GuideChapter(
        "videos", Icons.Default.VideoLibrary, "Videos",
        "All device videos, YouTube, and online extension catalogs live inside the Videos tab.",
        listOf(
            "Open the Videos tab from the bottom bar (or the side rail on Android TV).",
            "Switch between Online, YouTube, Live TV, and On device using the source selector at the top.",
            "Tap any video to open the player with swipe gestures, subtitles, speed control, and picture-in-picture.",
        ),
    ) { Flow("Videos tab" to Icons.Default.VideoLibrary, "Pick source" to Icons.Default.SmartDisplay, "Watch" to Icons.Default.PlayArrow) },
    GuideChapter(
        "stream", Icons.Default.LiveTv, "IPTV & favourite channels",
        "Watch Live TV from M3U playlists or direct stream links, and save your favourite channels.",
        listOf(
            "Open Videos → Live TV and add an M3U playlist URL, local .m3u file, or pick a list from the Playlist Market.",
            "Tap the star icon on any channel tile to add or remove it from Favourites.",
            "Use the Favourites filter chip at the top of Live TV to view only your saved channels across restarts.",
            "Filter by language, category, or country, or search by channel name.",
        ),
        tip = "Each profile keeps its own favourite channels and pinned playlists.",
    ) { Flow("Add M3U" to Icons.Default.Link, "Star favourites" to Icons.Default.Star, "Filter & watch" to Icons.Default.LiveTv) },
    GuideChapter(
        "search", Icons.Default.Search, "Direct online search",
        "Find movies, series, anime, and channels across all installed sources in one tap.",
        listOf(
            "Tap the Search icon in the top bar from Home or Videos to open the online search screen directly.",
            "Type a title and filter results by source or category.",
            "Tap any result to open its details, episodes, and streams.",
        ),
    ) { Flow("Tap Search" to Icons.Default.Search, "Filter results" to Icons.Default.Tune, "Play" to Icons.Default.PlayArrow) },
    GuideChapter(
        "profiles", Icons.Default.Groups, "Profiles & switching profiles",
        "Keep watch history, Continue watching, My List, and IPTV favourites separate for each person.",
        listOf(
            "Open Settings → Profiles to create, rename, colour, or lock profiles with a PIN or device lock.",
            "Tap the colourful Sign out & switch profile button (and confirm) to return to the Who's watching? picker.",
        ),
    ) { Flow("Settings → Profiles" to Icons.Default.Groups, "Sign out & switch" to Icons.Default.Shield, "Pick profile" to Icons.Default.PlayArrow) },
    GuideChapter(
        "cast", Icons.Default.Cast, "Chromecast & TV casting",
        "Cast movies, series, subtitles, and IPTV streams to Chromecast or DLNA TVs on the same Wi-Fi.",
        listOf(
            "Tap the Cast button in the video player and choose your Chromecast or DLNA TV.",
            "Control play, pause, seek, volume, and subtitles from the player or notification bar.",
            "Casting continues reliably in the background even when your phone screen turns off.",
        ),
    ) { Flow("Tap Cast" to Icons.Default.Cast, "Pick TV" to Icons.Default.LiveTv, "Background play" to Icons.Default.PlayArrow) },
    GuideChapter(
        "settings", Icons.Default.Settings, "Settings & customization",
        "Tune playback, subtitles, DNS-over-HTTPS, downloads, themes, and app updates.",
        listOf(
            "Open Settings from the top-right gear icon (or bottom of the TV rail).",
            "Configure Video Player gestures/PiP, Network/DoH, Storage & Downloads, Profiles, and App Updates.",
        ),
    ) { Flow("Settings" to Icons.Default.Settings, "Player & Network" to Icons.Default.Tune, "Updates" to Icons.Default.SystemUpdate) },
    GuideChapter(
        "music", Icons.Default.MusicNote, "Music & Now Playing",
        "Everything on your phone plus YouTube Music, with lyrics, equalizer and a sleep timer.",
        listOf(
            "Open Music and tap any song. The music bar appears above the dock — tap it for Now Playing.",
            "In Now Playing use Lyrics, Up next and Info at the bottom. Tap a lyric line to jump to it.",
            "Tap the moon icon at the top to set a sleep timer (5 min to 1.5 h, or end of song).",
        ),
        tip = "The music fades out gently over the last 20 seconds of a sleep timer.",
    ) { Flow("Pick a song" to Icons.Default.MusicNote, "Music bar" to Icons.Default.PlayArrow, "Lyrics · EQ" to Icons.Default.Lyrics, "Sleep timer" to Icons.Default.Bedtime) },
    GuideChapter(
        "player", Icons.Default.TouchApp, "Video player gestures",
        "The player is controlled with simple swipes on the picture.",
        listOf(
            "Swipe up or down on the left side for brightness, on the right side for volume.",
            "Drag sideways to seek; double-tap the left or right side to jump 10 seconds.",
            "Swipe down from the middle to shrink the video (or leave fullscreen).",
        ),
    ) { GestureDiagram() },
    GuideChapter(
        "floating", Icons.Default.SmartDisplay, "Floating player & picture-in-picture",
        "Keep watching while you browse — just like YouTube.",
        listOf(
            "Press Back while a video plays: it pops out into picture-in-picture.",
            "Hold the player and swipe down: it shrinks into a small floating player inside CINOVA.",
            "Drag the floating player anywhere. Tap it to open it again, or tap × to close.",
            "Leave the app while playing and it continues in Android's picture-in-picture window.",
        ),
        tip = "Settings → Video Player → Back button lets you choose picture-in-picture, floating player or close.",
    ) { FloatingDiagram() },
    GuideChapter(
        "updates", Icons.Default.SystemUpdate, "Updates",
        "CINOVA updates itself from GitHub Releases. Every update is checked against the official signature.",
        listOf(
            "When an update is ready you'll see a card — tap Update and confirm the install.",
            "Settings → App Updates lets you check manually and choose the update channel.",
        ),
    ) { Flow("New release" to Icons.Default.SystemUpdate, "Verify signature" to Icons.Default.Shield, "Install" to Icons.Default.PlayArrow) },
)
