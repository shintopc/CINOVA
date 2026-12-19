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
import com.shintopc.cinova.sources.model.CinovaStreamIntelligence
import com.shintopc.cinova.sources.model.CinovaStreamSort
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CinovaSourceOrchestratorMilestone26Test {

    private fun fakeSource(
        id: String,
        name: String,
        ecosystem: CinovaEcosystem = CinovaEcosystem.STREMIO,
        onSearch: suspend (CinovaSearchQuery) -> List<CinovaMedia> = { emptyList() },
        onStreams: suspend (String, CinovaMediaType, Int?, Int?) -> List<CinovaStream> = { _, _, _, _ -> emptyList() },
    ) = object : CinovaSource {
        override val id = id
        override val name = name
        override val ecosystem = ecosystem
        override val language: String? = null
        override val capabilities = CinovaSourceCapabilities(supportsSearch = true, supportsStreams = true)
        override val status = CinovaSourceStatus.READY
        override suspend fun search(query: CinovaSearchQuery) = onSearch(query)
        override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?) =
            onStreams(id, type, season, episode)
    }

    @Test
    fun `isolates provider failures sanitizes errors and records diagnostics`() = runTest {
        val orch = CinovaSourceOrchestrator(maxConcurrentSources = 2, searchCacheTtlMs = 0L)
        orch.register(
            fakeSource(
                id = "good",
                name = "GoodProvider",
                onSearch = {
                    listOf(
                        CinovaMedia("m1", "good", CinovaEcosystem.STREMIO, CinovaMediaType.MOVIE, CinovaMediaMetadata("Solaris: Horizon", year = 2026)),
                    )
                },
            ),
        )
        orch.register(
            fakeSource(
                id = "bad",
                name = "BadProvider",
                onSearch = { throw IllegalStateException("Failed api_key=my-secret-value") },
            ),
        )

        val events = orch.search(CinovaSearchQuery("solaris horizon", year = 2026)).toList()
        val done = events.filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertEquals(1, done.aggregated.size)
        assertEquals(1, done.errors.size)
        assertFalse(done.errors.first().message.contains("my-secret-value"))

        val diags = orch.diagnostics().associateBy { it.sourceId }
        assertEquals(1, diags["good"]!!.searchCount)
        assertEquals(0, diags["good"]!!.errorCount)
        assertEquals(1, diags["bad"]!!.errorCount)
        assertTrue(diags["bad"]!!.lastError!!.contains("***"))
    }

    @Test
    fun `respects bounded concurrency cache and alternative title ranking`() = runTest {
        val orch = CinovaSourceOrchestrator(maxConcurrentSources = 2, searchCacheTtlMs = 60_000L)
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val calls = AtomicInteger(0)

        repeat(4) { idx ->
            orch.register(
                fakeSource(
                    id = "s$idx",
                    name = "S$idx",
                    onSearch = {
                        calls.incrementAndGet()
                        val cur = active.incrementAndGet()
                        peak.updateAndGet { maxOf(it, cur) }
                        delay(20)
                        active.decrementAndGet()
                        if (idx == 0) {
                            listOf(CinovaMedia("alt", "s$idx", CinovaEcosystem.STREMIO, CinovaMediaType.MOVIE, CinovaMediaMetadata("Original Name", year = 2024)))
                        } else {
                            listOf(CinovaMedia("other$idx", "s$idx", CinovaEcosystem.STREMIO, CinovaMediaType.MOVIE, CinovaMediaMetadata("Other Film", year = 2020)))
                        }
                    },
                ),
            )
        }

        val query = CinovaSearchQuery("Localized Name", originalTitle = "Original Name", year = 2024)
        val first = orch.search(query).toList().filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertTrue("peak concurrency $peak exceeded 2", peak.get() <= 2)
        assertEquals("Original Name", first.aggregated.first().metadata.title)
        assertEquals(4, calls.get())

        // Second call hits cache
        orch.search(query).toList()
        assertEquals(4, calls.get())

        // Clearing cache re-queries
        orch.clearCache()
        orch.search(query).toList()
        assertEquals(8, calls.get())
    }

    @Test
    fun `stream intelligence deduplicates merges metadata and sorts cleanly`() {
        val raw = listOf(
            CinovaStream("https://cdn.example.com/a.m3u8", "ProvB", CinovaEcosystem.STREMIO, "b", quality = "720p", format = "HLS", language = "en"),
            CinovaStream("https://cdn.example.com/a.m3u8", "ProvB", CinovaEcosystem.STREMIO, "b", quality = "720p", format = "HLS", fileSizeBytes = 1024L),
            CinovaStream("https://cdn.example.com/uhd.mp4", "ProvA", CinovaEcosystem.NUVIO, "a", quality = "4K", format = "MP4", resolution = "2160p"),
            CinovaStream("https://cdn.example.com/unknown.mp4", "ProvC", CinovaEcosystem.VEGA, "c", quality = "auto", format = "MP4"),
        )
        val deduped = CinovaStreamIntelligence.deduplicate(raw)
        assertEquals(3, deduped.size)
        assertEquals(1024L, deduped.first { it.url.endsWith("a.m3u8") }.fileSizeBytes)

        val sorted = CinovaStreamIntelligence.sort(deduped, CinovaStreamSort.BEST_QUALITY)
        assertEquals("2160p", sorted.first().resolution)
        assertEquals("auto", sorted.last().quality)
    }
}
