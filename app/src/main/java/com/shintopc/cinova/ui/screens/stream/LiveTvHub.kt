/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.stream

import com.shintopc.cinova.ui.feed.feedCard
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shintopc.cinova.stream.StreamRequest
import com.shintopc.cinova.ui.theme.BrandAmber
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.MtPalette
import com.shintopc.cinova.ui.theme.SparkCyan
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary

/*
 * Round 8 — Live TV home.
 *
 * Before: the page opened on a URL form and a list of playlist *cards*; the channels of the
 * default playlist were two taps away (open the card → its own page). Now Live TV starts with the
 * channels themselves as a logo grid.
 *
 * NBUG-15 (ADR-028): the feed is one list merged from every enabled playlist and grouped by category
 * (stream/LiveChannelFeed); a Filter button ("Show videos from") picks a playlist; every tool sits in
 * one Tools modal, and playlists are managed on their own page (LiveTvChrome.kt).
 */

/** Channels of one playlist as the hub sees them. */
@Immutable
internal data class LiveLoad(val loading: Boolean = true, val channels: List<StreamRequest> = emptyList(), val error: String? = null)

/** R15: Live TV channel lists for the process (see StreamScreen.loadLive and ui/feed/LiveFeed.kt). */
internal object LiveTvMemory {
    val loads = androidx.compose.runtime.mutableStateMapOf<String, LiveLoad>()
    val stamps = HashMap<String, Long>()
    val gen = HashMap<String, Int>()
}

/** One shortcut tile in the Live TV "Tools" grid. */
@Immutable
internal data class LiveTool(val tag: String, val title: String, val status: String, val icon: ImageVector, val hue: Color, val onClick: () -> Unit)

/** Stable per-playlist colour for its avatar. */
internal fun liveHue(name: String): Color {
    val hues = listOf(0xFFD9668A, 0xFFD9553F, 0xFF8F6CC9, 0xFFE0A030, 0xFF4FA87A, 0xFF4C8FD6, 0xFF5866C2, 0xFF3E9E94)
    return Color(hues[(name.hashCode() and 0x7fffffff) % hues.size])
}

/** Scoped pure Gold & Black theme tokens for Live TV (soft gold top glow, gold borders, high-contrast text). */
internal object LiveTvTheme {
    val bgTop = Color(0xFF261C0A)
    val bgMid = Color(0xFF0C0A07)
    val bgBottom = Color(0xFF050507)
    val cardSurface = Color(0xFF14110C)
    val gold = BrandGold
    val amber = BrandAmber
    val goldBright = SparkCyan
    val goldBorder = BrandGold.copy(alpha = 0.24f)
    val goldBorderSubtle = BrandGold.copy(alpha = 0.14f)
    val goldChipTint = BrandGold.copy(alpha = 0.18f)
    val textPrimary = Color(0xFFFAF5EA)
    val textSecondary = Color(0xFFD6CEBE)
    val textMuted = Color(0xFFB5AC99)
    val onGold = Color(0xFF120D05)
    val backdropBrush = Brush.verticalGradient(listOf(bgTop, bgMid, bgBottom))
    val goldGradient = Brush.horizontalGradient(listOf(gold, amber))

    fun palette(base: MtPalette): MtPalette = base.copy(
        isDark = true,
        accent = gold,
        accentBright = goldBright,
        accent2 = amber,
        onAccent = onGold,
        background = bgBottom,
        surface = Color(0xFF120F0A),
        surfaceContainer = Color(0xFF0E0C08),
        surfaceContainerHigh = Color(0xFF1B160E),
        surfaceVariant = Color(0xFF261F14),
        outline = Color(0xFF5C4823),
        outlineVariant = Color(0xFF362A14),
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        textTertiary = textMuted,
        bgTop = bgTop,
        bgMid = bgMid,
        bgBottom = bgBottom,
        glass = cardSurface,
        chipSelected = gold,
        onChipSelected = onGold,
    )
}

