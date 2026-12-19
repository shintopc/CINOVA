/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.splash

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.shintopc.cinova.R
import com.shintopc.cinova.ui.theme.LocalMtPalette
import kotlinx.coroutines.delay

/**
 * SPLASH-2 (owner list 31): Yumeiro's signature opening — "the moon rises over the page".
 *
 * Continuity: the Android 12+ system splash shows [R.drawable.ic_launch_cinova] at 288 dp in the
 * centre on the theme's page colour (see LaunchLook / values-v31/themes.xml); this screen draws the
 * same drawable at the same size and place on the same flat colour, so the hand-over has no jump and
 * no flash. Then a crimson-and-gold halo widens behind the mark and the CINOVA wordmark rises in.
 *
 * Timing: the app below is already composing while this shows (MTPlayerApp keeps Home under it), so
 * the splash adds no work to start-up. It holds for [HOLD_MS] (was a fixed 900 ms), a tap skips it,
 * and with Remove animations / reduced motion nothing moves and it leaves after [HOLD_REDUCED_MS].
 */
object SplashTiming {
    const val HOLD_MS = 700L
    const val HOLD_REDUCED_MS = 300L
    fun hold(reduced: Boolean): Long = if (reduced) HOLD_REDUCED_MS else HOLD_MS
}

@OptIn(UnstableApi::class)
@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalMtPalette.current
    val context = LocalContext.current
    val latestOnFinished by rememberUpdatedState(onSplashFinished)
    val reduced = com.shintopc.cinova.ui.components.reducedMotion() ||
        remember { com.shintopc.cinova.ui.components.isReducedMotion(context) }

    var finished by remember { mutableStateOf(false) }
    fun finishOnce() {
        if (!finished) {
            finished = true
            latestOnFinished()
        }
    }

    val player = remember(reduced) {
        if (reduced) null
        else runCatching {
            ExoPlayer.Builder(context.applicationContext).build().apply {
                val uri = Uri.parse("android.resource://${context.packageName}/${R.raw.splash_intro}")
                setMediaItem(MediaItem.fromUri(uri))
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = true
                prepare()
            }
        }.getOrNull()
    }

    var showCredit by remember { mutableStateOf(reduced) }
    val creditAnim = remember { Animatable(if (reduced) 1f else 0f) }
    val ease = remember { CubicBezierEasing(0.2f, 0f, 0f, 1f) }

    DisposableEffect(player) {
        if (player == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    finishOnce()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                finishOnce()
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, reduced) {
        if (player == null) {
            delay(SplashTiming.hold(reduced))
            finishOnce()
            return@LaunchedEffect
        }
        val startMs = System.currentTimeMillis()
        while (!finished) {
            val dur = player.duration
            val pos = player.currentPosition
            if (dur != C.TIME_UNSET && dur > 0L) {
                if (dur - pos <= 2200L) {
                    showCredit = true
                }
            } else if (pos >= 2500L) {
                showCredit = true
            }
            if (System.currentTimeMillis() - startMs >= 15_000L) {
                finishOnce()
                break
            }
            delay(80L)
        }
    }

    LaunchedEffect(showCredit) {
        if (showCredit && !reduced) {
            creditAnim.animateTo(1f, tween(650, easing = ease))
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(if (player != null) Color.Black else p.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finishOnce() }
            .semantics { contentDescription = "CINOVA is opening" }
            .testTag("splash_screen_root"),
        contentAlignment = Alignment.Center,
    ) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        this.player = player
                    }
                },
                update = { view -> view.player = player },
                modifier = Modifier.fillMaxSize().testTag("splash_video_view"),
            )
            // Subtle bottom gradient so the animated developer credit reads crisply over the final frames.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
                    .graphicsLayer { alpha = creditAnim.value },
            )
        } else {
            val logoSize = if (maxWidth < 360.dp || maxHeight < 560.dp) 220.dp else 288.dp
            val wordOffset = if (maxHeight < 560.dp) 92.dp else 112.dp
            Image(
                painter = painterResource(R.drawable.ic_launch_cinova),
                contentDescription = null,
                modifier = Modifier.size(logoSize).testTag("splash_logo_icon"),
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset(y = wordOffset).testTag("splash_wordmark"),
            ) {
                Text("CINOVA", color = p.textPrimary, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                Text("YOUR ENTERTAINMENT UNIVERSE", color = p.textSecondary, fontSize = 11.sp, letterSpacing = 1.6.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }

        // End-of-video animated credit: "Developed by Shinto PC"
        Text(
            text = "Developed by Shinto PC",
            color = if (player != null) Color.White else p.textTertiary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (0.6f + 0.8f * creditAnim.value).sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
                .graphicsLayer {
                    alpha = creditAnim.value
                    val s = 0.94f + 0.06f * creditAnim.value
                    scaleX = s
                    scaleY = s
                    translationY = (1f - creditAnim.value) * 16.dp.toPx()
                }
                .testTag("splash_developer_credit"),
        )
    }
}
