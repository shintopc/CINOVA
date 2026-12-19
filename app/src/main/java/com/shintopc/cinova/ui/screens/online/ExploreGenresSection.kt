/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.online

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineRow
import com.shintopc.cinova.ui.components.TsukiDialog
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.TextPrimary

private data class GenreCardSpec(
    val title: String,
    val keywords: List<String>,
)

private val PRIMARY_GENRES = listOf(
    GenreCardSpec("Action", listOf("action", "adventure", "war", "fight", "marvel", "hero")),
    GenreCardSpec("Comedy", listOf("comedy", "funny", "romcom", "sitcom", "humor")),
    GenreCardSpec("Drama", listOf("drama", "crime", "thriller", "mystery", "family")),
    GenreCardSpec("Sci-Fi", listOf("sci-fi", "scifi", "science fiction", "space", "future", "spider")),
)

private val ALL_GENRES = listOf(
    "Action", "Comedy", "Drama", "Sci-Fi", "Thriller", "Horror",
    "Romance", "Animation", "Anime", "Fantasy", "Crime", "Mystery",
    "Documentary", "Family", "Adventure",
)

/**
 * "Explore genres" 2x2 collage grid + "More genres" banner placed below Continue watching
 * in the Videos → Online UI.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExploreGenresSection(
    readyRows: List<Pair<String, List<OnlineRow>>>,
    fallbackItems: List<OnlineItem>,
    edgePadding: Dp,
    onSelectGenre: (String) -> Unit,
) {
    var showMoreDialog by remember { mutableStateOf(false) }

    val allPool = remember(readyRows, fallbackItems) {
        (readyRows.flatMap { (_, rows) -> rows.flatMap { it.items } } + fallbackItems)
            .filter { !it.posterUrl.isNullOrBlank() }
            .distinctBy { it.key }
    }

    fun postersFor(keywords: List<String>, offset: Int): List<OnlineItem?> {
        val matched = readyRows.flatMap { (_, rows) ->
            rows.filter { r -> keywords.any { k -> r.title.contains(k, ignoreCase = true) } }
                .flatMap { it.items }
        }.filter { !it.posterUrl.isNullOrBlank() }.distinctBy { it.key }

        val combined = (matched + allPool.drop(offset) + allPool).distinctBy { it.key }
        return List(3) { idx -> combined.getOrNull(idx) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = edgePadding, vertical = 10.dp)
            .testTag("online_explore_genres"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFFF472B6)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Explore genres",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        PRIMARY_GENRES.chunked(2).forEachIndexed { rowIdx, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                pair.forEachIndexed { colIdx, spec ->
                    val posters = remember(allPool, spec.title) {
                        postersFor(spec.keywords, offset = (rowIdx * 2 + colIdx) * 3)
                    }
                    GenreCollageCard(
                        title = spec.title,
                        posters = posters,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectGenre(spec.title) },
                    )
                }
            }
        }

        val morePosters = remember(allPool) {
            postersFor(listOf("trending", "popular", "top", "featured"), offset = 1)
        }
        MoreGenresBannerCard(
            posters = morePosters,
            onClick = { showMoreDialog = true },
        )
    }

    if (showMoreDialog) {
        TsukiDialog(
            onDismissRequest = { showMoreDialog = false },
            title = { Text("Explore genres") },
            text = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ALL_GENRES.forEach { genre ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                showMoreDialog = false
                                onSelectGenre(genre)
                            },
                            label = { Text(genre) },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoreDialog = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun GenreCollageCard(
    title: String,
    posters: List<OnlineItem?>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GlassFill,
        modifier = modifier
            .height(118.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("explore_genre_${title.lowercase()}"),
    ) {
        Box(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 6.dp, end = 6.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                posters.forEachIndexed { idx, item ->
                    val topPad = when (idx) {
                        0 -> 0.dp
                        1 -> 5.dp
                        else -> 11.dp
                    }
                    val bottomPad = when (idx) {
                        0 -> 6.dp
                        1 -> 2.dp
                        else -> 0.dp
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(top = topPad, bottom = bottomPad)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.25f)),
                    ) {
                        PosterImage(item?.posterUrl, item?.posterHeaders ?: emptyMap(), Modifier.fillMaxSize())
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.35f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
            )
            Text(
                text = title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 12.dp, bottom = 10.dp, end = 8.dp),
            )
        }
    }
}

@Composable
private fun MoreGenresBannerCard(
    posters: List<OnlineItem?>,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GlassFill,
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("explore_genre_more"),
    ) {
        Box(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                posters.forEachIndexed { idx, item ->
                    val topPad = if (idx == 0) 0.dp else if (idx == 1) 4.dp else 8.dp
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(top = topPad)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.25f)),
                    ) {
                        PosterImage(item?.posterUrl, item?.posterHeaders ?: emptyMap(), Modifier.fillMaxSize())
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f)),
            )
            Text(
                text = "More genres",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}
