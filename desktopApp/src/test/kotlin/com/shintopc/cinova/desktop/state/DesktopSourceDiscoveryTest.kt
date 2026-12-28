package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaEpisode
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSeason
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopSourceDiscoveryTest {

    @Test
    fun `home aggregates catalog providers deduplicates alt titles isolates failures and skips search-only`() = runTest {
        val orch = CinovaSourceOrchestrator(homeCacheTtlMs = 0L)

        // 1. Vega catalog provider
        orch.register(object : CinovaSource {
            override val id = "vega_1"
            override val name = "Vega One"
            override val ecosystem = CinovaEcosystem.VEGA
            override val language = "en"
            override val capabilities = CinovaSourceCapabilities(supportsCatalog = true, supportsSearch = true, supportsStreams = true)
            override val status = CinovaSourceStatus.READY
            override suspend fun getHome(page: Int) = mapOf(
                "Latest Movies" to listOf(
                    CinovaMedia(
                        id = "v1",
                        sourceId = id,
                        ecosystem = ecosystem,
                        type = CinovaMediaType.MOVIE,
                        metadata = CinovaMediaMetadata(
                            title = "Manjummel Boys",
                            year = 2024,
                            language = "malayalam",
                            genres = listOf("Thriller"),
                            posterUrl = "https://img.example/mb.jpg",
                        ),
                    ),
                ),
            )
            override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?) =
                if (id == "v1") listOf(CinovaStream("https://cdn.example/v1.mp4", "Vega HD", ecosystem, this.id, quality = "1080p")) else emptyList()
        })

        // 2. Stremio catalog provider returning the same movie with alt title + extra metadata
        orch.register(object : CinovaSource {
            override val id = "stremio_1"
            override val name = "Stremio Cat"
            override val ecosystem = CinovaEcosystem.STREMIO
            override val language = null
            override val capabilities = CinovaSourceCapabilities(supportsCatalog = true, supportsSearch = true, supportsStreams = true)
            override val status = CinovaSourceStatus.READY
            override suspend fun getHome(page: Int) = mapOf(
                "Latest Movies" to listOf(
                    CinovaMedia(
                        id = "tt26458038",
                        sourceId = id,
                        ecosystem = ecosystem,
                        type = CinovaMediaType.MOVIE,
                        metadata = CinovaMediaMetadata(
                            title = "Manjummel Boys (Malayalam)",
                            originalTitle = "Manjummel Boys",
                            year = 2024,
                            description = "A rescue thriller.",
                            genres = listOf("Drama"),
                        ),
                    ),
                ),
            )
        })

        // 3. Failing catalog provider (must NOT block others)
        orch.register(object : CinovaSource {
            override val id = "zangetsu_bad"
            override val name = "Broken Zangetsu"
            override val ecosystem = CinovaEcosystem.ZANGETSU
            override val language = "en"
            override val capabilities = CinovaSourceCapabilities(supportsCatalog = true, supportsSearch = true, supportsStreams = true)
            override val status = CinovaSourceStatus.READY
            override suspend fun getHome(page: Int): Map<String, List<CinovaMedia>> = error("Upstream 503")
        })

        // 4. Search-only provider (must NOT appear in Home catalog calls)
        var searchOnlyHomeCalled = false
        orch.register(object : CinovaSource {
            override val id = "sky_search"
            override val name = "Sky SearchOnly"
            override val ecosystem = CinovaEcosystem.SKYSTREAM
            override val language = "en"
            override val capabilities = CinovaSourceCapabilities(supportsCatalog = false, supportsSearch = true, supportsStreams = true)
            override val status = CinovaSourceStatus.READY
            override suspend fun getHome(page: Int): Map<String, List<CinovaMedia>> {
                searchOnlyHomeCalled = true
                return mapOf("Fake" to emptyList())
            }
            override suspend fun search(query: CinovaSearchQuery) = emptyList<CinovaMedia>()
        })

        val discovery = DesktopDiscoveryController(
            orchestratorProvider = { orch },
            dispatcher = Dispatchers.Unconfined,
        )

        assertEquals(3, discovery.catalogSourceCount)
        assertEquals(1, discovery.searchOnlySourceCount)

        discovery.loadHomeFeeds(force = true)
        advanceUntilIdle()

        assertFalse("Search-only provider must not be called for Home", searchOnlyHomeCalled)
        assertTrue(discovery.isLoaded)
        assertEquals(1, discovery.errors.size)
        assertEquals("zangetsu_bad", discovery.errors.single().sourceId)

        // Deduplicated across Vega + Stremio via originalTitle + year
        assertEquals(1, discovery.allItems.size)
        val merged = discovery.allItems.single()
        assertEquals(2, merged.alternateSources.size)
        assertEquals("A rescue thriller.", merged.metadata.description)
        assertTrue(merged.metadata.genres.containsAll(listOf("Thriller", "Drama")))

        // Real sections created from actual provider rows + language + genre
        val sectionKeys = discovery.sections.map { it.key }
        assertTrue(sectionKeys.contains("latest_movies"))
        assertTrue(sectionKeys.contains("lang_malayalam"))
        assertTrue(sectionKeys.contains("genre_thriller"))
        assertFalse(sectionKeys.contains("popular_movies")) // Not fabricated!

        // Open details & discover playable streams without TMDB
        val details = DesktopMediaDetailsController(
            orchestratorProvider = { orch },
            dispatcher = Dispatchers.Unconfined,
        )
        details.open(DesktopMediaDetailsController.fromMedia(merged))
        details.findMovieStreams()
        advanceUntilIdle()

        assertEquals(1, details.discoveredStreams.size)
        assertEquals("https://cdn.example/v1.mp4", details.discoveredStreams.single().url)
    }

    @Test
    fun `series details and episodes load directly from provider without TMDB`() = runTest {
        val orch = CinovaSourceOrchestrator()
        orch.register(object : CinovaSource {
            override val id = "vega_tv"
            override val name = "Vega TV"
            override val ecosystem = CinovaEcosystem.VEGA
            override val language = "en"
            override val capabilities = CinovaSourceCapabilities(
                supportsCatalog = true,
                supportsSearch = true,
                supportsDetails = true,
                supportsEpisodes = true,
                supportsStreams = true,
            )
            override val status = CinovaSourceStatus.READY
            override suspend fun getDetails(media: CinovaMedia) =
                media.copy(metadata = media.metadata.copy(description = "Full provider synopsis"))
            override suspend fun getSeasons(media: CinovaMedia) = listOf(
                CinovaSeason(
                    number = 1,
                    episodes = listOf(
                        CinovaEpisode(id = "ep_1", number = 1, seasonNumber = 1, title = "Pilot"),
                    ),
                ),
            )
            override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?) =
                if (id == "ep_1") listOf(CinovaStream("https://cdn.example/ep1.m3u8", "Vega HLS", ecosystem, this.id, format = "HLS")) else emptyList()
        })

        val media = CinovaMedia(
            id = "series_1",
            sourceId = "vega_tv",
            ecosystem = CinovaEcosystem.VEGA,
            type = CinovaMediaType.SERIES,
            metadata = CinovaMediaMetadata(title = "Test Series", year = 2025),
        )
        val details = DesktopMediaDetailsController(
            orchestratorProvider = { orch },
            dispatcher = Dispatchers.Unconfined,
        )
        details.open(DesktopMediaDetailsController.fromMedia(media))
        advanceUntilIdle()

        assertEquals("Full provider synopsis", details.resolvedMedia?.metadata?.description)
        assertEquals(1, details.seasons.size)
        assertEquals("Pilot", details.episodes.single().title)

        details.findEpisodeStreams(details.episodes.single())
        advanceUntilIdle()

        assertEquals(1, details.discoveredStreams.size)
        assertEquals("https://cdn.example/ep1.m3u8", details.discoveredStreams.single().url)
    }
}
