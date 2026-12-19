package com.shintopc.cinova.downloads

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun engine(enforcePublicOnly: Boolean = false) = HttpDownloadEngine(
        httpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build(),
        enforcePublicOnly = enforcePublicOnly,
        maxRedirects = 3,
        bufferBytes = 1024,
    )

    @Test
    fun `downloads direct http file follows redirect and blocks private ip`() = runTest {
        val root = tempFolder.newFolder("dl")
        val storage = DownloadStorageManager(root)
        val payload = "0123456789ABCDEF".repeat(200)

        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 302, headers = headersOf("Location", "/movie.mp4")))
            server.enqueue(MockResponse(code = 200, body = payload, headers = headersOf("Content-Type", "video/mp4", "Accept-Ranges", "bytes")))
            server.start()

            val dest = storage.resolveUniqueDestination(DownloadRequest("1", "Test: Movie?", server.url("/go").toString()))
            val part = storage.partFileOf(dest)
            val outcome = engine().download(
                sourceUrl = server.url("/go").toString(),
                destinationFile = dest,
                partFile = part,
                isPauseRequested = { false },
                isCancelRequested = { false },
                onProgress = { _, _, _, _ -> },
            )
            assertTrue(outcome is DownloadOutcome.Completed)
            assertEquals(payload, dest.readText())
            assertFalse(part.exists())
            assertFalse(dest.name.contains(':') || dest.name.contains('?'))

            val blocked = engine(enforcePublicOnly = true).download(
                sourceUrl = "http://127.0.0.1/secret.mp4",
                destinationFile = File(root, "blocked.mp4"),
                partFile = File(root, "blocked.mp4.part"),
                isPauseRequested = { false },
                isCancelRequested = { false },
                onProgress = { _, _, _, _ -> },
            )
            assertTrue(blocked is DownloadOutcome.Failed)
        }
    }

    @Test
    fun `resumes with HTTP Range 206 and safely falls back on 200 OK`() = runTest {
        val root = tempFolder.newFolder("dl_range")
        val storage = DownloadStorageManager(root)
        val full = "ABCDEFGHIJ"

        MockWebServer().use { server ->
            // 206 Partial Content resume
            server.enqueue(
                MockResponse(
                    code = 206,
                    body = "EFGHIJ",
                    headers = headersOf("Content-Range", "bytes 4-9/10", "Accept-Ranges", "bytes"),
                ),
            )
            // 200 OK fallback (server ignores Range)
            server.enqueue(MockResponse(code = 200, body = full))
            server.start()

            val dest1 = File(root, "resume.mp4")
            val part1 = storage.partFileOf(dest1).apply { writeText("ABCD") }
            val r1 = engine().download(server.url("/r1.mp4").toString(), dest1, part1, { false }, { false }) { _, _, _, _ -> }
            assertTrue(r1 is DownloadOutcome.Completed)
            assertEquals(full, dest1.readText())
            val req1 = server.takeRequest()
            assertEquals("bytes=4-", req1.headers["Range"])

            val dest2 = File(root, "fallback.mp4")
            val part2 = storage.partFileOf(dest2).apply { writeText("ABCD") }
            val r2 = engine().download(server.url("/r2.mp4").toString(), dest2, part2, { false }, { false }) { _, _, _, _ -> }
            assertTrue(r2 is DownloadOutcome.Completed)
            assertEquals(full, dest2.readText())
        }
    }

    @Test
    fun `rejects encrypted HLS and refuses deleting outside managed root`() = runTest {
        val root = tempFolder.newFolder("dl_sec")
        val outside = tempFolder.newFile("outside_user_file.mp4").apply { writeText("keep me") }
        val storage = DownloadStorageManager(root)

        assertFalse(storage.safeDelete(outside.absolutePath))
        assertTrue(outside.exists())

        val req = DownloadRequest("dup", "Show", "https://example.com/ep.mp4", DownloadMediaType.EPISODE, seasonNumber = 1, episodeNumber = 2)
        val first = storage.resolveUniqueDestination(req).apply { writeText("x") }
        val second = storage.resolveUniqueDestination(req)
        assertTrue(first.absolutePath != second.absolutePath)
        assertTrue(first.parentFile.name == "Season 1")

        MockWebServer().use { server ->
            server.enqueue(
                MockResponse(
                    body = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:4,\nseg.ts",
                    headers = headersOf("Content-Type", "application/vnd.apple.mpegurl"),
                ),
            )
            server.start()
            val out = engine().download(
                server.url("/enc.m3u8").toString(),
                File(root, "enc.ts"),
                File(root, "enc.ts.part"),
                { false },
                { false },
            ) { _, _, _, _ -> }
            assertTrue(out is DownloadOutcome.Failed)
            assertTrue((out as DownloadOutcome.Failed).reason.contains("Encrypted/DRM"))
        }
    }

    @Test
    fun `persists queue restores active as paused prevents duplicates associates subtitles and detects missing files`() = runTest {
        val root = tempFolder.newFolder("dl_mgr")
        val queueFile = tempFolder.newFile("downloads_queue.json")
        val repo = DownloadRepository(queueFile)
        val storage = DownloadStorageManager(root)

        val partialDest = File(File(root, "Movies"), "InFlight.mp4").apply { parentFile.mkdirs() }
        storage.partFileOf(partialDest).writeBytes(ByteArray(512))
        val completedDest = File(File(root, "Movies"), "Done.mp4")

        repo.save(
            listOf(
                DownloadTask("t1", "InFlight", DownloadMediaType.MOVIE, tmdbId = 10, sourceUrl = "https://example.com/1.mp4", destinationPath = partialDest.absolutePath, fileName = partialDest.name, totalBytes = 1024L, status = DownloadStatus.DOWNLOADING),
                DownloadTask("t2", "Done", DownloadMediaType.MOVIE, tmdbId = 20, sourceUrl = "https://example.com/2.mp4", destinationPath = completedDest.absolutePath, fileName = completedDest.name, totalBytes = 100L, downloadedBytes = 100L, status = DownloadStatus.COMPLETED),
            ),
        )

        val mgr = CinovaDownloadManager(repo, storage, engine(), maxConcurrent = 2, dispatcher = Dispatchers.Unconfined)
        val restored = mgr.tasks.value.associateBy { it.id }
        assertEquals(DownloadStatus.PAUSED, restored["t1"]!!.status)
        assertEquals(512L, restored["t1"]!!.downloadedBytes)
        assertTrue(restored["t2"]!!.fileMissing)

        // Duplicate prevention on paused URL
        assertTrue(mgr.enqueue(DownloadRequest("t3", "Dup", "https://example.com/1.mp4")).isFailure)

        // Subtitle association
        val sub = tempFolder.newFile("sub.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\nHi") }
        assertNull(mgr.associateSubtitle("t2", sub.absolutePath))
        assertNotNull(mgr.associateSubtitle("t2", tempFolder.newFile("bad.exe").apply { writeText("x") }.absolutePath))
        assertEquals(1, mgr.tasks.value.first { it.id == "t2" }.subtitlePaths.size)
        // Dedup
        assertNull(mgr.associateSubtitle("t2", sub.absolutePath))
        assertEquals(1, mgr.tasks.value.first { it.id == "t2" }.subtitlePaths.size)
    }
}
