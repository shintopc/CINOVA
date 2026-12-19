package com.shintopc.cinova.sources.security

import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.repository.InstalledPluginRecord
import com.shintopc.cinova.sources.repository.ScriptRepositoryManager
import com.shintopc.cinova.storage.AppPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PublicOnlyAndSafeZipTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `blocks private loopback link-local and cgnat addresses`() {
        assertTrue(PublicOnly.isPrivate(InetAddress.getByName("127.0.0.1")))
        assertTrue(PublicOnly.isPrivate(InetAddress.getByName("10.0.0.5")))
        assertTrue(PublicOnly.isPrivate(InetAddress.getByName("192.168.1.1")))
        assertTrue(PublicOnly.isPrivate(InetAddress.getByName("169.254.169.254")))
        assertTrue(PublicOnly.isPrivate(InetAddress.getByName("100.64.0.1")))
    }

    @Test
    fun `safe zip rejects path traversal and filters to allowlist`() {
        val goodZip = temp.newFile("good.sky")
        ZipOutputStream(goodZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("plugin.json"))
            zos.write("""{"name":"Test"}""".toByteArray())
            zos.putNextEntry(ZipEntry("ignored.exe"))
            zos.write("nope".toByteArray())
        }
        val entries = SafeZip.readAllowedEntries(goodZip, setOf("plugin.json", "plugin.js"))
        assertEquals(setOf("plugin.json"), entries.keys)

        val evilZip = temp.newFile("evil.sky")
        ZipOutputStream(evilZip.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("../escape.txt"))
            zos.write("bad".toByteArray())
        }
        val err = runCatching { SafeZip.readAllowedEntries(evilZip, setOf("escape.txt")) }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun `repository manager enforces https and marks dex ecosystems review required`() {
        val data = File(temp.root, "CINOVA").apply { mkdirs() }
        val paths = AppPaths(data, File(data, "cache")).ensureDirectories()
        val mgr = ScriptRepositoryManager(paths)

        val httpErr = runCatching { mgr.addRepository("http://insecure.example/repo.json", "Bad", CinovaEcosystem.VEGA) }.exceptionOrNull()
        assertTrue(httpErr is IllegalArgumentException)

        mgr.addRepository("https://safe.example/repo.json", "Safe Repo", CinovaEcosystem.VEGA)
        val cloudstream = mgr.registerPlugin(
            InstalledPluginRecord("https://safe.example/repo.json", CinovaEcosystem.CLOUDSTREAM, "cs1", "CS Plugin", "1.0"),
        )
        assertEquals(CinovaSourceStatus.REVIEW_REQUIRED, cloudstream.status)
        assertEquals(1, mgr.listRepositories().size)
        assertEquals(1, mgr.listPlugins().size)
        assertTrue(mgr.listHistory().isNotEmpty())
    }
}
