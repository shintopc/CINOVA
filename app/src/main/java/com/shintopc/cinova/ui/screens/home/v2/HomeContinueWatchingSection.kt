/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shintopc.cinova.data.model.AudioTrack
import com.shintopc.cinova.ui.components.KanjiMark
import com.shintopc.cinova.ui.components.TrackArtwork
import com.shintopc.cinova.ui.components.a11yLabel
import com.shintopc.cinova.ui.screens.home.ResumeVideo
import com.shintopc.cinova.ui.screens.home.tileFill
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette

/**
 * Adaptive Continue Watching section for Home UI 2.0.
 * Preserves video resume (`home_continue_video`, `home_continue_video_play`),
 * audio resume (`continueTrack`), progress bars, and existing callbacks.
 */
@Composable
fun HomeContinueWatchingSection(
    spec: HomeLayoutSpec,
    resumeVideo: ResumeVideo?,
    onOpenVideosFallback: () -> Unit,
    continueTrack: AudioTrack?,
    isPlaying: Boolean,
    audioProgress: () -> Float,
    onResumeTrack: (AudioTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenMusicFallback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showAudioCard = continueTrack != null
    if (spec.isWide && showAudioCard) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
        ) {
            VideoContinueCard(
                resumeVideo = resumeVideo,
                onOpenVideosFallback = onOpenVideosFallback,
                modifier = Modifier.weight(1f),
            )
            AudioContinueCard(
                track = continueTrack,
                isPlaying = isPlaying,
                progress = audioProgress,
                onCardClick = { if (isPlaying) onOpenNowPlaying() else onResumeTrack(continueTrack) },
                onPlayClick = { if (isPlaying) onTogglePlayPause() else onResumeTrack(continueTrack) },
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            VideoContinueCard(
                resumeVideo = resumeVideo,
                onOpenVideosFallback = onOpenVideosFallback,
                modifier = Modifier.fillMaxWidth(),
            )
            if (showAudioCard) {
                AudioContinueCard(
                    track = continueTrack,
                    isPlaying = isPlaying,
                    progress = audioProgress,
                    onCardClick = { if (isPlaying) onOpenNowPlaying() else onResumeTrack(continueTrack) },
                    onPlayClick = { if (isPlaying) onTogglePlayPause() else onResumeTrack(continueTrack) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun VideoContinueCard(
    resumeVideo: ResumeVideo?,
    onOpenVideosFallback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val action = resumeVideo?.onClick ?: onOpenVideosFallback
    ContinueCardFrame(
        modifier = modifier,
        tag = "home_continue_video",
        eyebrow = "Video · last watched",
        title = resumeVideo?.title ?: "Nothing yet",
        subtitle = resumeVideo?.subtitle ?: "Watch a video to see it here",
        progress = { resumeVideo?.progress ?: 0f },
        onClick = action,
        kanji = "映",
        playIcon = if (resumeVideo == null) Icons.Default.VideoLibrary else Icons.Default.PlayArrow,
        playLabel = if (resumeVideo == null) "Open videos" else "Resume",
        playTag = "home_continue_video_play",
        onPlay = action,
    ) {
        when {
            resumeVideo?.thumbnail == null -> ContinueEmptyArt(Icons.Default.Videocam)
            resumeVideo.thumbnailHeaders.isNotEmpty() && resumeVideo.thumbnail is String ->
                PosterImage(resumeVideo.thumbnail, resumeVideo.thumbnailHeaders, Modifier.fillMaxSize())
            else -> {
                ContinueEmptyArt(Icons.Default.Videocam)
                AsyncImage(
                    model = resumeVideo.thumbnail,
                    contentDescription = resumeVideo.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun AudioContinueCard(
    track: AudioTrack,
    isPlaying: Boolean,
    progress: () -> Float,
    onCardClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ContinueCardFrame(
        modifier = modifier,
        tag = "home_continue_audio",
        eyebrow = if (isPlaying) "Music · now playing" else "Music · last played",
        title = track.title,
        subtitle = track.artist.ifBlank { track.album },
        progress = progress,
        onClick = onCardClick,
        kanji = "音",
        playIcon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
        playLabel = if (isPlaying) "Pause" else "Resume music",
        playTag = "home_continue_audio_play",
        onPlay = onPlayClick,
    ) {
        TrackArtwork(
            artUri = track.albumArtUri,
            key = track.id,
            size = 400.dp,
            cornerRadius = 0.dp,
            icon = Icons.Default.MusicNote,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ContinueCardFrame(
    modifier: Modifier,
    tag: String,
    eyebrow: String,
    title: String,
    subtitle: String,
    progress: () -> Float,
    onClick: () -> Unit,
    kanji: String,
    playIcon: ImageVector,
    playLabel: String,
    playTag: String,
    onPlay: () -> Unit,
    art: @Composable BoxScope.() -> Unit,
) {
    val p = LocalMtPalette.current
    val shape = HomeDesignTokens.TileShape
    val trackColor = p.textPrimary.copy(alpha = 0.10f)
    val accent = p.accent

    Column(
        modifier
            .clip(shape)
            .background(tileFill())
            .border(1.dp, p.textPrimary.copy(alpha = 0.06f), shape)
            .clickable(onClick = onClick)
            .a11yLabel(eyebrow, title, subtitle)
            .testTag(tag)
            .padding(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(HomeDesignTokens.ContinueAspectRatio)
                .clip(RoundedCornerShape(14.dp))
                .background(p.textPrimary.copy(alpha = 0.05f)),
        ) {
            art()
            KanjiMark(
                text = kanji,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp),
                size = 44.sp,
                alpha = 0.10f,
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .minimumInteractiveComponentSize()
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(p.accent)
                    .clickable(role = Role.Button, onClick = onPlay)
                    .semantics { contentDescription = playLabel }
                    .testTag(playTag),
                contentAlignment = Alignment.Center,
            ) {
                Icon(playIcon, null, tint = p.onAccent, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = eyebrow.uppercase(),
            color = p.textTertiary,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = p.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = p.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .drawBehind {
                    val r = CornerRadius(size.height / 2)
                    drawRoundRect(trackColor, cornerRadius = r)
                    val v = progress().coerceIn(0f, 1f)
                    if (v > 0f) drawRoundRect(accent, size = Size(size.width * v, size.height), cornerRadius = r)
                },
        )
    }
}

@Composable
private fun ContinueEmptyArt(icon: ImageVector) {
    val p = LocalMtPalette.current
    Box(
        Modifier
            .fillMaxSize()
            .background(p.textPrimary.copy(alpha = 0.04f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = p.textTertiary, modifier = Modifier.size(28.dp))
    }
}
