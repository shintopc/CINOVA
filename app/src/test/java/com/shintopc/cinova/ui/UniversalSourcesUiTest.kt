/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.shintopc.cinova.online.OnlineDetail
import com.shintopc.cinova.online.OnlineKind
import com.shintopc.cinova.online.OnlineLink
import com.shintopc.cinova.online.OnlineSession
import com.shintopc.cinova.online.UniversalSourceResolver
import com.shintopc.cinova.ui.screens.online.batchStatusSummary
import com.shintopc.cinova.ui.screens.watch.WatchServer
import com.shintopc.cinova.ui.screens.watch.WatchServerBox
import com.shintopc.cinova.ui.screens.watch.WatchServerRow
import com.shintopc.cinova.ui.theme.MTPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UniversalSourcesUiTest {
    @get:Rule val rule = createComposeRule()

    private fun sampleState(
        links: List<OnlineLink>,
        batch: UniversalSourceResolver.BatchState,
    ) = OnlineSession.State(
        api = "Prov1",
        detail = OnlineDetail(
            api = "Prov1", url = "u", name = "Sample", kind = OnlineKind.MOVIE, type = "Movie",
            posterUrl = null, backgroundUrl = null, posterHeaders = emptyMap(), plot = null,
            year = 2024, tags = emptyList(), durationMin = 120, score = null, contentRating = null,
            playData = "p", episodes = emptyMap(), seasonNames = emptyMap(), recommendations = emptyList(),
        ),
        version = "",
        episodes = emptyList(),
        index = -1,
        phase = OnlineSession.Phase.PLAYING,
        links = links,
        batch = batch,
    )

    @Test
    fun batchStatusSummaryFormatsAllStatesClearly() {
        val links = (1..6).map { OnlineLink("S$it", "Host$it", "https://u/$it", null, 1080, false, false, emptyMap(), providerApi = "P$it") }

        val loading = sampleState(
            links.take(2),
            UniversalSourceResolver.BatchState(
                status = UniversalSourceResolver.ResolverStatus.LOADING_BATCH,
                currentBatchTotal = 3,
                currentBatchDone = 2,
            ),
        )
        assertEquals("Searching sources... 2 of 3 providers", batchStatusSummary(loading))

        val pausedFound = sampleState(
            links,
            UniversalSourceResolver.BatchState(
                status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
                pendingCount = 3,
                currentBatchLinksFound = 6,
            ),
        )
        assertEquals("6 sources found · 3 providers remaining", batchStatusSummary(pausedFound))

        val pausedEmpty = sampleState(
            links.take(2),
            UniversalSourceResolver.BatchState(
                status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
                pendingCount = 2,
                currentBatchLinksFound = 0,
            ),
        )
        assertEquals("No additional sources found in this batch. · 2 providers remaining", batchStatusSummary(pausedEmpty))

        val done = sampleState(
            links,
            UniversalSourceResolver.BatchState(
                status = UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED,
                pendingCount = 0,
            ),
        )
        assertEquals("All available sources loaded", batchStatusSummary(done))
    }

    @Test
    fun watchServerBoxShowsTwoButtons_togglesLoadAllToStopLoadingAndStopping_andHidesWhenAllLoaded() {
        var loadMoreClicks = 0
        var loadAllClicks = 0
        var stopClicks = 0
        var batchLoading by mutableStateOf(false)
        var canLoadMore by mutableStateOf(true)
        var canLoadAll by mutableStateOf(true)
        var autoLoadAll by mutableStateOf(false)
        var stopRequested by mutableStateOf(false)
        var allLoaded by mutableStateOf(false)
        var statusText by mutableStateOf("6 sources found · 3 providers remaining")

        val row = WatchServerRow(
            "Sources",
            Icons.Default.HighQuality,
            listOf(WatchServer("1080p", selected = true, tag = "online_server", detail = "1080p · MP4 · Prov1") {}),
        )

        rule.setContent {
            MTPlayerTheme {
                WatchServerBox(
                    watching = "Sample Movie",
                    hint = "Pick another source",
                    rows = listOf(row),
                    onLoadMore = { loadMoreClicks++ },
                    batchStatusText = statusText,
                    batchLoading = batchLoading,
                    canLoadMoreBatch = canLoadMore,
                    allSourcesLoaded = allLoaded,
                    remainingProviders = 3,
                    autoLoadAll = autoLoadAll,
                    stopRequested = stopRequested,
                    canLoadAll = canLoadAll,
                    onLoadAll = { loadAllClicks++ },
                    onStopLoading = { stopClicks++ },
                )
            }
        }

        rule.onNodeWithTag("batch_source_status").assertIsDisplayed()
        rule.onNodeWithText("Load More").assertIsDisplayed()
        rule.onNodeWithText("Load All").assertIsDisplayed()
        rule.onNodeWithTag("sources_load_more").performClick()
        assertEquals(1, loadMoreClicks)
        rule.onNodeWithTag("sources_load_all").performClick()
        assertEquals(1, loadAllClicks)

        // Load All active -> Load More disabled, Load All shows "Stop Loading"
        batchLoading = true
        canLoadMore = false
        canLoadAll = false
        autoLoadAll = true
        stopRequested = false
        statusText = "Searching sources... 1 of 3 providers"
        rule.waitForIdle()
        rule.onNodeWithText("Stop Loading").assertIsDisplayed()
        rule.onNodeWithTag("sources_load_more").performClick()
        assertEquals(1, loadMoreClicks)
        rule.onNodeWithTag("sources_load_all").performClick()
        assertEquals(1, stopClicks)

        // Graceful stop requested -> shows "Stopping..." and "Stopping after current batch...", disabled
        stopRequested = true
        statusText = "Stopping after current batch..."
        rule.waitForIdle()
        rule.onNodeWithText("Stopping...").assertIsDisplayed()
        rule.onNodeWithTag("sources_load_all").performClick()
        assertEquals(1, stopClicks)

        // When all providers finish, both buttons disappear and All available sources loaded shows.
        batchLoading = false
        autoLoadAll = false
        stopRequested = false
        canLoadMore = false
        canLoadAll = false
        allLoaded = true
        statusText = "All available sources loaded"
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag("sources_load_more").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithTag("sources_load_all").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("All available sources loaded").assertIsDisplayed()
    }
}
