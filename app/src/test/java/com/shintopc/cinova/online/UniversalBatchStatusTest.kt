/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.shintopc.cinova.ui.screens.online.batchStatusSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalBatchStatusTest {

    private fun sampleState(
        links: List<OnlineLink>,
        batch: UniversalSourceResolver.BatchState?,
        linkIndex: Int = 0,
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
        linkIndex = linkIndex,
        visible = maxOf(OnlineSession.PAGE, links.size),
        batch = batch,
    )

    @Test
    fun batchStatusSummaryFormatsEveryResolverState() {
        val links = (1..6).map {
            OnlineLink("S$it", "Host$it", "https://u/$it", null, 1080, false, false, emptyMap(), providerApi = "P$it")
        }

        assertNull(batchStatusSummary(sampleState(links, null)))

        assertEquals(
            "Searching sources... 2 of 3 providers",
            batchStatusSummary(
                sampleState(
                    links.take(2),
                    UniversalSourceResolver.BatchState(
                        status = UniversalSourceResolver.ResolverStatus.LOADING_BATCH,
                        currentBatchTotal = 3,
                        currentBatchDone = 2,
                    ),
                ),
            ),
        )

        assertEquals(
            "6 sources found · 3 providers remaining",
            batchStatusSummary(
                sampleState(
                    links,
                    UniversalSourceResolver.BatchState(
                        status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
                        pendingCount = 3,
                        currentBatchLinksFound = 6,
                    ),
                ),
            ),
        )

        assertEquals(
            "No additional sources found in this batch. · 2 providers remaining",
            batchStatusSummary(
                sampleState(
                    links.take(2),
                    UniversalSourceResolver.BatchState(
                        status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
                        pendingCount = 2,
                        currentBatchLinksFound = 0,
                    ),
                ),
            ),
        )

        assertEquals(
            "All available sources loaded",
            batchStatusSummary(
                sampleState(
                    links,
                    UniversalSourceResolver.BatchState(
                        status = UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED,
                        pendingCount = 0,
                    ),
                ),
            ),
        )

        assertEquals(
            "Stopping after current batch...",
            batchStatusSummary(
                sampleState(
                    links.take(3),
                    UniversalSourceResolver.BatchState(
                        status = UniversalSourceResolver.ResolverStatus.LOADING_NEXT_BATCH,
                        pendingCount = 3,
                        currentBatchTotal = 3,
                        currentBatchDone = 1,
                        autoLoadAll = true,
                        stopRequested = true,
                    ),
                ),
            ),
        )
    }

    @Test
    fun batchStateButtonAvailabilityMatchesResolverStateTable() {
        val manualLoading = UniversalSourceResolver.BatchState(
            status = UniversalSourceResolver.ResolverStatus.LOADING_BATCH,
            pendingCount = 3,
            autoLoadAll = false,
        )
        assertFalse(manualLoading.canLoadMore)
        assertTrue(manualLoading.canLoadAll)

        val paused = UniversalSourceResolver.BatchState(
            status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
            pendingCount = 3,
            autoLoadAll = false,
        )
        assertTrue(paused.canLoadMore)
        assertTrue(paused.canLoadAll)

        val autoActive = UniversalSourceResolver.BatchState(
            status = UniversalSourceResolver.ResolverStatus.LOADING_NEXT_BATCH,
            pendingCount = 3,
            autoLoadAll = true,
            stopRequested = false,
        )
        assertFalse(autoActive.canLoadMore)
        assertFalse(autoActive.canLoadAll)
        assertFalse(autoActive.isStopping)

        val stopping = autoActive.copy(stopRequested = true)
        assertFalse(stopping.canLoadMore)
        assertFalse(stopping.canLoadAll)
        assertTrue(stopping.isStopping)

        val allDone = UniversalSourceResolver.BatchState(
            status = UniversalSourceResolver.ResolverStatus.ALL_PROVIDERS_COMPLETED,
            pendingCount = 0,
        )
        assertFalse(allDone.canLoadMore)
        assertFalse(allDone.canLoadAll)
        assertTrue(allDone.isFinishedAll)
    }

    @Test
    fun stateShowsAllBatchLinksAndTracksCanLoadMore() {
        val links = (1..14).map {
            OnlineLink("S$it", "Host$it", "https://u/$it", null, 1080, false, false, emptyMap(), providerApi = "P$it")
        }
        val state = sampleState(
            links,
            UniversalSourceResolver.BatchState(
                status = UniversalSourceResolver.ResolverStatus.PAUSED_WAITING_FOR_USER,
                pendingCount = 3,
                currentBatchLinksFound = 4,
            ),
            linkIndex = 2,
        )
        assertEquals(14, state.shownLinks)
        assertEquals(0, state.hiddenLinks)
        assertTrue(state.batch?.canLoadMore == true)
        assertFalse(state.batch?.isFinishedAll == true)
    }
}
