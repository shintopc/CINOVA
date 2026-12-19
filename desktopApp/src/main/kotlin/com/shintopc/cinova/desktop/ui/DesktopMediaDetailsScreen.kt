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
import androidx.compose.material3.CircularProgressIndicator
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
import com.shintopc.cinova.desktop.components.ContentCarousel
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.components.LoadingShimmer
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.DesktopMediaDetailsController
import com.shintopc.cinova.desktop.state.DesktopMediaItem
import com.shintopc.cinova.desktop.state.MediaDetailsTarget
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.discovery.TmdbEpisodeDetail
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

    val isSeries = target.mediaType == CinovaMediaType.SERIES
    val movie = details.movieDetails
    val series = details.seriesDetails
    val title = movie?.title ?: series?.title ?: target.fallbackTitle.ifBlank { "Loading…" }
    val originalTitle = movie?.originalTitle ?: series?.originalTitle.orEmpty()
    val overview = movie?.overview ?: series?.overview.orEmpty()
    val posterUrl = movie?.posterUrl ?: series?.posterUrl ?: target.fallbackPosterUrl
    val backdropUrl = movie?.backdropUrl ?: series?.backdropUrl
    val rating = movie?.rating ?: series?.rating
    val dateText = movie?.releaseDate ?: series?.firstAirDate.orEmpty()
    val genres = movie?.genres ?: series?.genres.orEmpty()
    val cast = movie?.cast ?: series?.cast.orEmpty()
    val similar = movie?.similar ?: series?.similar.orEmpty()
    val recommendations = movie?.recommendations ?: series?.recommendations.orEmpty()
    var playError by remember(target) { mutableStateOf<String?>(null) }

    val cardItem = remember(target, title, posterUrl, dateText, rating) {
        DesktopMediaItem(
            id = target.stableMediaId,
            title = title,
            category = if (isSeries) "Series" else "Movie",
            year = dateText.take(4).toIntOrNull() ?: 0,
            rating = rating ?: "—",
            badge = if (isSeries) "TV" else "HD",
            accent = if (isSeries) Color(0xFF2D8CFF) else CinovaColors.OrangePrimary,
            posterUrl = posterUrl,
        )
    }
    val inWatchlist = lib.isInWatchlist(cardItem)
    val movieResumeMs = if (!isSeries) lib.resumePositionFor("tmdb", target.stableMediaId) else 0L
    val seriesLastEntry = if (isSeries) lib.historyEntryFor("tmdb", target.stableMediaId) else null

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
                            if (dateText.isNotBlank()) add(dateText.take(4))
                            movie?.runtimeMinutes?.let { add("${it}m") }
                            series?.numberOfSeasons?.takeIf { it > 0 }?.let { add("$it Season${if (it == 1) "" else "s"}") }
                            series?.numberOfEpisodes?.takeIf { it > 0 }?.let { add("$it Episodes") }
                            series?.status?.takeIf { it.isNotBlank() }?.let { add(it) }
                            movie?.certification?.takeIf { it.isNotBlank() }?.let { add(it) }
                            rating?.let { add("★ $it") }
                            if (isSeries) add("SERIES") else add("MOVIE")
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

                        if (details.isLoadingDetails) {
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
                                                it.seasonNumber == lastParsed.second && it.episodeNumber == lastParsed.third
                                            }
                                        } else {
                                            details.episodes.firstOrNull()
                                        }
                                        if (targetEp != null) details.findEpisodeStreams(targetEp)
                                        else if (lastParsed != null) {
                                            details.findEpisodeStreams(
                                                TmdbEpisodeDetail(
                                                    seasonNumber = lastParsed.second,
                                                    episodeNumber = lastParsed.third,
                                                    name = seriesLastEntry?.episodeLabel ?: "Episode ${lastParsed.third}",
                                                ),
                                            )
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
                        movie?.productionCompanies?.takeIf { it.isNotEmpty() }?.let { companies ->
                            Text(
                                text = "Production: ${companies.take(4).joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = CinovaColors.TextTertiary,
                            )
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
                                            val resumeMs = lib.resumePositionFor("tmdb", epData)
                                            val meta = PlaybackMetadata(
                                                title = title,
                                                subtitle = "",
                                                logoUrl = posterUrl,
                                                isLive = false,
                                                contentType = if (group.isEpisode) "TvSeries" else "Movie",
                                                mediaApi = "tmdb",
                                                mediaId = target.stableMediaId,
                                                episodeData = epData,
                                                episodeLabel = epLabel,
                                                isEpisode = group.isEpisode,
                                                resumePositionMs = resumeMs,
                                            )
                                            scope.launch {
                                                val err = state.resolveAndPlayStream(stream, title, metadataOverride = meta)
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

        // TV Series Season Selector & Episode Browser
        if (isSeries && series != null && series.seasons.isNotEmpty()) {
            item("seasons_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Seasons", style = MaterialTheme.typography.titleLarge, color = CinovaColors.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(series.seasons, key = { it.seasonNumber }) { s ->
                            val selected = details.selectedSeasonNumber == s.seasonNumber
                            val label = if (s.seasonNumber == 0) "${s.name} (${s.episodeCount})" else "Season ${s.seasonNumber} (${s.episodeCount})"
                            FilterChip(
                                selected = selected,
                                onClick = { details.selectSeason(s.seasonNumber) },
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

            if (details.isLoadingSeason) {
                item("season_loading") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = CinovaColors.OrangePrimary)
                        Text("Loading episodes…", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            details.seasonError?.let { err ->
                item("season_error") {
                    Text(err, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
                }
            }

            items(details.episodes, key = { "${it.seasonNumber}:${it.episodeNumber}" }) { ep ->
                val epData = "${target.stableMediaId}:s${ep.seasonNumber}:e${ep.episodeNumber}"
                val progress = lib.progressFor("tmdb", epData)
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
                            url = ep.stillUrl ?: backdropUrl ?: posterUrl,
                            contentDescription = ep.name,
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
                                text = "E${ep.episodeNumber} · ${ep.name}",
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
                        Text(
                            text = listOfNotNull(
                                ep.airDate.takeIf { it.isNotBlank() },
                                ep.runtimeMinutes?.let { "${it}m" },
                                ep.rating?.let { "★ $it" },
                            ).joinToString(" · "),
                            color = CinovaColors.TextTertiary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (ep.overview.isNotBlank()) {
                            Text(
                                text = ep.overview,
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
                                        lib.markEpisodeUnwatched(target.stableMediaId, ep.seasonNumber, ep.episodeNumber)
                                    } else {
                                        lib.markEpisodeWatched(target.stableMediaId, title, posterUrl, ep.seasonNumber, ep.episodeNumber, ep.runtimeMinutes)
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }

        // Cast row
        if (cast.isNotEmpty()) {
            item("cast") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Cast", style = MaterialTheme.typography.titleLarge, color = CinovaColors.TextPrimary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(cast, key = { "${it.name}:${it.character}" }) { member ->
                            Column(
                                modifier = Modifier
                                    .width(128.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CinovaColors.Surface)
                                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                            ) {
                                Text(member.name, color = CinovaColors.TextPrimary, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (member.character.isNotBlank()) {
                                    Text(member.character, color = CinovaColors.TextTertiary, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Similar & Recommendations
        if (similar.isNotEmpty()) {
            item("similar") {
                val cards = with(state.tmdb) { similar.map { it.toDesktopCard() } }
                ContentCarousel("Similar Titles", "More like $title", cards, state::openDetails, animationsEnabled = state.uiPrefs.animationsEnabled)
            }
        }
        if (recommendations.isNotEmpty()) {
            item("recommendations") {
                val cards = with(state.tmdb) { recommendations.map { it.toDesktopCard() } }
                ContentCarousel("Recommended", "Based on $title", cards, state::openDetails, animationsEnabled = state.uiPrefs.animationsEnabled)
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
