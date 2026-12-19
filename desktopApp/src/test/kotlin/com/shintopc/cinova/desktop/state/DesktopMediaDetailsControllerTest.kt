package com.shintopc.cinova.desktop.state

import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import com.shintopc.cinova.sources.discovery.TmdbDesktopClient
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
    fun `parses TMDB movie tv and episode targets accurately`() {
        val movieCard = DesktopMediaItem("tmdb:101", "Movie", "Movie", 2025, "8.0", "HD", Color.White)
        val movieTarget = DesktopMediaDetailsController.parseTarget(movieCard)!!
        assertEquals(101, movieTarget.tmdbId)
        assertEquals(CinovaMediaType.MOVIE, movieTarget.mediaType)
        assertEquals("tmdb:movie:101", movieTarget.stableMediaId)

        val tvCard = DesktopMediaItem("tmdb:tv:202", "Show", "Series", 2025, "8.5", "TV", Color.White)
        val tvTarget = DesktopMediaDetailsController.parseTarget(tvCard)!!
        assertEquals(202, tvTarget.tmdbId)
        assertEquals(CinovaMediaType.SERIES, tvTarget.mediaType)
        assertEquals("tmdb:tv:202", tvTarget.stableMediaId)

        val epCard = DesktopMediaItem("tmdb:tv:202:s1:e4", "Show", "S1 E4", 2025, "—", "S1 E4", Color.White)
        val epTarget = DesktopMediaDetailsController.parseTarget(epCard)!!
        assertEquals(202, epTarget.tmdbId)
        assertEquals(CinovaMediaType.SERIES, epTarget.mediaType)

        assertNull(DesktopMediaDetailsController.parseTarget(DesktopMediaItem("local_1", "Local", "Video", 0, "—", "HD", Color.White)))
        assertEquals(Triple(202, 1, 4), DesktopMediaDetailsController.parseEpisodeData("tmdb:tv:202:s1:e4"))
        assertNull(DesktopMediaDetailsController.parseEpisodeData("tmdb:movie:101"))
    }

    @Test
    fun `distinguishes movie and episode search queries`() {
        val ctrl = DesktopMediaDetailsController(
            tmdbClientProvider = { TmdbDesktopClient(createDefaultHttpClientProvider()) },
            apiKeyProvider = { "" },
            orchestratorProvider = { CinovaSourceOrchestrator() },
            dispatcher = Dispatchers.Unconfined,
        )

        ctrl.open(MediaDetailsTarget(tmdbId = 42, mediaType = CinovaMediaType.MOVIE, fallbackTitle = "Solaris"))
        val mq = ctrl.buildMovieQuery()!!
        assertEquals("Solaris", mq.text)
        assertEquals(CinovaMediaType.MOVIE, mq.mediaType)
        assertEquals(42, mq.tmdbId)
        assertNull(mq.season)
        assertNull(mq.episode)

        ctrl.open(MediaDetailsTarget(tmdbId = 99, mediaType = CinovaMediaType.SERIES, fallbackTitle = "Horizon"))
        val eq = ctrl.buildEpisodeQuery(seasonNumber = 2, episodeNumber = 5, episodeTitle = "Echo")!!
        assertEquals("Horizon", eq.text)
        assertEquals(CinovaMediaType.SERIES, eq.mediaType)
        assertEquals(99, eq.tmdbId)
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

        val seriesCard = DesktopMediaItem("tmdb:tv:300", "My Series", "Series", 2024, "8.8", "TV", Color.White)
        assertTrue(lib.toggleWatchlist(seriesCard))
        assertTrue(lib.isInWatchlist(seriesCard))

        lib.markEpisodeWatched("tmdb:tv:300", "My Series", null, seasonNumber = 1, episodeNumber = 1, runtimeMinutes = 40)
        val prog = lib.progressFor("tmdb", "tmdb:tv:300:s1:e1")
        assertNotNull(prog)
        assertTrue(prog!!.finished)

        // Remove from Watchlist — history must remain intact
        assertFalse(lib.toggleWatchlist(seriesCard))
        assertFalse(lib.isInWatchlist(seriesCard))
        assertTrue(lib.progressFor("tmdb", "tmdb:tv:300:s1:e1")!!.finished)

        // Mark unwatched clears that episode
        lib.markEpisodeUnwatched("tmdb:tv:300", seasonNumber = 1, episodeNumber = 1)
        assertNull(lib.progressFor("tmdb", "tmdb:tv:300:s1:e1"))
    }
}
