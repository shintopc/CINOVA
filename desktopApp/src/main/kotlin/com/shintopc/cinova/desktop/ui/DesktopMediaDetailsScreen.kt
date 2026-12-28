package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.components.LoadingShimmer
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.DesktopMediaDetailsController
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.model.CinovaEpisode
import com.shintopc.cinova.sources.model.CinovaMediaType
import kotlinx.coroutines.launch

@Composable
fun DesktopMediaDetailsScreen(state: DesktopAppState) {
    val details = state.mediaDetails
    val lib = state.library
    val scope = rememberCoroutineScope()
    val target = details.target

    if (target == null) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("No title selected.", color = CinovaColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                GlassButton(onClick = state::navigateBack) {
                    Text("Back", color = CinovaColors.TextPrimary)
                }
            }
        }
        return
    }

    val media = details.resolvedMedia ?: target.primaryMedia
    val meta = media?.metadata
    val isSeries = target.mediaType == CinovaMediaType.SERIES || target.mediaType == CinovaMediaType.ANIME
    val title = meta?.title?.ifBlank { target.fallbackTitle } ?: target.fallbackTitle.ifBlank { "Untitled" }
    val originalTitle = meta?.originalTitle ?: target.originalTitle.orEmpty()
    val overview = meta?.description?.ifBlank { target.fallbackDescription } ?: target.fallbackDescription
    val posterUrl = meta?.posterUrl ?: target.fallbackPosterUrl
    val backdropUrl = meta?.backdropUrl
    val rating = meta?.rating ?: target.rating
    val year = meta?.year ?: target.year
    val genres = meta?.genres?.ifEmpty { target.genres } ?: target.genres
    val cast = meta?.cast.orEmpty()
    val language = meta?.language ?: target.language
    val mediaApi = media?.ecosystem?.name?.lowercase() ?: if (target.stableMediaId.startsWith("tmdb:")) "tmdb" else "cinova"
    var playError by remember(target) { mutableStateOf<String?>(null) }

    val cardItem = remember(target, title, posterUrl, year, rating, media) {
        DesktopMediaItem(
            id = target.stableMediaId,
            title = title,
            category = when (target.mediaType) {
                CinovaMediaType.SERIES -> "Series"
                CinovaMediaType.ANIME -> "Anime"
                else -> "Movie"
            },
            year = year ?: 0,
            rating = rating ?: "—",
            badge = if (isSeries) "TV" else (media?.ecosystem?.label?.uppercase()?.take(8) ?: "HD"),
            accent = if (isSeries) Color(0xFF2D8CFF) else CinovaColors.OrangePrimary,
            description = overview,
            posterUrl = posterUrl,
            sourceId = media?.sourceId,
            ecosystem = media?.ecosystem,
            mediaRef = media,
        )
    }
    val inWatchlist = lib.isInWatchlist(cardItem)
    val movieResumeMs = if (!isSeries) {
        lib.resumePositionFor(mediaApi, target.stableMediaId).takeIf { it > 0L }
            ?: lib.resumePositionFor("tmdb", target.stableMediaId)
    } else 0L
    val seriesLastEntry = if (isSeries) lib.historyEntryFor(mediaApi, target.stableMediaId) else null

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item("back_row") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassButton(onClick = state::navigateBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CinovaColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Back", color = CinovaColors.TextPrimary)
                }
                details.detailsError?.let {
                    Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        item("hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CinovaColors.Surface)
                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(18.dp)),
            ) {
                CachedRemoteImage(
                    url = backdropUrl ?: posterUrl,
                    contentDescription = title,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xF20C0D10),
                                    Color(0xD90C0D10),
                                    Color(0x660C0D10),
                                ),
                            ),
                        ),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .width(170.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(CinovaColors.SurfaceElevated)
                            .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp)),
                    ) {
                        CachedRemoteImage(
                            url = posterUrl,
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineLarge,
                            color = CinovaColors.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (originalTitle.isNotBlank() && !originalTitle.equals(title, ignoreCase = true)) {
                            Text(originalTitle, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextTertiary)
                        }

                        val metaChips = buildList {
                            year?.let { add(it.toString()) }
                            rating?.let { add("★ $it") }
                            language?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
                            media?.ecosystem?.label?.let { add(it) }
                            val altCount = (media?.alternateSources ?: target.alternateSources).size
                            if (altCount > 1) add("$altCount Providers")
                            if (details.seasons.isNotEmpty()) add("${details.seasons.size} Season${if (details.seasons.size == 1) "" else "s"}")
                            add(target.mediaType.name)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            metaChips.forEach { badge ->
                                Text(
                                    text = badge,
                                    color = CinovaColors.TextPrimary,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(CinovaColors.SurfaceElevated.copy(alpha = 0.85f))
                                        .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }

                        if (genres.isNotEmpty()) {
                            Text(
                                text = genres.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = CinovaColors.OrangeSecondary,
                            )
                        }

                        if (details.isLoadingDetails && overview.isBlank()) {
                            LoadingShimmer(modifier = Modifier.fillMaxWidth(0.75f).height(18.dp))
                        } else if (overview.isNotBlank()) {
                            Text(
                                text = overview,
                                style = MaterialTheme.typography.bodyMedium,
                                color = CinovaColors.TextSecondary,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!isSeries) {
                                GlassButton(
                                    onClick = { details.findMovieStreams() },
                                    primary = true,
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (movieResumeMs > 0L) "Resume · Find Streams" else "Find Streams",
                                        color = Color(0xFF0C0D10),
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                GlassButton(
                                    onClick = {
                                        val lastParsed = DesktopMediaDetailsController.parseEpisodeData(seriesLastEntry?.episodeData)
                                        val targetEp = if (lastParsed != null) {
                                            details.episodes.firstOrNull {
                                                it.seasonNumber == lastParsed.second && it.number == lastParsed.third
                                            }
                                        } else {
                                            details.episodes.firstOrNull()
                                        }
                                        if (targetEp != null) {
                                            details.findEpisodeStreams(targetEp)
                                        } else if (lastParsed != null) {
                                            details.findEpisodeStreams(
                                                CinovaEpisode(
                                                    id = target.stableMediaId,
                                                    number = lastParsed.third,
                                                    seasonNumber = lastParsed.second,
                                                    title = seriesLastEntry?.episodeLabel ?: "Episode ${lastParsed.third}",
                                                ),
                                            )
                                        } else {
                                            details.findMovieStreams()
                                        }
                                    },
                                    primary = true,
                                ) {
                                    Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    val label = seriesLastEntry?.episodeLabel?.let { "Resume $it" } ?: "Find Streams"
                                    Text(label, color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                }
                            }
                            GlassButton(onClick = { lib.toggleWatchlist(cardItem) }) {
                                Icon(
                                    imageVector = if (inWatchlist) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = null,
                                    tint = if (inWatchlist) CinovaColors.OrangeSecondary else CinovaColors.TextPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (inWatchlist) "In Watchlist" else "+ Watchlist",
                                    color = CinovaColors.TextPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Progressive Source Discovery Results Panel
        details.activeStreamGroup?.let { group ->
            item("streams_panel") {
                GlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    elevated = true,
                    borderColor = CinovaColors.OrangePrimary.copy(alpha = 0.45f),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Sources for ${group.queryLabel}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = CinovaColors.TextPrimary,
                                )
                                Text(
                                    text = "${details.discoveredStreams.size} stream(s)" +
                                        if (details.isSearchingStreams) " · searching…" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.TextSecondary,
                                )
                            }
                            if (details.isSearchingStreams) {
                                GlassButton(onClick = details::cancelStreams) {
                                    Text("Cancel", color = CinovaColors.TextPrimary)
                                }
                            } else {
                                GlassButton(onClick = details::retryStreams) {
                                    Icon(Icons.Default.Refresh, null, tint = CinovaColors.TextPrimary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Retry", color = CinovaColors.TextPrimary)
                                }
                            }
                            IconButton(onClick = details::clearStreams) {
                                Icon(Icons.Default.Close, contentDescription = "Close sources", tint = CinovaColors.TextSecondary)
                            }
                        }

                        if (details.isSearchingStreams) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
                        }

                        playError?.let {
                            Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
                        }

                        if (details.streamErrors.isNotEmpty()) {
                            Text(
                                text = "Provider errors: " + details.streamErrors.joinToString(" · ") { "${it.ecosystem.label}: ${it.message}" },
                                color = Color(0xFFFF6B6B),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (details.discoveredStreams.isEmpty() && !details.isSearchingStreams) {
                            Text(
                                text = details.streamStatusMessage ?: "No streams returned.",
                                color = CinovaColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            details.discoveredStreams.forEach { stream ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(CinovaColors.SurfaceElevated)
                                        .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = stream.sourceName,
                                            color = CinovaColors.TextPrimary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = listOfNotNull(
                                                stream.ecosystem.label,
                                                stream.quality.takeIf { it.isNotBlank() },
                                                stream.format.takeIf { it.isNotBlank() },
                                                stream.language?.takeIf { it.isNotBlank() },
                                            ).joinToString(" · "),
                                            color = CinovaColors.TextSecondary,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    GlassButton(
                                        onClick = {
                                            playError = null
                                            val epData = if (group.isEpisode && group.seasonNumber != null && group.episodeNumber != null) {
                                                "${target.stableMediaId}:s${group.seasonNumber}:e${group.episodeNumber}"
                                            } else {
                                                target.stableMediaId
                                            }
                                            val epLabel = if (group.isEpisode && group.seasonNumber != null && group.episodeNumber != null) {
                                                "S${group.seasonNumber} E${group.episodeNumber}"
                                            } else {
                                                null
                                            }
                                            val resumeMs = lib.resumePositionFor(mediaApi, epData)
                                            val metaData = PlaybackMetadata(
                                                title = title,
                                                subtitle = "",
                                                logoUrl = posterUrl,
                                                isLive = false,
                                                contentType = if (group.isEpisode) "TvSeries" else "Movie",
                                                mediaApi = mediaApi,
                                                mediaId = target.stableMediaId,
                                                episodeData = epData,
                                                episodeLabel = epLabel,
                                                isEpisode = group.isEpisode,
                                                resumePositionMs = resumeMs,
                                            )
                                            scope.launch {
                                                val err = state.resolveAndPlayStream(stream, title, metadataOverride = metaData)
                                                if (err != null) playError = err
                                            }
                                        },
                                        primary = true,
                                    ) {
                                        Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Play", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Provider-supplied Seasons & Episodes
        if (isSeries && details.seasons.isNotEmpty()) {
            item("seasons_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Seasons", style = MaterialTheme.typography.titleLarge, color = CinovaColors.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(details.seasons, key = { it.number }) { s ->
                            val selected = details.selectedSeasonNumber == s.number
                            val label = "${s.name} (${s.episodes.size})"
                            FilterChip(
                                selected = selected,
                                onClick = { details.selectSeason(s.number) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.24f),
                                    selectedLabelColor = CinovaColors.OrangeSecondary,
                                    labelColor = CinovaColors.TextSecondary,
                                ),
                            )
                        }
                    }
                }
            }

            items(details.episodes, key = { "${it.seasonNumber}:${it.number}:${it.id}" }) { ep ->
                val epData = "${target.stableMediaId}:s${ep.seasonNumber}:e${ep.number}"
                val progress = lib.progressFor(mediaApi, epData)
                val watched = progress?.finished == true
                val frac = progress?.fraction ?: 0f

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CinovaColors.Surface)
                        .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(144.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CinovaColors.SurfaceElevated),
                    ) {
                        CachedRemoteImage(
                            url = ep.posterUrl ?: backdropUrl ?: posterUrl,
                            contentDescription = ep.title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                        if (frac > 0f && !watched) {
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                                color = CinovaColors.OrangePrimary,
                                trackColor = Color(0x99000000),
                            )
                        }
                    }

                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "E${ep.number} · ${ep.title}",
                                color = CinovaColors.TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (watched) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "Watched", tint = CinovaColors.OrangeSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (ep.description.isNotBlank()) {
                            Text(
                                text = ep.description,
                                color = CinovaColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlassButton(onClick = { details.findEpisodeStreams(ep) }, primary = true) {
                            Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (frac > 0f && !watched) "Resume" else "Find Streams",
                                color = Color(0xFF0C0D10),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                            )
                        }
                        Text(
                            text = if (watched) "Mark unwatched" else "Mark watched",
                            color = CinovaColors.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (watched) {
                                        lib.markEpisodeUnwatched(target.stableMediaId, ep.seasonNumber, ep.number, api = mediaApi)
                                    } else {
                                        lib.markEpisodeWatched(target.stableMediaId, title, posterUrl, ep.seasonNumber, ep.number, api = mediaApi)
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // Cast row (when supplied by provider metadata)
        if (cast.isNotEmpty()) {
            item("cast") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cast", style = MaterialTheme.typography.titleLarge, color = CinovaColors.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(cast, key = { it }) { member ->
                            Column(
                                modifier = Modifier
                                    .width(128.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CinovaColors.Surface)
                                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            ) {
                                Text(member, color = CinovaColors.TextPrimary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        item("bottom_space") { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun CachedRemoteImage(
    url: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(DesktopNetwork.imageCache.peek(url)) }
    LaunchedEffect(url) {
        if (!url.isNullOrBlank() && bitmap == null) {
            bitmap = DesktopNetwork.imageCache.load(url)
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = contentDescription, modifier = modifier, contentScale = contentScale)
    }
}
