package com.shintopc.cinova.subtitles

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubtitleSupportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `detects supported subtitle formats and validates local files`() {
        assertEquals(SubtitleFormat.SRT, SubtitleFormat.fromFileName("movie.srt"))
        assertEquals(SubtitleFormat.ASS, SubtitleFormat.fromFileName("anime.ASS"))
        assertEquals(SubtitleFormat.SSA, SubtitleFormat.fromFileName("legacy.ssa"))
        assertEquals(SubtitleFormat.VTT, SubtitleFormat.fromFileName("web.vtt"))
        assertNull(SubtitleFormat.fromFileName("malware.exe"))

        val valid = tempFolder.newFile("valid.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\nHi") }
        assertNull(SubtitleValidator.validateLocalFile(valid))

        val empty = tempFolder.newFile("empty.vtt")
        assertNotNull(SubtitleValidator.validateLocalFile(empty))

        val badExt = tempFolder.newFile("notes.txt").apply { writeText("hello") }
        assertNotNull(SubtitleValidator.validateLocalFile(badExt))

        val big = tempFolder.newFile("big.srt").apply { writeBytes(ByteArray(128)) }
        assertNotNull(SubtitleValidator.validateLocalFile(big, maxBytes = 64))
    }

    @Test
    fun `search service isolates provider failures timeouts and filters language`() = runTest {
        val ok = object : CoreSubtitleProvider {
            override val id = "ok"
            override val name = "OkSubs"
            override suspend fun search(query: SubtitleSearchQuery) = listOf(
                SubtitleSearchResult("1", id, name, "Movie EN", "en", SubtitleFormat.SRT, "https://example.com/en.srt"),
                SubtitleSearchResult("2", id, name, "Movie ML", "ml", SubtitleFormat.VTT, "https://example.com/ml.vtt"),
            )
        }
        val failing = object : CoreSubtitleProvider {
            override val id = "fail"
            override val name = "FailSubs"
            override suspend fun search(query: SubtitleSearchQuery): List<SubtitleSearchResult> {
                throw IllegalStateException("network down")
            }
        }
        val slow = object : CoreSubtitleProvider {
            override val id = "slow"
            override val name = "SlowSubs"
            override suspend fun search(query: SubtitleSearchQuery): List<SubtitleSearchResult> {
                delay(500)
                return emptyList()
            }
        }

        val svc = SubtitleSearchService(listOf(ok, failing, slow), timeoutMs = 80)
        val (results, errors) = svc.searchAll(SubtitleSearchQuery("Movie", language = "en"))
        assertEquals(1, results.size)
        assertEquals("en", results.first().language)
        assertEquals(2, errors.size)
        assertTrue(errors.any { it.contains("FailSubs") })
        assertTrue(errors.any { it.contains("SlowSubs") })
    }
}
