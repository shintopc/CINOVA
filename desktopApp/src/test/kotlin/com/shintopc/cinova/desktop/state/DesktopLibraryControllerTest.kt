package com.shintopc.cinova.desktop.state

import androidx.compose.ui.graphics.Color
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopLibraryControllerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun newController(bFile: File, hFile: File, throttleMs: Long = 5_000L): DesktopLibraryController {
        val bStore = OnlineBookmarksStore()
        val hStore = OnlineHistoryStore()
        return DesktopLibraryController(
            bookmarksProvider = { bStore },
            historyProvider = { hStore },
            bookmarksFileProvider = { bFile },
            historyFileProvider = { hFile },
            throttleMs = throttleMs,
        ).also { it.refresh() }
    }

    @Test
    fun `watchlist prevents duplicates separates movies and series and persists across reloads`() {
        val bFile = File(temp.root, "online_bookmarks.json")
        val hFile = File(temp.root, "online_history.json")
        val first = newController(bFile, hFile)

        val movie = DesktopMediaItem("tmdb:100", "Dune", "Movie", 2021, "8.0", "HD", Color.Red)
        val series = DesktopMediaItem("tmdb:100", "Dune Show", "Series", 2024, "7.8", "TV", Color.Blue)

        assertTrue(first.toggleWatchlist(movie))
        assertTrue(first.toggleWatchlist(series))
        assertEquals(2, first.watchlist.size)
        assertEquals(1, first.filteredWatchlist("Movie").size)
        assertEquals(1, first.filteredWatchlist("Series").size)

        // Reload simulates app restart
        val reloaded = newController(bFile, hFile)
        assertEquals(2, reloaded.watchlist.size)
        assertTrue(reloaded.isInWatchlist(movie))
        assertTrue(reloaded.isInWatchlist(series))

        // Toggle removes movie only
        assertFalse(reloaded.toggleWatchlist(movie))
        assertEquals(1, reloaded.watchlist.size)
        assertFalse(reloaded.isInWatchlist(movie))
        assertTrue(reloaded.isInWatchlist(series))
    }

    @Test
    fun `continue watching tracks progress throttles writes resumes and marks completion`() {
        val bFile = File(temp.root, "online_bookmarks.json")
        val hFile = File(temp.root, "online_history.json")
        val ctrl = newController(bFile, hFile, throttleMs = 5_000L)

        val movieMeta = PlaybackMetadata(
            title = "Inception",
            mediaApi = "tmdb",
            mediaId = "tmdb:movie:27205",
            isLive = false,
            contentType = "Movie",
        )
        ctrl.recordProgress(movieMeta, positionMs = 120_000L, durationMs = 600_000L, force = true, nowMs = 1_000L)
        assertEquals(1, ctrl.continueWatching.size)
        assertEquals(120_000L, ctrl.resumePositionFor("tmdb", "tmdb:movie:27205"))

        // Throttled write inside 5s window should be ignored when force=false
        ctrl.recordProgress(movieMeta, positionMs = 125_000L, durationMs = 600_000L, force = false, nowMs = 2_000L)
        assertEquals(120_000L, ctrl.resumePositionFor("tmdb", "tmdb:movie:27205"))

        // Forced write saves immediately (e.g. pause/stop/exit)
        ctrl.recordProgress(movieMeta, positionMs = 240_000L, durationMs = 600_000L, force = true, nowMs = 2_500L)
        assertEquals(240_000L, ctrl.resumePositionFor("tmdb", "tmdb:movie:27205"))

        // Reload simulates restart
        val reloaded = newController(bFile, hFile)
        assertEquals(1, reloaded.continueWatching.size)
        assertEquals(240_000L, reloaded.resumePositionFor("tmdb", "tmdb:movie:27205"))

        // Completing movie removes it from Continue Watching and returns resume=0
        reloaded.recordProgress(movieMeta, positionMs = 590_000L, durationMs = 600_000L, force = true, nowMs = 10_000L)
        assertEquals(0, reloaded.continueWatching.size)
        assertEquals(0L, reloaded.resumePositionFor("tmdb", "tmdb:movie:27205"))
    }

    @Test
    fun `continue watching tracks TV series episodes independently`() {
        val bFile = File(temp.root, "online_bookmarks.json")
        val hFile = File(temp.root, "online_history.json")
        val ctrl = newController(bFile, hFile)

        val ep1 = PlaybackMetadata(
            title = "Andor",
            mediaApi = "tmdb",
            mediaId = "tmdb:tv:83867",
            episodeData = "tmdb:tv:83867:s1:e1",
            episodeLabel = "S1 E1",
            isEpisode = true,
        )
        val ep2 = ep1.copy(episodeData = "tmdb:tv:83867:s1:e2", episodeLabel = "S1 E2")

        ctrl.recordProgress(ep1, positionMs = 600_000L, durationMs = 2_400_000L, force = true, nowMs = 1_000L)
        ctrl.recordProgress(ep2, positionMs = 900_000L, durationMs = 2_400_000L, force = true, nowMs = 2_000L)

        assertEquals(600_000L, ctrl.resumePositionFor("tmdb", "tmdb:tv:83867:s1:e1"))
        assertEquals(900_000L, ctrl.resumePositionFor("tmdb", "tmdb:tv:83867:s1:e2"))
        assertEquals(1, ctrl.continueWatching.size) // single series continuation row
        assertEquals("S1 E2", ctrl.continueWatching.first().episodeLabel)
    }
}
