/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.player.HeatGuard
import com.shintopc.cinova.ui.components.reducedMotion
import com.shintopc.cinova.ui.components.rememberIsStarted
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlinx.coroutines.delay
import kotlin.math.absoluteValue

private const val ROW_LOOP_LAPS = 500

enum class CarouselProfile {
    HERO,
    STANDARD,
    COMPACT,
}

@Immutable
data class CarouselProfileConfig(
    val centerScale: Float,
    val sideScale: Float,
    val maxRotationDeg: Float,
    val parallaxPx: Float,
    val autoScrollIntervalMs: Long,
    val interactionCooldownMs: Long,
    val minAlpha: Float,
    val showBottomGradient: Boolean,
)

object ParallaxCarouselDefaults {
    fun configFor(profile: CarouselProfile): CarouselProfileConfig = when (profile) {
        CarouselProfile.HERO -> CarouselProfileConfig(
            centerScale = 1.00f,
            sideScale = 0.86f,
            maxRotationDeg = 3.0f,
            parallaxPx = 28f,
            autoScrollIntervalMs = HomeMotion.CarouselAutoAdvanceDelayMs,
            interactionCooldownMs = HomeMotion.CarouselInteractionCooldownMs,
            minAlpha = 0.72f,
            showBottomGradient = true,
        )
        CarouselProfile.STANDARD -> CarouselProfileConfig(
            centerScale = 1.00f,
            sideScale = 0.90f,
            maxRotationDeg = 2.5f,
            parallaxPx = 16f,
            autoScrollIntervalMs = HomeMotion.CarouselAutoAdvanceDelayMs,
            interactionCooldownMs = HomeMotion.CarouselInteractionCooldownMs,
            minAlpha = 0.78f,
            showBottomGradient = true,
        )
        CarouselProfile.COMPACT -> CarouselProfileConfig(
            centerScale = 1.00f,
            sideScale = 0.94f,
            maxRotationDeg = 1.5f,
            parallaxPx = 8f,
            autoScrollIntervalMs = HomeMotion.CompactCarouselAutoAdvanceDelayMs,
            interactionCooldownMs = HomeMotion.CarouselInteractionCooldownMs,
            minAlpha = 0.85f,
            showBottomGradient = false,
        )
    }

    /**
     * Computes card scale from normalized distance [0f = centered, 1f = adjacent/edge].
     */
    fun computeCardScale(
        normalizedDistance: Float,
        profile: CarouselProfile,
        reducedMotion: Boolean,
    ): Float {
        if (reducedMotion) return 1f
        val cfg = configFor(profile)
        val d = normalizedDistance.coerceIn(0f, 1f)
        return cfg.centerScale - (cfg.centerScale - cfg.sideScale) * d
    }

    /**
     * Computes subtle 3D Y-axis perspective rotation from signed distance [-1f..1f].
     */
    fun computeCardRotationY(
        signedDistance: Float,
        profile: CarouselProfile,
        reducedMotion: Boolean,
    ): Float {
        if (reducedMotion) return 0f
        val cfg = configFor(profile)
        val d = signedDistance.coerceIn(-1f, 1f)
        return -d * cfg.maxRotationDeg
    }

    /**
     * Computes inner poster parallax translation in pixels from signed distance [-1f..1f].
     */
    fun computeParallaxOffsetPx(
        signedDistance: Float,
        profile: CarouselProfile,
        reducedMotion: Boolean,
    ): Float {
        if (reducedMotion) return 0f
        val cfg = configFor(profile)
        val d = signedDistance.coerceIn(-1f, 1f)
        return d * cfg.parallaxPx
    }

    fun shouldAutoScroll(
        isVisible: Boolean,
        isStarted: Boolean,
        reducedMotion: Boolean,
        isHeld: Boolean,
        isFocused: Boolean,
        isScrolling: Boolean,
        itemCount: Int,
        heatAllowed: Boolean,
    ): Boolean = isVisible &&
        isStarted &&
        !reducedMotion &&
        !isHeld &&
        !isFocused &&
        !isScrolling &&
        itemCount >= 2 &&
        heatAllowed

