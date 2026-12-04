/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.video

import com.shintopc.cinova.ui.components.TsukiDialog
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.player.PlayerSettings
import com.shintopc.cinova.subtitles.LocalSubtitle
import com.shintopc.cinova.subtitles.MovieHash
import com.shintopc.cinova.subtitles.MovieHasher
import com.shintopc.cinova.subtitles.OnlineSubtitle
import com.shintopc.cinova.subtitles.OpenSubtitlesProvider
import com.shintopc.cinova.subtitles.SUBTITLE_LANGUAGES
import com.shintopc.cinova.subtitles.cleanQuery
import com.shintopc.cinova.ui.theme.DarkSurface
import com.shintopc.cinova.ui.theme.DarkSurfaceContainerHigh
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Search & download subtitles from OpenSubtitles (title + file-hash matching). */
@Composable
fun OnlineSubtitleDialog(
    videoTitle: String,
    videoUri: String,
    onLoaded: (LocalSubtitle) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val provider = remember { OpenSubtitlesProvider() }
    val sites = remember(context) {
        com.shintopc.cinova.online.OnlineSettings.init(context)
        listOf(com.shintopc.cinova.online.subtitles.SubDL.NAME, com.shintopc.cinova.online.subtitles.SubSource.NAME)
            .map { com.shintopc.cinova.subtitles.SubtitleSitesProvider(context.applicationContext, it) }.filter { it.available() }
    }
    remember(context) { PlayerSettings.init(context); PlayerSettings }
    val savedLang by PlayerSettings.subtitleLanguage.collectAsState()
    var language by remember { mutableStateOf(savedLang) }
    var query by remember { mutableStateOf(cleanQuery(videoTitle)) }
    var hash by remember { mutableStateOf<MovieHash?>(null) }
    var loading by remember { mutableStateOf(false) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<OnlineSubtitle>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }

    fun search() {
        if (loading) return
        loading = true; error = null
        scope.launch {
            runCatching {
                if (hash == null) hash = MovieHasher.compute(context, Uri.parse(videoUri))
                val main = runCatching { provider.search(query, language, hash) }
                val h = hash
                val extra = kotlinx.coroutines.coroutineScope {
                    sites.map { p -> async { runCatching { p.search(query, language, h) }.getOrDefault(emptyList()) } }.map { it.await() }
                }
                val all = listOf(main.getOrDefault(emptyList())) + extra
                if (all.all { it.isEmpty() }) main.getOrThrow()
                val merged = mutableListOf<OnlineSubtitle>()
                for (i in 0 until (all.maxOfOrNull { it.size } ?: 0)) all.forEach { l -> l.getOrNull(i)?.let(merged::add) }
                merged.sortedByDescending { it.hashMatch }
            }.onSuccess { results = it }.onFailure { error = com.shintopc.cinova.online.OnlineErrors.friendly(it, "Subtitle search failed. Try again.") }
            loading = false; searched = true
        }
    }

    LaunchedEffect(Unit) { search() }

    TsukiDialog(
        onDismissRequest = onDismiss,
        containerColor = DarkSurface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("Online subtitles", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Movie or episode name") },
                    trailingIcon = {
                        IconButton(onClick = { search() }) { Icon(Icons.Default.Search, "Search", tint = SpotifyGreen) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SpotifyGreen, focusedLabelColor = SpotifyGreen),
                    modifier = Modifier.fillMaxWidth().testTag("subtitle_query"),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SUBTITLE_LANGUAGES, key = { it.code3 }) { lang ->
                        FilterChip(
                            selected = lang.code3 == language,
                            onClick = {
                                language = lang.code3
                                PlayerSettings.setSubtitleLanguage(context, lang.code3)
                                search()
                            },
                            label = { Text(lang.name, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SpotifyGreen, selectedLabelColor = OnAccent,
                            ),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 340.dp)) {
                    when {
                        loading -> CircularProgressIndicator(color = SpotifyGreen, modifier = Modifier.align(Alignment.Center))
                        error != null -> Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center))
                        searched && results.isEmpty() -> Text(
                            "No subtitles found. Try a shorter title or another language.",
                            color = TextSecondary, modifier = Modifier.align(Alignment.Center),
                        )
                        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(results, key = { "${it.provider}_${it.id}" }) { sub ->
                                SubtitleResultRow(sub, downloading = downloadingId == sub.id) {
                                    if (downloadingId != null) return@SubtitleResultRow
                                    downloadingId = sub.id
                                    scope.launch {
                                        runCatching { (sites.firstOrNull { it.name == sub.provider } ?: provider).download(context, sub) }
                                            .onSuccess { onLoaded(it) }
                                            .onFailure { error = com.shintopc.cinova.online.OnlineErrors.friendly(it, "Couldn't download that subtitle.") }
                                        downloadingId = null
                                    }
                                }
                            }
                        }
                    }
                }
                Text("Sources: " + (listOf("OpenSubtitles.org") + sites.map { it.name }).joinToString(", ") +
                    if (sites.isEmpty()) " (add free SubDL / SubSource keys in Settings for more)" else "", color = TextSecondary, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = SpotifyGreen) } },
    )
}

@Composable
private fun SubtitleResultRow(sub: OnlineSubtitle, downloading: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = DarkSurfaceContainerHigh,
        border = if (sub.hashMatch) BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)) else null,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(sub.release.ifBlank { sub.fileName }, color = TextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (sub.hashMatch) {
                        Icon(Icons.Default.Verified, null, tint = SpotifyGreen, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Exact match · ", color = SpotifyGreen, fontSize = 11.sp)
                    }
                    Text(listOfNotNull(sub.provider, sub.language, sub.format.uppercase().takeIf { sub.provider == "OpenSubtitles" }, "${sub.downloads} downloads".takeIf { sub.downloads > 0 }).joinToString(" · "), color = TextSecondary, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.width(8.dp))
            if (downloading) CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            else Icon(Icons.Default.CloudDownload, "Download", tint = SpotifyGreen, modifier = Modifier.size(22.dp))
        }
    }
}
