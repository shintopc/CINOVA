package com.shintopc.cinova.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnlineHistoryStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `record persists across reopen and supports hostFree lookup`() {
        val file = File(temp.root, OnlineHistoryStore.FILE_NAME)
        val store1 = OnlineHistoryStore()

        store1.record(
            targetFile = file,
            api = "Cine",
            url = "https://a.example/watch/1",
            name = "Solaris",
            posterUrl = "https://img.example/1.jpg",
            posterHeaders = mapOf("Referer" to "https://a.example/"),
            type = "Movie",
            versionName = "HD",
            playData = "https://a.example/ep/1",
            episodeLabel = "E1",
            isEpisode = true,
            positionMs = 45_000L,
            durationMs = 120_000L,
            adult = false,
            now = 1000L,
        )
        store1.flush()

        val store2 = OnlineHistoryStore()
        store2.ensureLoaded(file)
        assertEquals(1, store2.entries.value.size)
        assertEquals("Solaris", store2.entries.value[0].name)
        assertNotNull(store2.progressOf("Cine", "https://b.example/ep/1"))
        assertNotNull(store2.entry("Cine", "https://b.example/watch/1"))
    }

    @Test
    fun `finished movie leaves continue watching while keeping progress and remove deletes entry`() {
        val file = File(temp.root, OnlineHistoryStore.FILE_NAME)
        val store = OnlineHistoryStore()

        store.record(
            targetFile = file,
            api = "Cine",
            url = "https://a.example/movie/1",
            name = "Finished Film",
            posterUrl = null,
            posterHeaders = emptyMap(),
            type = "Movie",
            versionName = "",
            playData = "https://a.example/movie/1",
            episodeLabel = null,
            isEpisode = false,
            positionMs = 95_000L,
            durationMs = 100_000L,
            adult = false,
        )
        assertTrue(store.entries.value.isEmpty())
        assertTrue(store.progressOf("Cine", "https://a.example/movie/1")!!.finished)

        store.record(
            targetFile = file,
            api = "Cine",
            url = "https://a.example/show/2",
            name = "Show Two",
            posterUrl = null,
            posterHeaders = emptyMap(),
            type = "TvSeries",
            versionName = "",
            playData = "ep2",
            episodeLabel = "E1",
            isEpisode = true,
            positionMs = 10_000L,
            durationMs = 100_000L,
            adult = false,
        )
        store.remove(file, "Cine", "https://a.example/show/2")
        assertNull(store.entry("Cine", "https://a.example/show/2"))
    }

    @Test
    fun `malformed history json loads safely as empty`() {
        val file = File(temp.root, OnlineHistoryStore.FILE_NAME)
        file.writeText("{corrupt")
        val store = OnlineHistoryStore()
        store.ensureLoaded(file)
        assertTrue(store.entries.value.isEmpty())
    }
}