    fun nextLoopIndex(current: Int, virtualCount: Int): Int {
        if (virtualCount <= 1) return 0
        return if (current + 1 < virtualCount) current + 1 else 0
    }
}

/**
 * Tracks whether a carousel composable is currently within the visible window viewport.
 * Off-screen carousels automatically pause their auto-scroll timers.
 */
fun Modifier.trackCarouselViewportVisibility(
    onVisibilityChanged: (Boolean) -> Unit,
): Modifier = composed {
    val rootView = LocalView.current
    var lastVisible by remember { mutableStateOf(true) }
    onGloballyPositioned { coords ->
        if (!coords.isAttached) {
            if (lastVisible) {
                lastVisible = false
                onVisibilityChanged(false)
            }
            return@onGloballyPositioned
        }
        val bounds = coords.boundsInWindow()
        val viewHeight = rootView.height.toFloat().coerceAtLeast(1f)
        val viewWidth = rootView.width.toFloat().coerceAtLeast(1f)
        val visible = bounds.width > 0f &&
            bounds.height > 0f &&
            bounds.bottom > 0f &&
            bounds.top < viewHeight &&
            bounds.right > 0f &&
            bounds.left < viewWidth
        if (lastVisible != visible) {
            lastVisible = visible
            onVisibilityChanged(visible)
        }
    }
}

/**
 * Animated expanding pill indicator synchronized with carousel swiping & auto-scroll.
 */
