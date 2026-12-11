/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import com.shintopc.cinova.ui.components.YuMotion
import com.shintopc.cinova.ui.theme.Yume

/**
 * Restrained motion specifications for Home UI 2.0.
 * Wraps CINOVA's [YuMotion] and honors `reducedMotion()` across all transitions.
 */
@Immutable
object HomeMotion {
    const val CarouselAutoAdvanceDelayMs: Long = 6_000L
    const val TvHeroDebounceMs: Long = 160L

    fun <T> heroCrossfade(reduced: Boolean): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(durationMillis = YuMotion.MEDIUM, easing = YuMotion.Emphasized)

    fun focusScale(reduced: Boolean): FiniteAnimationSpec<Float> =
        if (reduced) snap() else Yume.quick()

    fun <T> sectionReveal(reduced: Boolean): FiniteAnimationSpec<T> =
        YuMotion.enter(reduced = reduced, ms = YuMotion.MEDIUM)

    fun <T> indicatorMove(reduced: Boolean): FiniteAnimationSpec<T> =
        YuMotion.move(reduced = reduced, ms = 250)
}
