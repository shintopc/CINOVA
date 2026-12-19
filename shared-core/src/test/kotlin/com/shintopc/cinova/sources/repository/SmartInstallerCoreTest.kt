package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.sources.model.CinovaEcosystem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartInstallerCoreTest {

    @Test
    fun `plans presets classifies unsupported android binaries unknown and duplicates`() = runTest {
        val candidates = listOf(
            InstallerCandidate("nuvio_ml", "Nuvio ML", "https://r.example/1", CinovaEcosystem.NUVIO, "js", language = "malayalam", categories = setOf("movies")),
            InstallerCandidate("stremio_dup", "Stremio Dup", "https://r.example/2", CinovaEcosystem.STREMIO, "json", language = "malayalam", categories = setOf("movies")),
            InstallerCandidate("cs_bin", "CloudStream Plugin", "https://r.example/3", CinovaEcosystem.CLOUDSTREAM, "cs3", language = "malayalam", categories = setOf("movies")),
            InstallerCandidate("unknown_ext", "Unknown Ext", "https://r.example/4", null, "xyz", language = "malayalam", categories = setOf("movies")),
            InstallerCandidate("english_only", "English Only", "https://r.example/5", CinovaEcosystem.VEGA, "js", language = "english", categories = setOf("movies")),
        )

        val plan = SmartInstallerCore.planInstall(
            preset = InstallerPreset.MALAYALAM,
            candidates = candidates,
            existingInstalledKeys = setOf("stremio_dup"),
        )
        assertEquals(listOf("nuvio_ml"), plan.compatible.map { it.key })
        assertEquals(listOf("stremio_dup"), plan.alreadyInstalled.map { it.key })
        assertEquals(listOf("cs_bin"), plan.unsupported.map { it.key })
        assertEquals(listOf("unknown_ext"), plan.reviewRequired.map { it.key })

        // Install must keep newly installed extensions disabled by default
        val results = SmartInstallerCore.installSelected(
            selected = listOf(candidates[0], candidates[2], candidates[3]),
            existingInstalledKeys = setOf("stremio_dup"),
        ) { Result.success(Unit) }

        val byKey = results.associateBy { it.key }
        assertTrue(byKey["nuvio_ml"]!!.installed)
        assertFalse(byKey["nuvio_ml"]!!.enabledByDefault)
        assertFalse(byKey["cs_bin"]!!.installed)
        assertFalse(byKey["unknown_ext"]!!.installed)
    }
}
