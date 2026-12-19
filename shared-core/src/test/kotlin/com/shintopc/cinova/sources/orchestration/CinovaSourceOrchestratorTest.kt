package com.shintopc.cinova.sources.orchestration

import com.shintopc.cinova.sources.api.CinovaSource
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaMediaMetadata
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSourceCapabilities
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CinovaSourceOrchestratorTest {

    private fun fakeSource(
        id: String,
        eco: CinovaEcosystem,
        onSearch: suspend (CinovaSearchQuery) -> List<CinovaMedia> = { emptyList() },
        onStreams: suspend () -> List<CinovaStream> = { emptyList() },
    ) = object : CinovaSource {
        override val id = id
        override val name = id
        override val ecosystem = eco
        override val language = "en"
        override val capabilities = CinovaSourceCapabilities(supportsSearch = true, supportsStreams = true)
        override val status = CinovaSourceStatus.READY
        override suspend fun search(query: CinovaSearchQuery) = onSearch(query)
        override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?) = onStreams()
    }

    @Test
    fun `isolates failing providers and deduplicates equivalent titles preserving sources`() = runTest {
        val orch = CinovaSourceOrchestrator()
        orch.register(
            fakeSource(
                "stremio_1",
                CinovaEcosystem.STREMIO,
                onSearch = {
                    listOf(
                        CinovaMedia("id1", "stremio_1", CinovaEcosystem.STREMIO, CinovaMediaType.MOVIE, CinovaMediaMetadata("Dune", year = 2021)),
                    )
                },
                onStreams = {
                    listOf(CinovaStream("https://a.example/dune.m3u8", "Stremio", CinovaEcosystem.STREMIO, "stremio_1", "1080p"))
                },
            ),
        )
        orch.register(
            fakeSource(
                "vega_1",
                CinovaEcosystem.VEGA,
                onSearch = {
                    listOf(
                        CinovaMedia("id2", "vega_1", CinovaEcosystem.VEGA, CinovaMediaType.MOVIE, CinovaMediaMetadata("Dune", year = 2021, rating = "8.0")),
                    )
                },
                onStreams = {
                    listOf(CinovaStream("https://b.example/dune.mp4", "Vega", CinovaEcosystem.VEGA, "vega_1", "720p"))
                },
            ),
        )
        orch.register(
            fakeSource("broken", CinovaEcosystem.ZANGETSU, onSearch = { error("Boom") }),
        )

        val events = orch.search(CinovaSearchQuery("Dune")).toList()
        val completed = events.filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertEquals(1, completed.aggregated.size)
        assertEquals(2, completed.aggregated.first().alternateSources.size)
        assertEquals("8.0", completed.aggregated.first().metadata.rating)
        assertEquals(1, completed.errors.size)
        assertEquals("broken", completed.errors.first().sourceId)

        val (streams, streamErrors) = orch.collectStreams("id1", CinovaMediaType.MOVIE)
        assertEquals(2, streams.size)
        assertTrue(streamErrors.isEmpty())
    }
}
