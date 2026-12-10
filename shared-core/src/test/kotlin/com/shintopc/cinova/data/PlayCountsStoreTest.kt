package com.shintopc.cinova.data

import com.shintopc.cinova.storage.FileKeyValueStore
import com.shintopc.cinova.storage.InMemoryKeyValueStore
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PlayCountsStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `record ranks by count then recency and persists across reopen`() {
        val file = File(temp.root, "prefs/play_counts.json")
        val kv1 = FileKeyValueStore(file)
        val store1 = PlayCountsStore()

        store1.record(kv1, PlayCountsStore.Kind.ONLINE, "a|1", "Movie A", "Src", null, now = 100L)
        store1.record(kv1, PlayCountsStore.Kind.ONLINE, "a|2", "Movie B", "Src", null, now = 200L)
        store1.record(kv1, PlayCountsStore.Kind.ONLINE, "a|2", "Movie B", "Src", null, now = 300L)

        assertEquals(listOf("a|2", "a|1"), store1.entries.value.map { it.id })
        assertEquals(2, store1.entries.value.first().count)

        val kv2 = FileKeyValueStore(file)
        val store2 = PlayCountsStore()
        store2.ensureLoaded(kv2)
        assertEquals(2, store2.entries.value.size)
        assertEquals("Movie B", store2.entries.value[0].title)
    }

    @Test
    fun `remove learnAdult clear and malformed data behave safely`() {
        val kv = InMemoryKeyValueStore()
        kv.putString(PlayCountsStore.KEY, "{broken-json")
        val store = PlayCountsStore()
        store.ensureLoaded(kv)
        assertTrue(store.entries.value.isEmpty())

        store.resetForReload()
        kv.putString(
            PlayCountsStore.KEY,
            JSONArray("""[{"k":"ONLINE","id":"x|1","t":"Legacy","s":"Src","c":3,"at":10,"api":"X","url":"u1"}]""").toString(),
        )
        store.ensureLoaded(kv)
        assertEquals(1, store.entries.value.size)
        assertEquals(null, store.entries.value[0].adult)

        store.learnAdult(kv) { true }
        assertEquals(true, store.entries.value[0].adult)

        store.remove(kv, PlayCountsStore.Kind.ONLINE, "x|1")
        assertTrue(store.entries.value.isEmpty())

        store.record(kv, PlayCountsStore.Kind.DEVICE, "42", "Local", "Folder", null)
        store.clear(kv)
        assertTrue(store.entries.value.isEmpty())
    }
}
