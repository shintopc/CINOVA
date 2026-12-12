/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class TmdbDiscoveryServiceTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        TmdbDiscoveryService.clearCache()
        TmdbDiscoveryService.baseUrlOverride = server.url("/3").toString()
        TmdbDiscoveryService.clientOverride = OkHttpClient()
        TmdbDiscoveryService.tokenOverride = "test_tmdb_v3_key"
    }

    @After
    fun tearDown() {
        TmdbDiscoveryService.clearCache()
        TmdbDiscoveryService.baseUrlOverride = null
        TmdbDiscoveryService.clientOverride = null
        TmdbDiscoveryService.tokenOverride = null
        runCatching { server.close() }
    }

    @Test
    fun languageSpecificSectionsSendOriginalLanguageFilters() = runBlocking {
        val cases = listOf(
            "latest_en" to "en",
            "latest_hi" to "hi",
            "latest_ml" to "ml",
            "latest_ta" to "ta",
        )
        for ((sectionKey, expectedLang) in cases) {
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .body("""{"page":1,"total_pages":3,"results":[{"id":101,"title":"Test $expectedLang","original_language":"$expectedLang","release_date":"2026-01-15","poster_path":"/p.jpg","vote_average":7.8}]}""")
                    .build(),
            )
            val res = TmdbDiscoveryService.getSection(null, sectionKey, page = 1, forceRefresh = true)
            assertTrue(res is TmdbDiscoveryService.TmdbResult.Ok)
            val req = server.takeRequest(2, TimeUnit.SECONDS)!!
            assertTrue("Expected with_original_language=$expectedLang in ${req.url}", req.url.queryParameter("with_original_language") == expectedLang)
        }
    }

    @Test
    fun parsesMissingPostersAndReleaseDatesGracefully() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"page":2,"total_pages":5,"results":[{"id":55,"title":"No Poster Movie","original_language":"ml","release_date":"","poster_path":null,"vote_average":0.0}]}""")
                .build(),
        )
        val res = TmdbDiscoveryService.getSection(null, "popular_movies", page = 2, forceRefresh = true)
        assertTrue(res is TmdbDiscoveryService.TmdbResult.Ok)
        val ok = res as TmdbDiscoveryService.TmdbResult.Ok
        assertEquals("2", ok.data["page"].toString())
        assertEquals("true", ok.data["hasNext"].toString())
        val item = ok.data["items"]!!.toString()
        assertTrue(item.contains("No Poster Movie"))
        assertFalse(item.contains("image.tmdb.org"))
    }

    @Test
    fun genreDiscoveryPassesFiltersAndPagination() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"page":2,"total_pages":2,"results":[{"id":999,"name":"Dark","original_language":"de","first_air_date":"2017-12-01","vote_average":8.7}]}""")
                .build(),
        )
        val res = TmdbDiscoveryService.discover(
            context = null,
            mediaType = "tv",
            genreId = 9648,
            language = "ml",
            year = 2025,
            minRating = 7.5,
            sortBy = "rating",
            page = 2,
        )
        assertTrue(res is TmdbDiscoveryService.TmdbResult.Ok)
        val ok = res as TmdbDiscoveryService.TmdbResult.Ok
        assertEquals("false", ok.data["hasNext"].toString())
        val req = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("9648", req.url.queryParameter("with_genres"))
        assertEquals("ml", req.url.queryParameter("with_original_language"))
        assertEquals("2025", req.url.queryParameter("first_air_date_year"))
        assertEquals("7.5", req.url.queryParameter("vote_average.gte"))
        assertEquals("vote_average.desc", req.url.queryParameter("sort_by"))
        assertEquals("2", req.url.queryParameter("page"))
    }

    @Test
    fun cachesHitsAndCoalescesConcurrentRequests() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .headersDelay(120, TimeUnit.MILLISECONDS)
                .body("""{"page":1,"total_pages":1,"results":[{"id":1,"title":"Inception","original_language":"en"}]}""")
                .build(),
        )
        val a = async { TmdbDiscoveryService.getSection(null, "trending_movies", 1) }
        val b = async { TmdbDiscoveryService.getSection(null, "trending_movies", 1) }
        val resA = a.await()
        val resB = b.await()
        assertTrue(resA is TmdbDiscoveryService.TmdbResult.Ok)
        assertTrue(resB is TmdbDiscoveryService.TmdbResult.Ok)
        assertEquals(1, server.requestCount)

        // Subsequent call hits memory cache
        val resC = TmdbDiscoveryService.getSection(null, "trending_movies", 1)
        assertTrue((resC as TmdbDiscoveryService.TmdbResult.Ok).fromCache)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun handlesUnauthorizedAndRateLimitErrors() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("{}").build())
        val unauth = TmdbDiscoveryService.getSection(null, "upcoming", 1, forceRefresh = true)
        assertTrue(unauth is TmdbDiscoveryService.TmdbResult.Error)
        assertEquals("TMDB_UNAUTHORIZED", (unauth as TmdbDiscoveryService.TmdbResult.Error).code)

        server.enqueue(MockResponse.Builder().code(429).body("{}").build())
        val limited = TmdbDiscoveryService.getSection(null, "top_rated", 1, forceRefresh = true)
        assertTrue(limited is TmdbDiscoveryService.TmdbResult.Error)
        assertEquals("TMDB_RATE_LIMITED", (limited as TmdbDiscoveryService.TmdbResult.Error).code)
    }
}
