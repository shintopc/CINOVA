package com.shintopc.cinova.desktop.state

import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopMediaDetailsControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parses provider-native and legacy targets without requiring TMDB`() {
        val movieMedia = CinovaMedia(
            id = "vega://movie/101",
            sourceId = "vega_1",
            ecosystem = CinovaEcosystem.VEGA,
            type = CinovaMediaType.MOVIE,
            metadata = CinovaMediaMetadata(
                title = "Solaris",
                year = 2025,
                originalTitle = "Solyaris",
                alternativeTitles = listOf("Solaris Reloaded"),
            ),
        )
        val movieTarget = DesktopMediaDetailsController.fromMedia(movieMedia)
        assertEquals("cinova:movie:solyaris:2025", movieTarget.stableMediaId)
        assertEquals(CinovaMediaType.MOVIE, movieTarget.mediaType)
        assertEquals("Solyaris", movieTarget.originalTitle)
        assertEquals(listOf("Solaris Reloaded"), movieTarget.alternativeTitles)

        val legacyTvCard = DesktopMediaItem("tmdb:tv:202", "Legacy Show", "Series", 2024, "8.5", "TV", Color.White)
        val legacyTarget = DesktopMediaDetailsController.parseTarget(legacyTvCard)
        assertEquals("tmdb:tv:202", legacyTarget.stableMediaId)
        assertEquals(CinovaMediaType.SERIES, legacyTarget.mediaType)

        val epData = DesktopMediaDetailsController.parseEpisodeData("cinova:series:horizon:2025:s2:e5")
        assertEquals(Triple("cinova:series:horizon:2025", 2, 5), epData)
        assertNull(DesktopMediaDetailsController.parseEpisodeData("cinova:movie:solaris:2025"))
    }

    @Test
    fun `distinguishes movie and episode search queries with original and alternative titles`() {
        val ctrl = DesktopMediaDetailsController(
            orchestratorProvider = { CinovaSourceOrchestrator() },
            dispatcher = Dispatchers.Unconfined,
        )

        ctrl.open(
            MediaDetailsTarget(
                stableMediaId = "cinova:movie:solaris:2025",
                mediaType = CinovaMediaType.MOVIE,
                fallbackTitle = "Solaris",
                year = 2025,
                originalTitle = "Solyaris",
                alternativeTitles = listOf("Solaris Alt"),
            ),
        )
        val mq = ctrl.buildMovieQuery()!!
        assertEquals("Solaris", mq.text)
        assertEquals(CinovaMediaType.MOVIE, mq.mediaType)
        assertEquals("Solyaris", mq.originalTitle)
        assertEquals(listOf("Solaris Alt"), mq.alternativeTitles)
        assertNull(mq.season)
        assertNull(mq.episode)

        ctrl.open(
            MediaDetailsTarget(
                stableMediaId = "cinova:series:horizon:2024",
                mediaType = CinovaMediaType.SERIES,
                fallbackTitle = "Horizon",
                year = 2024,
            ),
        )
        val eq = ctrl.buildEpisodeQuery(seasonNumber = 2, episodeNumber = 5, episodeTitle = "Echo")!!
        assertEquals("Horizon", eq.text)
        assertEquals(CinovaMediaType.SERIES, eq.mediaType)
        assertEquals(2, eq.season)
        assertEquals(5, eq.episode)
        assertEquals("Echo", eq.episodeTitle)
    }

    @Test
    fun `removing watchlist does not delete episode history and supports mark watched unwatched`() {
        val bookmarksFile = tempFolder.newFile("online_bookmarks.json")
        val historyFile = tempFolder.newFile("online_history.json")
        val bookmarks = OnlineBookmarksStore()
        val history = OnlineHistoryStore()
        val lib = DesktopLibraryController(
            bookmarksProvider = { bookmarks },
            historyProvider = { history },
            bookmarksFileProvider = { bookmarksFile },
            historyFileProvider = { historyFile },
            throttleMs = 0L,
        )

        val seriesCard = DesktopMediaItem("cinova:series:my-series:2024", "My Series", "Series", 2024, "8.8", "TV", Color.White)
        assertTrue(lib.toggleWatchlist(seriesCard))
        assertTrue(lib.isInWatchlist(seriesCard))

        lib.markEpisodeWatched("cinova:series:my-series:2024", "My Series", null, seasonNumber = 1, episodeNumber = 1, runtimeMinutes = 40)
        val prog = lib.progressFor("cinova", "cinova:series:my-series:2024:s1:e1")
        assertNotNull(prog)
        assertTrue(prog!!.finished)

        // Remove from Watchlist — history must remain intact
        assertFalse(lib.toggleWatchlist(seriesCard))
        assertFalse(lib.isInWatchlist(seriesCard))
        assertTrue(lib.progressFor("cinova", "cinova:series:my-series:2024:s1:e1")!!.finished)

        // Mark unwatched clears that episode
        lib.markEpisodeUnwatched("cinova:series:my-series:2024", seasonNumber = 1, episodeNumber = 1)
        assertNull(lib.progressFor("cinova", "cinova:series:my-series:2024:s1:e1"))
    }
}
