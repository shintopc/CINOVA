/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import coil.imageLoader
import coil.request.ImageRequest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.player.HeatGuard
import com.shintopc.cinova.ui.components.Hanko
import com.shintopc.cinova.ui.components.KanjiMark
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.components.rememberIsStarted
import com.shintopc.cinova.ui.screens.online.PosterImage
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

private const val HERO_LOOP_LAPS = 2_000

/**
 * Nuvio-inspired cinematic hero carousel for Mobile and Tablet Home UI 2.0.
 * Displays full-width artwork with dark scrims, badge/rating metadata, description,
 * Play & Details CTAs, and animated carousel indicators.
 * Auto-advances every 6s and pauses on touch, focus, reduced motion, or [HeatGuard].
 */
@Composable
fun HomeHeroSection(
    items: List<HomeHeroItem>,
    spec: HomeLayoutSpec,
    onPlay: (HomeHeroItem) -> Unit,
    onDetails: (HomeHeroItem) -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "home_next_episodes",
    fullBleed: Boolean = false,
    scrollOffsetPx: () -> Float = { 0f },
    topOverlay: (@Composable () -> Unit)? = null,
) {
    if (items.isEmpty()) return

    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    val started = rememberIsStarted()
    val n = items.size
    val loop = n > 1
    val virtualCount = if (loop) n * HERO_LOOP_LAPS else n
    val pager = rememberPagerState(initialPage = if (loop) (HERO_LOOP_LAPS / 2) * n else 0) { virtualCount }
    var isVisible by remember { mutableStateOf(true) }
    var held by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(0L) }
    val autoAdvanceAllowed = remember { Build.FINGERPRINT != "robolectric" }

    val context = LocalContext.current
    LaunchedEffect(pager.currentPage, items) {
        if (n < 2) return@LaunchedEffect
        val nextItem = items[(pager.currentPage + 1) % n]
        val nextUrl = (nextItem.backdropUrl ?: nextItem.posterUrl)?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        runCatching {
            val req = ImageRequest.Builder(context).data(nextUrl).apply {
                nextItem.headers.forEach { (k, v) -> runCatching { addHeader(k, v) } }
            }.build()
            context.imageLoader.enqueue(req)
        }
    }

    LaunchedEffect(pager.isScrollInProgress) {
        if (pager.isScrollInProgress) {
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(n, isVisible, held, focused, reduced, started) {
        if (!autoAdvanceAllowed || !started || reduced || !isVisible || held || focused || n < 2) return@LaunchedEffect
        while (true) {
            delay(HomeMotion.CarouselAutoAdvanceDelayMs)
            val elapsed = System.currentTimeMillis() - lastInteractionMs
            if (elapsed < HomeMotion.CarouselInteractionCooldownMs) {
                delay(HomeMotion.CarouselInteractionCooldownMs - elapsed)
            }
            if (ParallaxCarouselDefaults.shouldAutoScroll(
                    isVisible = isVisible,
                    isStarted = started,
                    reducedMotion = reduced,
                    isHeld = held,
                    isFocused = focused,
                    isScrolling = pager.isScrollInProgress,
                    itemCount = n,
                    heatAllowed = HeatGuard.allowDecorativeMotion(),
                )
            ) {
                pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(virtualCount - 1))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .trackCarouselViewportVisibility { isVisible = it },
    ) {
        HorizontalPager(
            state = pager,
            contentPadding = PaddingValues(end = if (!fullBleed && n > 1 && spec.sizeClass == HomeWindowSizeClass.COMPACT) 24.dp else 0.dp),
            pageSpacing = if (fullBleed) 0.dp else 12.dp,
            key = { "${items[it % n].id}#$it" },
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
                .onFocusChanged {
                    if (focused != it.hasFocus) {
                        focused = it.hasFocus
                        if (it.hasFocus) lastInteractionMs = System.currentTimeMillis()
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        held = true
                        lastInteractionMs = System.currentTimeMillis()
                        waitForUpOrCancellation()
                        held = false
                        lastInteractionMs = System.currentTimeMillis()
                    }
                },
        ) { page ->
            val realIndex = page % n
            val item = items[realIndex]
            val signedOffset = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
            val offset = signedOffset.absoluteValue
            Box(
                modifier = Modifier.graphicsLayer {
                    if (!reduced && !fullBleed) {
                        scaleX = ParallaxCarouselDefaults.computeCardScale(offset, CarouselProfile.HERO, reducedMotion = false)
                        scaleY = scaleX
                        rotationY = ParallaxCarouselDefaults.computeCardRotationY(signedOffset, CarouselProfile.HERO, reducedMotion = false)
                        cameraDistance = 12f * density
                        alpha = 1f - 0.25f * offset
                    } else if (!reduced) {
                        val scale = 1f - 0.06f * offset
                        scaleX = scale
                        scaleY = scale
                        rotationY = ParallaxCarouselDefaults.computeCardRotationY(signedOffset, CarouselProfile.HERO, reducedMotion = false)
                        cameraDistance = 12f * density
                        alpha = 1f - 0.18f * offset
                    }
                },
            ) {
                CinematicHeroCard(
                    item = item,
                    spec = spec,
                    fullBleed = fullBleed,
                    parallaxFraction = if (reduced) 0f else signedOffset,
                    scrollOffsetPx = if (reduced) ({ 0f }) else scrollOffsetPx,
                    onPlay = { onPlay(item) },
                    onDetails = { onDetails(item) },
                )
            }
        }

        if (topOverlay != null) {
            Box(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                topOverlay()
            }
        }

        if (n > 1) {
            CarouselPillIndicator(
                totalCount = n,
                activeIndex = pager.currentPage % n,
                maxDots = 12,
                activeColor = if (fullBleed) Color(0xFFFFD54F) else p.accentBright,
                inactiveColor = Color.White.copy(alpha = 0.34f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (fullBleed) 10.dp else 6.dp),
            )
        }
    }
}

@Composable
private fun CinematicHeroCard(
    item: HomeHeroItem,
    spec: HomeLayoutSpec,
    fullBleed: Boolean = false,
    parallaxFraction: Float = 0f,
    scrollOffsetPx: () -> Float = { 0f },
    onPlay: () -> Unit,
    onDetails: () -> Unit,
) {
    val p = LocalMtPalette.current
    val shape = if (fullBleed) RectangleShape else HomeDesignTokens.HeroShape
    val artUrl = item.backdropUrl ?: item.posterUrl
    val horizontalScrim = remember { HomeDesignTokens.heroHorizontalScrim(Color.Black) }
    val verticalScrim = remember(fullBleed) {
        if (fullBleed) {
            Brush.verticalGradient(
                0.0f to Color.Transparent,
                0.45f to Color.Black.copy(alpha = 0.08f),
                0.68f to Color.Black.copy(alpha = 0.48f),
                0.86f to Color.Black.copy(alpha = 0.86f),
                1.0f to Color.Black,
            )
        } else {
            HomeDesignTokens.heroVerticalScrim(Color.Black)
        }
    }
    val accentGlow = HomeDesignTokens.rememberHeroAccentGlow()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(spec.heroHeight)
            .clip(shape)
            .background(Color.Black)
            .then(if (fullBleed) Modifier else Modifier.border(1.dp, p.textPrimary.copy(alpha = 0.08f), shape))
            .clickable(role = Role.Button, onClickLabel = "Open ${item.title}", onClick = onDetails)
            .semantics(mergeDescendants = true) {
                contentDescription = listOfNotNull(item.title, item.subtitle, item.badge, item.metaLine).joinToString(", ")
            }
            .testTag("home_episode_${item.title}"),
    ) {
        PosterImage(
            url = artUrl,
            headers = item.headers,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val y = scrollOffsetPx()
                    val scrollScale = 1f + (y / 2800f).coerceIn(0f, 0.08f)
                    val baseScale = if (parallaxFraction != 0f || y > 0f) 1.08f * scrollScale else 1f
                    scaleX = baseScale
                    scaleY = baseScale
                    translationY = y * 0.35f
                    if (parallaxFraction != 0f) {
                        translationX = parallaxFraction * size.width * 0.14f
                    }
                },
        )
        if (!fullBleed) {
            Box(Modifier.fillMaxSize().background(horizontalScrim))
        }
        Box(Modifier.fillMaxSize().background(verticalScrim))
        if (!fullBleed) {
            Box(Modifier.fillMaxSize().background(accentGlow))
            KanjiMark(
                text = if (item.isFresh) "新" else "映",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp, top = 8.dp),
                size = 76.sp,
                color = Color.White,
                alpha = 0.07f,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (fullBleed) spec.horizontalGutter else 16.dp,
                    end = if (fullBleed) spec.horizontalGutter else 16.dp,
                    top = if (fullBleed) 78.dp else 16.dp,
                    bottom = if (fullBleed) 26.dp else 16.dp,
                ),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = spec.heroMaxTextWidth),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = item.badge.uppercase(),
                        color = if (item.isFresh) p.accentBright else Color.White.copy(alpha = 0.78f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                        maxLines = 1,
                    )
                    if (!item.rating.isNullOrBlank()) {
                        Text(
                            text = item.rating,
                            color = Color(0xFFFFD54F),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = item.title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val metaText = listOfNotNull(
                    item.subtitle,
                    item.runtime,
                    item.certification,
                    item.status,
                    item.metaLine,
                ).joinToString(" · ")
                if (metaText.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = metaText,
                        color = Color.White.copy(alpha = 0.80f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (!item.description.isNullOrBlank() && !spec.isCompactHeight) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.description,
                        color = Color.White.copy(alpha = 0.68f),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onPlay,
                        shape = HomeDesignTokens.PillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black,
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        modifier = Modifier.height(38.dp),
                    ) {
                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = item.primaryCtaLabel,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }

                    OutlinedButton(
                        onClick = onDetails,
                        shape = HomeDesignTokens.PillShape,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(38.dp),
                    ) {
                        Icon(Icons.Outlined.Info, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = item.secondaryCtaLabel,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (spec.isWide && item.posterUrl != null) {
                Spacer(Modifier.width(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxHeight(0.86f)
                        .aspectRatio(HomeDesignTokens.PosterAspectRatio)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp)),
                ) {
                    PosterImage(item.posterUrl, item.headers, Modifier.fillMaxSize())
                    if (item.isFresh) {
                        Hanko(modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                    }
                }
            }
        }
    }
}