@Composable
fun CarouselPillIndicator(
    totalCount: Int,
    activeIndex: Int,
    modifier: Modifier = Modifier,
    maxDots: Int = 10,
    activeColor: Color = Color(0xFFFFD54F),
    inactiveColor: Color = Color.White.copy(alpha = 0.28f),
) {
    if (totalCount <= 1) return
    val reduced = reducedMotion()
    val dotCount = totalCount.coerceAtMost(maxDots)
    val mappedActive = if (totalCount <= maxDots) {
        activeIndex.coerceIn(0, dotCount - 1)
    } else {
        ((activeIndex.toFloat() / totalCount.toFloat()) * dotCount).toInt().coerceIn(0, dotCount - 1)
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(dotCount) { index ->
            val selected = index == mappedActive
            val width by animateDpAsState(
                targetValue = if (selected) 20.dp else 5.dp,
                animationSpec = HomeMotion.indicatorMove(reduced),
                label = "pillWidth",
            )
            val color by animateColorAsState(
                targetValue = if (selected) activeColor else inactiveColor,
                animationSpec = HomeMotion.indicatorMove(reduced),
                label = "pillColor",
            )
            Box(
                modifier = Modifier
                    .height(5.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

/**
 * Reusable 3D Scale + Parallax horizontal carousel for [CarouselProfile.STANDARD] and
 * [CarouselProfile.COMPACT] poster rows with smart visibility-based auto-scroll, seamless
 * looping, animated pill indicators, and Mobile/Tablet/Android TV support.
 */
@Composable
fun <T> ParallaxCarouselRow(
    items: List<T>,
    keyOf: (T) -> String,
    profile: CarouselProfile,
    spec: HomeLayoutSpec,
    modifier: Modifier = Modifier,
    itemWidth: Dp = if (profile == CarouselProfile.COMPACT) spec.posterWidth * 0.88f else spec.posterWidth,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    autoScrollEnabled: Boolean = true,
    showIndicator: Boolean = items.size > 1,
    testTag: String = "parallax_carousel_row",
    itemContent: @Composable (item: T, parallaxOffsetPx: Float, isCentered: Boolean) -> Unit,
) {
    if (items.isEmpty()) return

    val p = LocalMtPalette.current
    val reduced = reducedMotion()
    val started = rememberIsStarted()
    val cfg = remember(profile) { ParallaxCarouselDefaults.configFor(profile) }
    val n = items.size
    val loop = n > 2
    val virtualCount = if (loop) n * ROW_LOOP_LAPS else n
    val initialIndex = if (loop) (ROW_LOOP_LAPS / 2) * n else 0
    val listState: LazyListState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)

    var isVisible by remember { mutableStateOf(true) }
    var held by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var lastInteractionMs by remember { mutableLongStateOf(0L) }
    val autoAdvanceAllowed = remember { Build.FINGERPRINT != "robolectric" }

    val activeIndex by remember(n, loop) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visibleItems = info.visibleItemsInfo
            if (visibleItems.isEmpty()) {
                (listState.firstVisibleItemIndex % n).coerceIn(0, n - 1)
            } else {
                val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                val closest = visibleItems.minByOrNull { itemInfo ->
                    val itemCenter = itemInfo.offset + itemInfo.size / 2f
                    (itemCenter - viewportCenter).absoluteValue
                }
                ((closest?.index ?: listState.firstVisibleItemIndex) % n).coerceIn(0, n - 1)
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(n, autoScrollEnabled, isVisible, started, reduced, held, focused) {
        if (!autoScrollEnabled || !autoAdvanceAllowed || !started || reduced || !isVisible || held || focused || n < 2) {
            return@LaunchedEffect
        }
        while (true) {
            delay(cfg.autoScrollIntervalMs)
            val elapsedSinceInteract = System.currentTimeMillis() - lastInteractionMs
            if (elapsedSinceInteract < cfg.interactionCooldownMs) {
                delay(cfg.interactionCooldownMs - elapsedSinceInteract)
            }
            if (ParallaxCarouselDefaults.shouldAutoScroll(
                    isVisible = isVisible,
                    isStarted = started,
                    reducedMotion = reduced,
                    isHeld = held,
                    isFocused = focused,
                    isScrolling = listState.isScrollInProgress,
                    itemCount = n,
                    heatAllowed = HeatGuard.allowDecorativeMotion(),
                )
            ) {
                val next = ParallaxCarouselDefaults.nextLoopIndex(listState.firstVisibleItemIndex, virtualCount)
                listState.animateScrollToItem(next)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .trackCarouselViewportVisibility { isVisible = it }
            .onFocusChanged {
                val now = it.hasFocus
                if (focused != now) {
                    focused = now
                    if (now) lastInteractionMs = System.currentTimeMillis()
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
    ) {
        LazyRow(
            state = listState,
            flingBehavior = snapFling,
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(spec.shelfItemSpacing),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        ) {
            items(
                count = virtualCount,
                key = { index ->
                    val real = items[index % n]
                    if (loop) "${keyOf(real)}#$index" else keyOf(real)
                },
            ) { index ->
                val item = items[index % n]
                val signedDistance by remember(index, listState) {
                    derivedStateOf {
                        val info = listState.layoutInfo
                        val itemInfo = info.visibleItemsInfo.firstOrNull { it.index == index }
                        if (itemInfo == null || info.viewportEndOffset <= info.viewportStartOffset) {
                            0f
                        } else {
                            val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                            val itemCenter = itemInfo.offset + itemInfo.size / 2f
                            val span = (info.viewportEndOffset - info.viewportStartOffset) / 2f
                            ((itemCenter - viewportCenter) / span.coerceAtLeast(1f)).coerceIn(-1f, 1f)
                        }
                    }
                }
                val normDist = signedDistance.absoluteValue
                val cardScale = ParallaxCarouselDefaults.computeCardScale(normDist, profile, reduced)
                val rotY = ParallaxCarouselDefaults.computeCardRotationY(signedDistance, profile, reduced)
                val parallaxPx = ParallaxCarouselDefaults.computeParallaxOffsetPx(signedDistance, profile, reduced)
                val alpha = if (reduced) 1f else 1f - (1f - cfg.minAlpha) * normDist
                val isCentered = normDist < 0.25f

                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .graphicsLayer {
                            if (!reduced && !spec.isTv) {
                                scaleX = cardScale
                                scaleY = cardScale
                                rotationY = rotY
                                cameraDistance = 12f * density
                                this.alpha = alpha
                            }
                        },
                ) {
                    itemContent(item, parallaxPx, isCentered)
                }
            }
        }

        if (showIndicator && n > 1) {
            Spacer(Modifier.height(8.dp))
            CarouselPillIndicator(
                totalCount = n,
                activeIndex = activeIndex,
                activeColor = p.accent,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
