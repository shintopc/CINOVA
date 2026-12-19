package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.discovery.TmdbDesktopClient
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaMediaType
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.sources.smb.SmbShareClient
import com.shintopc.cinova.sources.stremio.StremioAddonClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EcosystemAccessEnforcementTest {

    @Before
    fun setupMain() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun tearDownMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun `disabled TMDB blocks MediaDetails open and season fetch`() {
        var enabled = false
        val details = DesktopMediaDetailsController(
            tmdbClientProvider = { TmdbDesktopClient(createDefaultHttpClientProvider()) },
            apiKeyProvider = { "unused-key" },
            orchestratorProvider = { CinovaSourceOrchestrator() },
            dispatcher = Dispatchers.Unconfined,
            isTmdbEnabledProvider = { enabled },
        )

        details.open(MediaDetailsTarget(tmdbId = 101, mediaType = CinovaMediaType.SERIES, fallbackTitle = "Show"))
        assertTrue(details.detailsError.orEmpty().contains("disabled", ignoreCase = true))
        details.selectSeason(1)
        assertTrue(details.seasonError.orEmpty().contains("disabled", ignoreCase = true))

        // Enabling allows moving past the gate (here hits blank/invalid network only if called)
        enabled = true
        details.clearCaches()
        assertTrue(details.episodes.isEmpty())
    }

    @Test
    fun `disabled Stremio IPTV and SMB controllers refuse loading and writes`() = runTest {
        val addons = DesktopAddonsController(
            clientProvider = { StremioAddonClient(createDefaultHttpClientProvider()) },
            storeProvider = { null },
            isEnabledProvider = { false },
        )
        addons.loadInitial()
        assertTrue(addons.errorMessage.orEmpty().contains("disabled", ignoreCase = true))
        assertTrue(addons.addons.isEmpty())
        addons.addAddon("https://example.com/manifest.json")
        assertTrue(addons.errorMessage.orEmpty().contains("disabled", ignoreCase = true))

        val liveTv = LiveTvController(
            storeProvider = { null },
            dispatcher = Dispatchers.Unconfined,
            isEnabledProvider = { false },
        )
        liveTv.loadInitial()
        assertTrue(liveTv.errorMessage.orEmpty().contains("disabled", ignoreCase = true))
        assertTrue(liveTv.playlists.isEmpty())

        val smb = DesktopSmbController(
            storeProvider = { null },
            client = SmbShareClient(),
            isEnabledProvider = { false },
        )
        smb.loadInitial()
        assertTrue(smb.errorMessage.orEmpty().contains("disabled", ignoreCase = true))
        assertTrue(smb.shares.isEmpty())
    }

    @Test
    fun `resolveAndPlayStream rejects streams from disabled ecosystems`() = runTest {
        val state = DesktopAppState()
        val stream = CinovaStream(
            url = "https://example.com/video.mp4",
            sourceName = "Test",
            ecosystem = CinovaEcosystem.STREMIO,
            sourceId = "s1",
        )
        val err = state.resolveAndPlayStream(stream, "Test Video")
        assertNotNull(err)
        assertTrue(err!!.contains("disabled", ignoreCase = true))
    }

    @Test
    fun `relocking developer options preserves explicitly selected ecosystem states`() {
        val ctrl = EcosystemAccessController(prefsProvider = { null })
        assertTrue(ctrl.registerVersionTap(1000L).not())
        repeat(6) { idx -> ctrl.registerVersionTap(1000L + (idx + 1) * 200L) }
        assertTrue(ctrl.developerOptionsUnlocked)

        ctrl.setEnabled(EcosystemId.STREMIO, true)
        assertEquals(1, ctrl.enabledCount())

        ctrl.disableDeveloperOptions()
        assertTrue(!ctrl.developerOptionsUnlocked)
        assertTrue(ctrl.isEnabled(EcosystemId.STREMIO))
        assertTrue(!ctrl.isEnabled(EcosystemId.NUVIO))
    }
}
