package com.shintopc.cinova.sources.smb

import com.shintopc.cinova.storage.AppPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class SmbShareTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `parses smb urls and rejects missing share`() {
        val parsed = ParsedSmbUrl.parse("smb://192.168.1.20/Media/Movies/Tamil")
        assertEquals("192.168.1.20", parsed.host)
        assertEquals("Media", parsed.shareName)
        assertEquals("Movies\\Tamil", parsed.basePath)

        val err = runCatching { ParsedSmbUrl.parse("smb://192.168.1.20") }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun `persists and removes smb shares in SmbShareStore`() {
        val dataDir = File(temp.root, "CINOVA").apply { mkdirs() }
        val paths = AppPaths(dataDir = dataDir, cacheDir = File(dataDir, "cache")).ensureDirectories()
        val store = SmbShareStore(paths)
        assertTrue(store.listShares().isEmpty())

        val added = store.addShare("Home NAS", "smb://nas.local/Videos/2026", username = "guest")
        assertEquals("Home NAS", added.name)
        assertEquals("smb://nas.local/Videos/2026", added.url)
        assertEquals(1, store.listShares().size)

        store.removeShare(added.id)
        assertTrue(store.listShares().isEmpty())
    }

    @Test
    fun `identifies playable media extensions`() {
        assertTrue(SmbEntry("a/movie.mkv", "movie.mkv", isDirectory = false, sizeBytes = 1024).isPlayableMedia)
        assertFalse(SmbEntry("a/notes.txt", "notes.txt", isDirectory = false, sizeBytes = 128).isPlayableMedia)
        assertFalse(SmbEntry("a/Folder", "Folder", isDirectory = true, sizeBytes = 0).isPlayableMedia)
    }

    @Test
    fun `smb stream proxy rejects invalid token with 403`() {
        val client = SmbShareClient()
        val port = SmbStreamProxy.ensure(client)
        try {
            val conn = URL("http://127.0.0.1:$port/smb/wrong-token/id1?p=test.mp4").openConnection() as HttpURLConnection
            conn.connectTimeout = 2000
            conn.readTimeout = 2000
            assertEquals(403, conn.responseCode)
            conn.disconnect()
        } finally {
            SmbStreamProxy.stop()
        }
    }
}
