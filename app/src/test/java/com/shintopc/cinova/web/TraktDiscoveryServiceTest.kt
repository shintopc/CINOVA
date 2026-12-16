/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import com.shintopc.cinova.ui.screens.home.v2.HomeCatalogItem
import com.shintopc.cinova.ui.screens.home.v2.HomeContentLang
import com.shintopc.cinova.ui.screens.home.v2.HomeMediaKind
import com.shintopc.cinova.ui.screens.home.v2.MalayalamHomeFeedCoordinator
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class TraktDiscoveryServiceTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        TraktDiscoveryService.clearCache()
        TraktDiscoveryService.baseUrlOverride = server.url("").toString().trimEnd('/')
        TraktDiscoveryService.clientOverride = OkHttpClient()
        TraktDiscoveryService.clientIdOverride = "test_trakt_client_id"
    }

    @After
    fun tearDown() {
        TraktDiscoveryService.clearCache()
        TraktDiscoveryService.baseUrlOverride = null
        TraktDiscoveryService.clientOverride = null
        TraktDiscoveryService.clientIdOverride = null
        runCatching { server.close() }
    }

    @Test
    fun unconfiguredClientIdReportsNotConfiguredAndMakesNoRequests() = runBlocking {
        TraktDiscoveryService.clientIdOverride = ""
        assertEquals(TraktDiscoveryService.ConnectionStatus.NOT_CONFIGURED, TraktDiscoveryService.currentStatus(null))
        assertFalse(TraktDiscoveryService.isDiscoveryActive(null))

        val res = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.TRENDING_MOVIES)
        assertTrue(res is TraktDiscoveryService.TraktResult.Error)
        assertEquals(TraktDiscoveryService.ConnectionStatus.NOT_CONFIGURED, (res as TraktDiscoveryService.TraktResult.Error).status)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun testConnectionReturnsConnectedAndSendsOfficialHeaders() = runBlocking {
        server.enqueue(
            MockResponse(
                code = 200,
                body = """[{"watchers":120,"movie":{"title":"Manichitrathazhu","year":1993,"ids":{"trakt":101,"tmdb":501}}}]""",
            ),
        )
        val check = TraktDiscoveryService.testConnection(null, "my_valid_client_id")
        assertEquals(TraktDiscoveryService.ConnectionStatus.CONNECTED, check.status)

        val req = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/movies/trending?page=1&limit=1", req.target)
        assertEquals("2", req.headers["trakt-api-version"])
        assertEquals("my_valid_client_id", req.headers["trakt-api-key"])
    }

    @Test
    fun invalidClientIdProducesInvalidClientIdStatus() = runBlocking {
        server.enqueue(MockResponse(code = 401, body = """{"error":"invalid_client"}"""))
        val check = TraktDiscoveryService.testConnection(null, "bad_key")
        assertEquals(TraktDiscoveryService.ConnectionStatus.INVALID_CLIENT_ID, check.status)
    }

    @Test
    fun parsesAllFiveDiscoverySectionsCorrectly() = runBlocking {
        val trendingMoviesBody = """[{"watchers":55,"movie":{"title":"Premam","year":2015,"ids":{"trakt":1,"tmdb":11,"imdb":"tt4679210"}}}]"""
        val popularMoviesBody = """[{"title":"Drishyam","year":2013,"ids":{"trakt":2,"tmdb":12}}]"""
        val anticipatedMoviesBody = """[{"list_count":990,"movie":{"title":"Upcoming Hit","year":2027,"ids":{"trakt":3,"tmdb":13}}}]"""
        val trendingShowsBody = """[{"watchers":42,"show":{"title":"Kerala Crime Files","year":2023,"ids":{"trakt":4,"tmdb":14}}}]"""
        val popularShowsBody = """[{"title":"Poacher","year":2024,"ids":{"trakt":5,"tmdb":15}}]"""

        server.enqueue(MockResponse(code = 200, body = trendingMoviesBody))
        server.enqueue(MockResponse(code = 200, body = popularMoviesBody))
        server.enqueue(MockResponse(code = 200, body = anticipatedMoviesBody))
        server.enqueue(MockResponse(code = 200, body = trendingShowsBody))
        server.enqueue(MockResponse(code = 200, body = popularShowsBody))

        val tm = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.TRENDING_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        val pm = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.POPULAR_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        val am = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.ANTICIPATED_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        val ts = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.TRENDING_SHOWS) as TraktDiscoveryService.TraktResult.Ok
        val ps = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.POPULAR_SHOWS) as TraktDiscoveryService.TraktResult.Ok

        assertEquals(11L, tm.items.single().tmdbId)
        assertEquals(12L, pm.items.single().tmdbId)
        assertEquals(990, am.items.single().metricCount)
        assertEquals(14L, ts.items.single().tmdbId)
        assertEquals(15L, ps.items.single().tmdbId)
    }

    @Test
    fun cacheHitAndClearCacheInvalidationWork() = runBlocking {
        server.enqueue(MockResponse(code = 200, body = """[{"title":"First","year":2025,"ids":{"trakt":1,"tmdb":100}}]"""))
        server.enqueue(MockResponse(code = 200, body = """[{"title":"Refreshed","year":2026,"ids":{"trakt":2,"tmdb":200}}]"""))

        val first = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.POPULAR_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        assertFalse(first.fromCache)
        assertEquals("First", first.items.single().title)

        val cached = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.POPULAR_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        assertTrue(cached.fromCache)
        assertEquals(1, server.requestCount)

        TraktDiscoveryService.clearCache()
        val fresh = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.POPULAR_MOVIES) as TraktDiscoveryService.TraktResult.Ok
        assertFalse(fresh.fromCache)
        assertEquals("Refreshed", fresh.items.single().title)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun serverErrorRetriesWithBackoffAndFallsBackToStaleOrError() = runBlocking {
        server.enqueue(MockResponse(code = 503, body = "unavailable"))
        server.enqueue(MockResponse(code = 503, body = "unavailable"))
        server.enqueue(MockResponse(code = 503, body = "unavailable"))

        val res = TraktDiscoveryService.getSection(null, TraktDiscoveryService.Section.TRENDING_MOVIES)
        assertTrue(res is TraktDiscoveryService.TraktResult.Error)
        assertEquals(TraktDiscoveryService.ConnectionStatus.API_UNAVAILABLE, (res as TraktDiscoveryService.TraktResult.Error).status)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun hybridMergeDeduplicatesByTmdbIdAndExcludesDuplicatesAcrossSections() {
        val m1 = HomeCatalogItem("tmdb_movie_10", "Movie A", HomeContentLang.ENGLISH, HomeMediaKind.MOVIE, "https://img/a.jpg")
        val m2 = HomeCatalogItem("tmdb_movie_20", "Movie B", HomeContentLang.MALAYALAM, HomeMediaKind.MOVIE, "https://img/b.jpg")
        val m1Dup = HomeCatalogItem("tmdb_movie_10", "Movie A Dup", HomeContentLang.ENGLISH, HomeMediaKind.MOVIE, "https://img/a2.jpg")
        val noPoster = HomeCatalogItem("tmdb_movie_30", "Broken", HomeContentLang.ENGLISH, HomeMediaKind.MOVIE, null)

        val merged = MalayalamHomeFeedCoordinator.mergeHybridItems(
            primary = listOf(m1, noPoster),
            secondary = listOf(m1Dup, m2),
        )
        assertEquals(listOf("tmdb_movie_10", "tmdb_movie_20"), merged.map { it.id })

        val popularWithoutTrending = MalayalamHomeFeedCoordinator.mergeHybridItems(
            primary = listOf(m1, m2),
            secondary = emptyList(),
            excludeIds = setOf("tmdb_movie_10"),
        )
        assertEquals(listOf("tmdb_movie_20"), popularWithoutTrending.map { it.id })
    }
}
