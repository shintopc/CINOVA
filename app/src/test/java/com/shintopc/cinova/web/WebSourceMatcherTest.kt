/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import com.shintopc.cinova.online.OnlineDetail
import com.shintopc.cinova.online.OnlineEpisode
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSourceMatcherTest {

    @Test
    fun scoresMovieAndYearMatchesCorrectly() {
        val spec = WebSourceMatcher.QuerySpec(title = "Dune: Part Two", year = 2024, mediaType = "movie")
        val exact = OnlineItem("Dune: Part Two (2024)", "https://p/1", "TestApi", null, type = "Movie")
        val wrongType = OnlineItem("Dune: Part Two", "https://p/2", "TestApi", null, type = "TV Series")
        assertTrue(WebSourceMatcher.scoreCandidate(spec, exact) > WebSourceMatcher.scoreCandidate(spec, wrongType))
    }

    @Test
    fun selectsExactSeasonAndEpisodeData() {
        val detail = OnlineDetail(
            api = "TestApi",
            url = "https://p/show",
            name = "Severance",
            kind = OnlineKind.SERIES,
            type = "TV Series",
            posterUrl = null,
            backgroundUrl = null,
            posterHeaders = emptyMap(),
            plot = null,
            year = 2022,
            tags = emptyList(),
            durationMin = null,
            score = null,
            contentRating = null,
            playData = null,
            episodes = mapOf(
                "" to listOf(
                    OnlineEpisode("ep_s1e1", "Ep 1", 1, 1, null, null, null),
                    OnlineEpisode("ep_s2e3", "Ep 3", 2, 3, null, null, null),
                ),
            ),
            seasonNames = emptyMap(),
            recommendations = emptyList(),
        )
        val picked = WebSourceMatcher.selectPlayData(
            detail,
            WebSourceMatcher.QuerySpec(title = "Severance", mediaType = "tv", season = 2, episode = 3),
        )
        assertEquals("ep_s2e3", picked)
    }

    @Test
    fun discoversAndDeduplicatesSourcesProgressively() = runBlocking {
        val fakeProvider = object : MainAPI() {
            override var name = "FakeStreamProvider"
            override var mainUrl = "https://fake.invalid"
            override suspend fun search(query: String): List<SearchResponse> = listOf(
                newMovieSearchResponse("Interstellar", "https://fake.invalid/interstellar", TvType.Movie),
            )

            override suspend fun load(url: String): LoadResponse =
                newMovieLoadResponse("Interstellar", url, TvType.Movie, "play_interstellar")

            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit,
            ): Boolean {
                delay(20)
                callback(newExtractorLink("FastCDN", "1080p", "https://cdn.invalid/1080.m3u8", ExtractorLinkType.M3U8))
                // Duplicate URL should be deduplicated
                callback(newExtractorLink("DupCDN", "1080p dup", "https://cdn.invalid/1080.m3u8", ExtractorLinkType.M3U8))
                delay(40)
                callback(newExtractorLink("BackupCDN", "720p", "https://cdn.invalid/720.mp4", ExtractorLinkType.VIDEO))
                return true
            }
        }

        val snapshots = WebSourceMatcher.discoverSources(
            spec = WebSourceMatcher.QuerySpec(title = "Interstellar", year = 2014, mediaType = "movie"),
            apis = listOf(fakeProvider),
        ).toList()

        val finalSnap = snapshots.last()
        assertTrue(finalSnap.done)
        assertEquals(2, finalSnap.links.size)
        assertTrue(snapshots.size >= 2)
    }
}
