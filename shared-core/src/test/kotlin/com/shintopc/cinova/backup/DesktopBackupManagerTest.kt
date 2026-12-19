package com.shintopc.cinova.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopBackupManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `exports restores selectively strips secrets and never auto-enables ecosystems`() {
        val mgr = DesktopBackupManager()
        val file = tempFolder.newFile("backup.json")

        val payload = BackupPayload(
            settings = mapOf(
                "sidebar_collapsed" to "true",
                "player_default_speed" to "1.25",
                "tmdb_api_key" to "SUPER_SECRET_KEY",
                "smb_password" to "SECRET_PASS",
                "eco_enabled_STREMIO" to "true",
                "dev_options_unlocked" to "true",
            ),
            profilesJson = """[{"id":"default","name":"Me"}]""",
            repositoriesJson = """[{"url":"https://repo.example/index.json"}]""",
            ecosystemStatesReadOnly = mapOf("STREMIO" to true),
        )

        val exported = mgr.exportToFile(file, payload).getOrThrow()
        assertTrue(exported.valid)
        assertEquals(2, exported.settingsCount)
        val rawText = file.readText()
        assertFalse(rawText.contains("SUPER_SECRET_KEY"))
        assertFalse(rawText.contains("SECRET_PASS"))

        val inspected = mgr.inspectFile(file)
        assertTrue(inspected.valid)
        assertTrue(inspected.hasProfiles)
        assertTrue(inspected.hasRepositories)

        val partial = mgr.restoreFromFile(
            file,
            RestoreSelection(restoreSettings = true, restoreProfiles = false, restoreRepositories = true),
        )
        assertTrue(partial.success)
        assertEquals("true", partial.appliedSettings["sidebar_collapsed"])
        assertNull(partial.appliedSettings["eco_enabled_STREMIO"])
        assertNull(partial.appliedSettings["dev_options_unlocked"])
        assertNull(partial.appliedProfilesJson)
        assertTrue(partial.appliedRepositoriesJson!!.contains("repo.example"))
    }

    @Test
    fun `rejects corrupt json wrong format and future versions`() {
        val mgr = DesktopBackupManager()

        val corrupt = tempFolder.newFile("corrupt.json").apply { writeText("{not valid json") }
        assertFalse(mgr.inspectFile(corrupt).valid)
        assertFalse(mgr.restoreFromFile(corrupt).success)

        val wrongFmt = tempFolder.newFile("wrong.json").apply { writeText("""{"format":"other","version":1}""") }
        assertFalse(mgr.inspectFile(wrongFmt).valid)

        val future = tempFolder.newFile("future.json").apply {
            writeText("""{"format":"${DesktopBackupManager.FORMAT_ID}","version":999}""")
        }
        val res = mgr.restoreFromFile(future)
        assertFalse(res.success)
        assertTrue(res.error.orEmpty().contains("999"))
    }
}
