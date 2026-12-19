/*
 * CINOVA — Home UI 2.0
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 */
package com.shintopc.cinova.ui.home

import com.shintopc.cinova.ui.screens.home.v2.CarouselProfile
import com.shintopc.cinova.ui.screens.home.v2.HomeCatalogItem
import com.shintopc.cinova.ui.screens.home.v2.HomeContentLang
import com.shintopc.cinova.ui.screens.home.v2.HomeMediaKind
import com.shintopc.cinova.ui.screens.home.v2.HomeMotion
import com.shintopc.cinova.ui.screens.home.v2.MalayalamHomeFeedCoordinator
import com.shintopc.cinova.ui.screens.home.v2.ParallaxCarouselDefaults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParallaxCarouselEngineTest {

    @Test
    fun profileScaleCurvesMatchHeroStandardAndCompactSpecs() {
        assertEquals(1.00f, ParallaxCarouselDefaults.computeCardScale(0f, CarouselProfile.HERO, false), 0.001f)
        assertEquals(0.86f, ParallaxCarouselDefaults.computeCardScale(1f, CarouselProfile.HERO, false), 0.001f)

        assertEquals(1.00f, ParallaxCarouselDefaults.computeCardScale(0f, CarouselProfile.STANDARD, false), 0.001f)
        assertEquals(0.90f, ParallaxCarouselDefaults.computeCardScale(1f, CarouselProfile.STANDARD, false), 0.001f)

        assertEquals(1.00f, ParallaxCarouselDefaults.computeCardScale(0f, CarouselProfile.COMPACT, false), 0.001f)
        assertEquals(0.94f, ParallaxCarouselDefaults.computeCardScale(1f, CarouselProfile.COMPACT, false), 0.001f)
    }

    @Test
    fun reducedMotionDisablesScaleRotationAndParallax() {
        assertEquals(1.00f, ParallaxCarouselDefaults.computeCardScale(1f, CarouselProfile.HERO, true), 0.001f)
        assertEquals(0f, ParallaxCarouselDefaults.computeCardRotationY(1f, CarouselProfile.HERO, true), 0.001f)
        assertEquals(0f, ParallaxCarouselDefaults.computeParallaxOffsetPx(1f, CarouselProfile.HERO, true), 0.001f)
    }

    @Test
    fun rotationAndParallaxAreSubtleAndBounded() {
        assertEquals(-3.0f, ParallaxCarouselDefaults.computeCardRotationY(1f, CarouselProfile.HERO, false), 0.001f)
        assertEquals(2.5f, ParallaxCarouselDefaults.computeCardRotationY(-1f, CarouselProfile.STANDARD, false), 0.001f)
        assertEquals(-1.5f, ParallaxCarouselDefaults.computeCardRotationY(1f, CarouselProfile.COMPACT, false), 0.001f)

        assertEquals(28f, ParallaxCarouselDefaults.computeParallaxOffsetPx(1f, CarouselProfile.HERO, false), 0.001f)
        assertEquals(16f, ParallaxCarouselDefaults.computeParallaxOffsetPx(1f, CarouselProfile.STANDARD, false), 0.001f)
        assertEquals(8f, ParallaxCarouselDefaults.computeParallaxOffsetPx(1f, CarouselProfile.COMPACT, false), 0.001f)
    }

    @Test
    fun smartAutoScrollPausesWhenOffscreenHeldFocusedOrSingleItem() {
        assertTrue(
            ParallaxCarouselDefaults.shouldAutoScroll(
                isVisible = true,
                isStarted = true,
                reducedMotion = false,
                isHeld = false,
                isFocused = false,
                isScrolling = false,
                itemCount = 5,
                heatAllowed = true,
            ),
        )
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(false, true, false, false, false, false, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, false, false, false, false, false, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, true, false, false, false, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, false, true, false, false, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, false, false, true, false, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, false, false, false, true, 5, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, false, false, false, false, 1, true))
        assertFalse(ParallaxCarouselDefaults.shouldAutoScroll(true, true, false, false, false, false, 5, false))
    }

    @Test
    fun intervalsAndLoopWrappingMatchSpecs() {
        assertEquals(6_000L, ParallaxCarouselDefaults.configFor(CarouselProfile.HERO).autoScrollIntervalMs)
        assertEquals(6_000L, ParallaxCarouselDefaults.configFor(CarouselProfile.STANDARD).autoScrollIntervalMs)
        assertEquals(7_000L, ParallaxCarouselDefaults.configFor(CarouselProfile.COMPACT).autoScrollIntervalMs)
        assertEquals(HomeMotion.CarouselInteractionCooldownMs, ParallaxCarouselDefaults.configFor(CarouselProfile.STANDARD).interactionCooldownMs)

        assertEquals(1, ParallaxCarouselDefaults.nextLoopIndex(0, 10))
        assertEquals(0, ParallaxCarouselDefaults.nextLoopIndex(9, 10))
        assertEquals(0, ParallaxCarouselDefaults.nextLoopIndex(0, 1))
    }

    @Test
    fun heroCarouselPrioritizesLatestMalayalamMoviesOverOlderPopularMovies() {
        val oldPopular = HomeCatalogItem(
            id = "tmdb_movie_old",
            title = "Classic Hit",
            language = HomeContentLang.MALAYALAM,
            mediaKind = HomeMediaKind.MOVIE,
            posterUrl = "https://img/old.jpg",
            backdropUrl = "https://img/old_bg.jpg",
            year = "2015",
            isLatest = false,
            isPopular = true,
            popularityScore = 99.0,
        )
        val latestMovie = HomeCatalogItem(
            id = "tmdb_movie_new",
            title = "New Release",
            language = HomeContentLang.MALAYALAM,
            mediaKind = HomeMediaKind.MOVIE,
            posterUrl = "https://img/new.jpg",
            backdropUrl = "https://img/new_bg.jpg",
            year = "2026",
            isLatest = true,
            isPopular = false,
            popularityScore = 12.0,
        )
        val feed = MalayalamHomeFeedCoordinator.composeFeed(listOf(oldPopular, latestMovie))
        assertEquals("tmdb_movie_new", feed.heroItems.first().id)
    }
}
