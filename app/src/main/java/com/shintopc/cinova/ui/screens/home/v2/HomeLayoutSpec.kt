/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Window-width breakpoints for adaptive Home UI 2.0 layouts.
 * Android TV is resolved separately via `LocalTvMode.current` so large desktop/tablet
 * windows are never misclassified as TV.
 */
enum class HomeWindowSizeClass {
    /** Below 600dp (phones in portrait, narrow split-screen). */
    COMPACT,
    /** 600dp–839dp (small tablets, foldables unfolded, landscape phones). */
    MEDIUM,
    /** 840dp–1199dp (tablets in landscape, large foldables). */
    EXPANDED,
    /** 1200dp and above (large tablets, desktop windows). */
    LARGE,
}

/** High-level presentation mode derived from [HomeWindowSizeClass] and `LocalTvMode`. */
enum class HomeDeviceCategory {
    MOBILE,
    TABLET,
    TV,
}

/**
 * Adaptive layout specification computed from the actual available window dimensions
 * (`maxWidth`, `maxHeight`) and CINOVA's `LocalTvMode`.
 */
@Immutable
data class HomeLayoutSpec(
    val sizeClass: HomeWindowSizeClass,
    val deviceCategory: HomeDeviceCategory,
    val isTv: Boolean,
    val isCompactHeight: Boolean,
    val horizontalGutter: Dp,
    val sectionGap: Dp,
    val shelfItemSpacing: Dp,
    val gridItemSpacing: Dp,
    val heroHeight: Dp,
    val heroMaxTextWidth: Dp,
    val posterWidth: Dp,
    val landscapeCardWidth: Dp,
    val continueCardWidth: Dp,
    val spaceColumns: Int,
    val randomColumns: Int,
    val continueColumns: Int,
    val bottomContentPadding: Dp,
) {
    val isWide: Boolean get() = sizeClass != HomeWindowSizeClass.COMPACT

    companion object {
        private val CompactWidth = 600.dp
        private val MediumWidth = 840.dp
        private val ExpandedWidth = 1200.dp
        private val CompactHeight = 500.dp

        fun windowSizeClass(maxWidth: Dp): HomeWindowSizeClass = when {
            maxWidth < CompactWidth -> HomeWindowSizeClass.COMPACT
            maxWidth < MediumWidth -> HomeWindowSizeClass.MEDIUM
            maxWidth < ExpandedWidth -> HomeWindowSizeClass.EXPANDED
            else -> HomeWindowSizeClass.LARGE
        }

        /**
         * Computes a [HomeLayoutSpec] from the available container width, height, and TV flag.
         * Pure function so it can be unit-tested across all breakpoints and orientations.
         */
        fun from(maxWidth: Dp, maxHeight: Dp, isTv: Boolean): HomeLayoutSpec {
            val sizeClass = windowSizeClass(maxWidth)
            val compactHeight = maxHeight < CompactHeight
            val deviceCategory = when {
                isTv -> HomeDeviceCategory.TV
                sizeClass == HomeWindowSizeClass.COMPACT -> HomeDeviceCategory.MOBILE
                else -> HomeDeviceCategory.TABLET
            }

            if (isTv) {
                return HomeLayoutSpec(
                    sizeClass = sizeClass,
                    deviceCategory = HomeDeviceCategory.TV,
                    isTv = true,
                    isCompactHeight = compactHeight,
                    horizontalGutter = 32.dp,
                    sectionGap = 24.dp,
                    shelfItemSpacing = 16.dp,
                    gridItemSpacing = 14.dp,
                    heroHeight = if (compactHeight) 240.dp else 300.dp,
                    heroMaxTextWidth = 560.dp,
                    posterWidth = 136.dp,
                    landscapeCardWidth = 240.dp,
                    continueCardWidth = 248.dp,
                    spaceColumns = if (sizeClass == HomeWindowSizeClass.LARGE) 8 else 6,
                    randomColumns = if (sizeClass == HomeWindowSizeClass.LARGE) 6 else 5,
                    continueColumns = 3,
                    bottomContentPadding = 64.dp,
                )
            }

            return when (sizeClass) {
                HomeWindowSizeClass.COMPACT -> HomeLayoutSpec(
                    sizeClass = sizeClass,
                    deviceCategory = deviceCategory,
                    isTv = false,
                    isCompactHeight = compactHeight,
                    horizontalGutter = 16.dp,
                    sectionGap = 20.dp,
                    shelfItemSpacing = 12.dp,
                    gridItemSpacing = 10.dp,
                    heroHeight = if (compactHeight) 196.dp else 224.dp,
                    heroMaxTextWidth = 360.dp,
                    posterWidth = 112.dp,
                    landscapeCardWidth = 200.dp,
                    continueCardWidth = 220.dp,
                    spaceColumns = 4,
                    randomColumns = 3,
                    continueColumns = 1,
                    bottomContentPadding = 170.dp,
                )

                HomeWindowSizeClass.MEDIUM -> HomeLayoutSpec(
                    sizeClass = sizeClass,
                    deviceCategory = deviceCategory,
                    isTv = false,
                    isCompactHeight = compactHeight,
                    horizontalGutter = 20.dp,
                    sectionGap = 24.dp,
                    shelfItemSpacing = 14.dp,
                    gridItemSpacing = 12.dp,
                    heroHeight = if (compactHeight) 220.dp else 264.dp,
                    heroMaxTextWidth = 460.dp,
                    posterWidth = 124.dp,
                    landscapeCardWidth = 220.dp,
                    continueCardWidth = 240.dp,
                    spaceColumns = 6,
                    randomColumns = 4,
                    continueColumns = 2,
                    bottomContentPadding = 156.dp,
                )

                HomeWindowSizeClass.EXPANDED -> HomeLayoutSpec(
                    sizeClass = sizeClass,
                    deviceCategory = deviceCategory,
                    isTv = false,
                    isCompactHeight = compactHeight,
                    horizontalGutter = 24.dp,
                    sectionGap = 26.dp,
                    shelfItemSpacing = 14.dp,
                    gridItemSpacing = 12.dp,
                    heroHeight = if (compactHeight) 240.dp else 296.dp,
                    heroMaxTextWidth = 520.dp,
                    posterWidth = 132.dp,
                    landscapeCardWidth = 236.dp,
                    continueCardWidth = 256.dp,
                    spaceColumns = 6,
                    randomColumns = 5,
                    continueColumns = 2,
                    bottomContentPadding = 140.dp,
                )

                HomeWindowSizeClass.LARGE -> HomeLayoutSpec(
                    sizeClass = sizeClass,
                    deviceCategory = deviceCategory,
                    isTv = false,
                    isCompactHeight = compactHeight,
                    horizontalGutter = 28.dp,
                    sectionGap = 28.dp,
                    shelfItemSpacing = 16.dp,
                    gridItemSpacing = 14.dp,
                    heroHeight = if (compactHeight) 260.dp else 324.dp,
                    heroMaxTextWidth = 580.dp,
                    posterWidth = 140.dp,
                    landscapeCardWidth = 248.dp,
                    continueCardWidth = 264.dp,
                    spaceColumns = 8,
                    randomColumns = 6,
                    continueColumns = 3,
                    bottomContentPadding = 120.dp,
                )
            }
        }
    }
}
