package com.shintopc.cinova.storage

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class SafeJsonStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val store = SafeJsonStore()

    @Test
    fun `write and read round trip succeeds and removes tmp`() {
        val file = File(temp.root, "nested/history.json")
        store.write(file, """{"count":42}""")

        assertTrue(file.exists())
        val result = store.read(file) { JSONObject(it).getInt("count") }
        assertEquals(42, result.value)
        assertNull(result.recoveredFrom)
    }

    @Test
    fun `recovers from tmp and keeps bad copy when main file is malformed`() {
        val file = File(temp.root, "bookmarks.json")
        file.writeText("{corrupt-json")
        store.tmpOf(file).writeText("""{"items":["a","b"]}""")

        val result = store.read(file) { JSONObject(it).getJSONArray("items").length() }
        assertEquals(2, result.value)
        assertEquals("bookmarks.json.tmp", result.recoveredFrom)
        assertTrue(result.keptBadCopy)
        assertTrue(store.badOf(file).exists())
        assertEquals("{corrupt-json", store.badOf(file).readText())
    }

    @Test
    fun `malformed main file without tmp returns null and keeps bad copy`() {
        val file = File(temp.root, "broken.json")
        file.writeText("not-json")

        val result = store.read(file) { JSONObject(it) }
        assertNull(result.value)
        assertTrue(result.keptBadCopy)
        assertTrue(store.badOf(file).exists())
    }

    @Test
    fun `concurrent writes keep valid json`() {
        val file = File(temp.root, "concurrent.json")
        val threads = 8
        val iterations = 20
        val pool = Executors.newFixedThreadPool(threads)
        val latch = CountDownLatch(threads)

        repeat(threads) { t ->
            pool.submit {
                try {
                    repeat(iterations) { i ->
                        store.write(file, """{"thread":$t,"iter":$i}""")
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        latch.await()
        pool.shutdown()

        val result = store.read(file) { JSONObject(it) }
        assertTrue(result.value != null)
        assertTrue(result.value!!.has("thread"))
        assertTrue(result.value!!.has("iter"))
    }
}
