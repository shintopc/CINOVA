package com.shintopc.cinova.desktop.state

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
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EcosystemAccessControllerTest {

    private class MemoryStoreProvider(val backing: MutableMap<String, String> = mutableMapOf()) : KeyValueStoreProvider {
        private val kv = object : KeyValueStore {
            override fun getString(key: String): String? = backing[key]
            override fun putString(key: String, value: String) { backing[key] = value }
            override fun getInt(key: String, defaultValue: Int): Int = backing[key]?.toIntOrNull() ?: defaultValue
            override fun putInt(key: String, value: Int) { backing[key] = value.toString() }
            override fun getLong(key: String, defaultValue: Long): Long = backing[key]?.toLongOrNull() ?: defaultValue
            override fun putLong(key: String, value: Long) { backing[key] = value.toString() }
            override fun remove(key: String) { backing.remove(key) }
            override fun contains(key: String): Boolean = key in backing
        }
        override fun store(name: String): KeyValueStore = kv
    }

    private fun fakeSource(id: String, eco: CinovaEcosystem) = object : CinovaSource {
        override val id = id
        override val name = id
        override val ecosystem = eco
        override val language: String? = null
        override val capabilities = CinovaSourceCapabilities(supportsSearch = true, supportsStreams = true)
        override val status = CinovaSourceStatus.READY
        override suspend fun search(query: CinovaSearchQuery) = listOf(
            CinovaMedia("m_$id", id, eco, CinovaMediaType.MOVIE, CinovaMediaMetadata("Test Movie")),
        )
        override suspend fun getStreams(id: String, type: CinovaMediaType, season: Int?, episode: Int?) = listOf(
            CinovaStream("https://example.com/$id.mp4", id, eco, id),
        )
    }

    @Test
    fun `all ecosystems default to disabled and corrupt values stay disabled`() {
        val provider = MemoryStoreProvider(
            mutableMapOf(
                "eco_enabled_STREMIO" to "garbage",
                "eco_enabled_NUVIO" to "yes",
                "eco_enabled_TMDB" to "1",
            ),
        )
        val ctrl = EcosystemAccessController(prefsProvider = { provider })
        ctrl.load()

        assertFalse(ctrl.developerOptionsUnlocked)
        EcosystemId.entries.forEach { eco ->
            assertFalse("${eco.name} should default to disabled", ctrl.isEnabled(eco))
        }
        assertEquals(0, ctrl.enabledCount())
        assertEquals(EcosystemId.entries.size, ctrl.disabledCount())
    }

    @Test
    fun `developer options unlocks after 7 taps persists and can be disabled`() {
        val provider = MemoryStoreProvider()
        val ctrl = EcosystemAccessController(prefsProvider = { provider })
        ctrl.load()

        val t0 = 10_000L
        repeat(6) { idx ->
            assertFalse(ctrl.registerVersionTap(t0 + idx * 300L))
            assertFalse(ctrl.developerOptionsUnlocked)
        }
        assertTrue(ctrl.registerVersionTap(t0 + 6 * 300L))
        assertTrue(ctrl.developerOptionsUnlocked)

        // Reload simulates restart
        val reloaded = EcosystemAccessController(prefsProvider = { provider })
        reloaded.load()
        assertTrue(reloaded.developerOptionsUnlocked)

        reloaded.disableDeveloperOptions()
        assertFalse(reloaded.developerOptionsUnlocked)
        val reloadedAfterDisable = EcosystemAccessController(prefsProvider = { provider })
        reloadedAfterDisable.load()
        assertFalse(reloadedAfterDisable.developerOptionsUnlocked)
    }

    @Test
    fun `enabling one ecosystem enforces isolation cache clearing and persistence`() = runTest {
        val provider = MemoryStoreProvider()
        val orch = CinovaSourceOrchestrator(searchCacheTtlMs = 60_000L)
        orch.register(fakeSource("stremio_1", CinovaEcosystem.STREMIO))
        orch.register(fakeSource("nuvio_1", CinovaEcosystem.NUVIO))

        val ctrl = EcosystemAccessController(
            prefsProvider = { provider },
            onEcosystemChanged = { id, enabled ->
                id.cinovaEcosystem?.let { orch.setEcosystemEnabled(it, enabled) }
                if (!enabled) orch.clearCache()
            },
        )
        ctrl.load()
        ctrl.applyAllToOrchestrator(orch)

        // Fresh install: nothing active, search returns 0, streams return 0
        assertTrue(orch.activeSources().isEmpty())
        val emptySearch = orch.search(CinovaSearchQuery("Test Movie")).toList()
            .filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertTrue(emptySearch.aggregated.isEmpty())
        val (noStreams, _) = orch.collectStreams("m_stremio_1", CinovaMediaType.MOVIE)
        assertTrue(noStreams.isEmpty())

        // Enable ONLY Stremio
        ctrl.setEnabled(EcosystemId.STREMIO, true)
        assertTrue(ctrl.isEnabled(EcosystemId.STREMIO))
        assertFalse(ctrl.isEnabled(EcosystemId.NUVIO))
        assertEquals(listOf("stremio_1"), orch.activeSources().map { it.id })

        val stremioSearch = orch.search(CinovaSearchQuery("Test Movie")).toList()
            .filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertEquals(1, stremioSearch.aggregated.size)
        assertEquals("stremio_1", stremioSearch.aggregated.first().sourceId)

        // Persist across restart
        val restarted = EcosystemAccessController(prefsProvider = { provider })
        restarted.load()
        assertTrue(restarted.isEnabled(EcosystemId.STREMIO))
        assertFalse(restarted.isEnabled(EcosystemId.NUVIO))

        // Disabling Stremio clears cache and excludes it again
        ctrl.setEnabled(EcosystemId.STREMIO, false)
        assertTrue(orch.activeSources().isEmpty())
        val afterDisable = orch.search(CinovaSearchQuery("Test Movie")).toList()
            .filterIsInstance<OrchestratedSearchEvent.Completed>().single()
        assertTrue(afterDisable.aggregated.isEmpty())
    }
}
