package com.shintopc.cinova.ui.screens.home.v2

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.ui.screens.home.ResumeVideo
import com.shintopc.cinova.ui.theme.MTPlayerTheme
import com.shintopc.cinova.ui.tv.LocalTvMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HomeUiV2Test {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun homeHeader_triggersSearchAndProfiles() {
        var searchCount = 0
        var profileCount = 0

        rule.setContent {
            MTPlayerTheme {
                HomeHeader(
                    onOpenSearch = { searchCount++ },
                    onOpenProfiles = { profileCount++ },
                    profileName = "Shinto",
                )
            }
        }

        rule.onNodeWithTag("home_v2_header").assertIsDisplayed()
        rule.onNodeWithText("CINOVA").assertIsDisplayed()
        rule.onNodeWithText("Shinto").assertIsDisplayed()

        rule.onNodeWithTag("home_v2_search").performClick()
        rule.onNodeWithTag("home_v2_profile").performClick()

        assertEquals(1, searchCount)
        assertEquals(1, profileCount)
    }

    @Test
    fun homeHeroSection_rendersTitleBadgeAndActions() {
        var played = false
        var detailed = false
        val spec = HomeLayoutSpec.from(411.dp, 891.dp, isTv = false)
        val item = HomeHeroItem(
            id = "hero-1",
            title = "Frieren",
            badge = "New episode",
            isFresh = true,
            subtitle = "Episode 28 is out",
            metaLine = "Found Today · DemoSource",
            primaryCtaLabel = "Watch now",
        )

        rule.setContent {
            MTPlayerTheme {
                HomeHeroSection(
                    items = listOf(item),
                    spec = spec,
                    onPlay = { played = true },
                    onDetails = { detailed = true },
                )
            }
        }

        rule.onNodeWithTag("home_next_episodes").assertIsDisplayed()
        rule.onNodeWithTag("home_episode_Frieren").assertIsDisplayed()
        rule.onNodeWithText("Frieren").assertIsDisplayed()
        rule.onNodeWithText("Watch now").performClick()
        assertTrue(played)

        rule.onNodeWithText("Details").performClick()
        assertTrue(detailed)
    }

    @Test
    fun homeContinueWatching_preservesVideoResumeAndFallback() {
        var clicked = false
        val spec = HomeLayoutSpec.from(411.dp, 891.dp, isTv = false)

        rule.setContent {
            MTPlayerTheme {
                HomeContinueWatchingSection(
                    spec = spec,
                    resumeVideo = ResumeVideo(
                        title = "Solo Leveling",
                        subtitle = "S2 · E4",
                        thumbnail = null,
                        progress = 0.65f,
                        onClick = { clicked = true },
                    ),
                    onOpenVideosFallback = {},
                    continueTrack = null,
                    isPlaying = false,
                    audioProgress = { 0f },
                    onResumeTrack = {},
                    onTogglePlayPause = {},
                    onOpenNowPlaying = {},
                    onOpenMusicFallback = {},
                )
            }
        }

        rule.onNodeWithTag("home_continue_video").assertIsDisplayed()
        rule.onNodeWithText("Solo Leveling").assertIsDisplayed()
        rule.onNodeWithTag("home_continue_video_play").performClick()
        assertTrue(clicked)
    }

    @Test
    fun tvCinematicHero_rendersFocusedItemAndActions() {
        var playClicked = false
        var detailsClicked = false
        val spec = HomeLayoutSpec.from(1280.dp, 720.dp, isTv = true)
        val item = HomeHeroItem(
            id = "tv-1",
            title = "Dandadan",
            badge = "Featured",
            subtitle = "Anime · 2024",
            sourceName = "AniProvider",
        )

        rule.setContent {
            CompositionLocalProvider(LocalTvMode provides true) {
                MTPlayerTheme {
                    TvCinematicHero(
                        focusedItem = item,
                        spec = spec,
                        onPlay = { playClicked = true },
                        onDetails = { detailsClicked = true },
                    )
                }
            }
        }

        rule.onNodeWithTag("tv_cinematic_hero").assertIsDisplayed()
        rule.onNodeWithText("Dandadan").assertIsDisplayed()
        rule.onNodeWithTag("tv_hero_play").performClick()
        rule.onNodeWithTag("tv_hero_details").performClick()
        assertTrue(playClicked)
        assertTrue(detailsClicked)
    }

    @Test
    fun developedByShintoPc_displaysLogo_mobile() {
        rule.setContent {
            MTPlayerTheme {
                DevelopedByShintoPc(
                    fontSize = 13.sp,
                    logoHeight = 72.dp,
                    spacing = 10.dp,
                )
            }
        }

        rule.onNodeWithTag("home_developer_branding").assertIsDisplayed()
        rule.onNodeWithText("Developed by").assertIsDisplayed()
        rule.onNodeWithContentDescription("SHINTO PC").assertIsDisplayed()
        rule.onNodeWithTag("home_developer_logo").assertIsDisplayed()
    }

    @Test
    fun developedByShintoPc_displaysLogo_tabletAndTv() {
        rule.setContent {
            CompositionLocalProvider(LocalTvMode provides true) {
                MTPlayerTheme {
                    DevelopedByShintoPc(
                        fontSize = 16.sp,
                        logoHeight = 96.dp,
                        spacing = 14.dp,
                    )
                }
            }
        }

        rule.onNodeWithTag("home_developer_branding").assertIsDisplayed()
        rule.onNodeWithText("Developed by").assertIsDisplayed()
        rule.onNodeWithContentDescription("SHINTO PC").assertIsDisplayed()
        rule.onNodeWithTag("home_developer_logo").assertIsDisplayed()
    }
}