/** One channel: logo on a dark gold-bordered tile (logos are fitted, never cropped), a gold live dot and the name. */
@Composable
internal fun LiveChannelTile(
    ch: StreamRequest,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "live_channel",
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val borderColor = if (focused) LiveTvTheme.goldBright else LiveTvTheme.goldBorder
    val borderWidth = if (focused) 1.5.dp else 1.dp
    Column(
        modifier.clip(RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClickLabel = "Play ${ch.displayTitle}", onClick = onClick)
            .padding(bottom = 6.dp).testTag(tag).feedCard("live", ch.url),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 11f).clip(RoundedCornerShape(16.dp))
                .background(LiveTvTheme.cardSurface)
                .border(borderWidth, borderColor, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ch.displayTitle.trim().take(2).uppercase(),
                color = LiveTvTheme.gold.copy(alpha = 0.78f),
                fontWeight = FontWeight.Black, fontSize = 18.sp, maxLines = 1,
            )
            if (!ch.logoUrl.isNullOrBlank()) AsyncImage(
                model = ch.logoUrl, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
            )
            Row(
                Modifier.align(Alignment.TopStart).padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xCC0D0A05))
                    .border(0.5.dp, LiveTvTheme.goldBorderSubtle, RoundedCornerShape(6.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(LiveTvTheme.gold))
                Spacer(Modifier.width(3.dp))
                Text("LIVE", color = LiveTvTheme.textPrimary, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, lineHeight = 10.sp)
            }
            if (onToggleFavorite != null) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC0D0A05))
                        .border(0.5.dp, LiveTvTheme.goldBorderSubtle, CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (isFavorite) "Remove ${ch.displayTitle} from favourites" else "Add ${ch.displayTitle} to favourites",
                            onClick = onToggleFavorite,
                        )
                        .testTag("${tag}_fav"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = if (isFavorite) "Remove from favourites" else "Add to favourites",
                        tint = if (isFavorite) LiveTvTheme.gold else LiveTvTheme.textPrimary.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(ch.displayTitle, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text(ch.group?.takeIf { it.isNotBlank() } ?: " ", color = TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/**
 * NB15D-2 (ADR-027): "Recently played" row on the Live TV feed — channels played from Live TV lists,
 * newest first, at most [MAX_RECENT_ROW]. Play Link streams never appear here.
 */
@Composable
internal fun LiveRecentRow(recent: List<StreamRequest>, onPlay: (StreamRequest) -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("live_recent_row")) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(20.dp).clip(RoundedCornerShape(2.dp)).background(LiveTvTheme.goldGradient))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Recently played", color = TextPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1)
                Text("${recent.size.coerceAtMost(MAX_RECENT_ROW)} channels", color = TextTertiary, fontSize = 11.sp, maxLines = 1)
            }
            Text(
                "Clear", color = LiveTvTheme.gold, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Clear recently played", onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 6.dp).testTag("live_recent_clear"),
            )
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(end = 4.dp)) {
            items(recent.take(MAX_RECENT_ROW), key = { "recent_" + it.url }) { ch ->
                LiveChannelTile(ch, onClick = { onPlay(ch) }, modifier = Modifier.width(128.dp), tag = "live_recent_channel")
            }
        }
    }
}

internal const val MAX_RECENT_ROW = 20

@Composable
internal fun LiveTileSkeleton(modifier: Modifier) {
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 11f).clip(RoundedCornerShape(16.dp))
                .background(LiveTvTheme.cardSurface)
                .border(1.dp, LiveTvTheme.goldBorderSubtle, RoundedCornerShape(16.dp)),
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.7f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(LiveTvTheme.cardSurface))
    }
}

@Composable
internal fun LiveProblem(message: String, actionLabel: String = "Retry", onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp))
            .background(LiveTvTheme.cardSurface)
            .border(1.dp, LiveTvTheme.goldBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp).testTag("live_problem"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(actionLabel, color = LiveTvTheme.gold, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onRetry).padding(horizontal = 12.dp, vertical = 10.dp))
    }
}

/** The organised Live TV tools: a 4-column grid of small seals with a name and a status. */
@Composable
internal fun LiveToolsGrid(tools: List<LiveTool>, columns: Int = 4) {
    Column(Modifier.fillMaxWidth().testTag("live_tools"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tools.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button, onClickLabel = t.title, onClick = t.onClick)
                            .semantics(mergeDescendants = true) { contentDescription = "${t.title}, ${t.status}" }
                            .padding(vertical = 4.dp).testTag(t.tag),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(50.dp).clip(RoundedCornerShape(17.dp)).background(Brush.linearGradient(listOf(t.hue, t.hue.copy(alpha = 0.72f)))),
                            contentAlignment = Alignment.Center,
                        ) { Icon(t.icon, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                        Spacer(Modifier.height(6.dp))
                        Text(t.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        Text(t.status, color = TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** LIVE-1: the countries picked lately on Live TV, newest first (at most 5). Call off the main thread. */
internal object LiveCountryRecent {
    private const val PREFS = "live_tv"
    private const val KEY = "country_recent"
    private const val MAX = 5

    fun read(ctx: android.content.Context): List<String> =
        ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getString(KEY, null)
            ?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun add(ctx: android.content.Context, key: String) {
        val next = (listOf(key) + read(ctx).filterNot { it.equals(key, ignoreCase = true) }).take(MAX)
        ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString("\n")).apply()
    }
}
