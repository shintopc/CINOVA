package com.shintopc.cinova.sources.discovery

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.model.CinovaMediaType
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbDesktopClientTest {

    @Test
    fun `rejects blank key and parses trending movies via MockWebServer`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        {"results":[
                          {"id":101,"media_type":"movie","title":"Sample Film","release_date":"2026-05-01","vote_average":8.4,"poster_path":"/p.jpg","backdrop_path":"/b.jpg","overview":"Plot"},
                          {"id":202,"media_type":"tv","name":"Sample Show","first_air_date":"2025-10-12","vote_average":7.9}
                        ]}
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.start()
            val client = TmdbDesktopClient(http, baseUrl = server.url("/3").toString())

            assertTrue(client.trending("").isFailure)

            val items = client.trending("test-key").getOrThrow()
            assertEquals(2, items.size)
            assertEquals("Sample Film", items[0].metadata.title)
            assertEquals(CinovaMediaType.MOVIE, items[0].type)
            assertEquals(2026, items[0].metadata.year)
            assertEquals("8.4", items[0].metadata.rating)
            assertTrue(items[0].metadata.posterUrl!!.endsWith("/p.jpg"))
            assertEquals(CinovaMediaType.SERIES, items[1].type)
        }
    }

    @Test
    fun `parses movieDetails with imdb certification cast similar and recommendations`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        {
                          "id": 550,
                          "imdb_id": "tt0137523",
                          "title": "Sample Movie",
                          "original_title": "Original Sample",
                          "overview": "Detailed overview.",
                          "release_date": "2024-03-10",
                          "runtime": 128,
                          "vote_average": 8.6,
                          "original_language": "en",
                          "poster_path": "/mp.jpg",
                          "backdrop_path": "/mb.jpg",
                          "genres": [{"id": 18, "name": "Drama"}, {"id": 53, "name": "Thriller"}],
                          "production_companies": [{"id": 1, "name": "Acme Pictures"}],
                          "release_dates": {
                            "results": [
                              {"iso_3166_1": "US", "release_dates": [{"certification": "R"}]}
                            ]
                          },
                          "credits": {
                            "cast": [{"name": "Alice Doe", "character": "Lead", "profile_path": "/a.jpg"}]
                          },
                          "similar": {
                            "results": [{"id": 777, "title": "Similar Film", "release_date": "2022-01-01", "vote_average": 7.1}]
                          },
                          "recommendations": {
                            "results": [{"id": 888, "title": "Recommended Film", "release_date": "2023-06-05", "vote_average": 7.8}]
                          }
                        }
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.start()
            val client = TmdbDesktopClient(http, baseUrl = server.url("/3").toString())
            val d = client.movieDetails("secret-key", 550).getOrThrow()

            assertEquals(550, d.id)
            assertEquals("tt0137523", d.imdbId)
            assertEquals("Sample Movie", d.title)
            assertEquals("Original Sample", d.originalTitle)
            assertEquals(128, d.runtimeMinutes)
            assertEquals("R", d.certification)
            assertEquals(listOf("Drama", "Thriller"), d.genres)
            assertEquals(listOf("Acme Pictures"), d.productionCompanies)
            assertEquals(1, d.cast.size)
            assertEquals("Alice Doe", d.cast[0].name)
            assertEquals(1, d.similar.size)
            assertEquals(1, d.recommendations.size)
        }
    }

    @Test
    fun `parses seriesDetails and seasonEpisodes and redacts API key on error`() = runTest {
        val http = createDefaultHttpClientProvider()
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = """
                        {
                          "id": 900,
                          "name": "Sample Series",
                          "first_air_date": "2021-09-01",
                          "last_air_date": "2024-05-01",
                          "number_of_seasons": 2,
                          "number_of_episodes": 16,
                          "status": "Ended",
                          "vote_average": 8.9,
                          "external_ids": {"imdb_id": "tt1234567"},
                          "genres": [{"name": "Sci-Fi"}],
                          "seasons": [
                            {"season_number": 0, "name": "Specials", "episode_count": 2},
                            {"season_number": 1, "name": "Season 1", "episode_count": 8},
                            {"season_number": 2, "name": "Season 2", "episode_count": 8}
                          ]
                        }
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.enqueue(
                MockResponse(
                    body = """
                        {
                          "episodes": [
                            {"season_number": 1, "episode_number": 1, "name": "Pilot", "overview": "Start", "air_date": "2021-09-01", "runtime": 48, "still_path": "/s1e1.jpg", "vote_average": 8.3},
                            {"season_number": 1, "episode_number": 2, "name": ""}
                          ]
                        }
                    """.trimIndent(),
                    headers = headersOf("Content-Type", "application/json"),
                ),
            )
            server.enqueue(MockResponse(code = 401, body = "Invalid API key: super-secret-tmdb-key"))
            server.start()

            val client = TmdbDesktopClient(http, baseUrl = server.url("/3").toString())
            val s = client.seriesDetails("super-secret-tmdb-key", 900).getOrThrow()
            assertEquals("tt1234567", s.imdbId)
            assertEquals(3, s.seasons.size)
            assertEquals(0, s.seasons[0].seasonNumber)
            assertEquals("Specials", s.seasons[0].name)

            val eps = client.seasonEpisodes("super-secret-tmdb-key", 900, 1).getOrThrow()
            assertEquals(2, eps.size)
            assertEquals("Pilot", eps[0].name)
            assertEquals(48, eps[0].runtimeMinutes)
            assertTrue(eps[0].stillUrl!!.endsWith("/s1e1.jpg"))
            assertEquals("Episode 2", eps[1].name)

            val err = client.movieDetails("super-secret-tmdb-key", 1).exceptionOrNull()!!
            assertFalse(err.message.orEmpty().contains("super-secret-tmdb-key"))
        }
    }

    @Test
    fun `next episode helper handles mid-season transition and finale`() {
        val seasons = listOf(
            TmdbSeasonSummary(0, "Specials", 2),
            TmdbSeasonSummary(1, "Season 1", 3),
            TmdbSeasonSummary(2, "Season 2", 4),
        )
        val s1Eps = listOf(
            TmdbEpisodeDetail(1, 1, "One"),
            TmdbEpisodeDetail(1, 2, "Two"),
            TmdbEpisodeDetail(1, 3, "Three"),
        )
        val mid = TmdbNextEpisodeHelper.findNextEpisode(seasons, 1, 1, s1Eps)
        assertEquals(NextEpisodeRef(1, 2, "Two"), mid)

        val transition = TmdbNextEpisodeHelper.findNextEpisode(seasons, 1, 3, s1Eps)
        assertEquals(NextEpisodeRef(2, 1, "Episode 1"), transition)

        val fromSpecial = TmdbNextEpisodeHelper.findNextEpisode(seasons, 0, 2, emptyList())
        assertEquals(NextEpisodeRef(1, 1, "Episode 1"), fromSpecial)

        val finale = TmdbNextEpisodeHelper.findNextEpisode(seasons, 2, 4, emptyList())
        assertNull(finale)
    }
}
