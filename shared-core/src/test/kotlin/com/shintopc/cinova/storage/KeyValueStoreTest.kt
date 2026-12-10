package com.shintopc.cinova.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KeyValueStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `in memory store supports put get contains and remove`() {
        val kv = InMemoryKeyValueStore()
        assertFalse(kv.contains("k"))
        assertNull(kv.getString("k"))

        kv.putString("k", "v1")
        assertTrue(kv.contains("k"))
        assertEquals("v1", kv.getString("k"))

        kv.remove("k")
        assertFalse(kv.contains("k"))
        assertNull(kv.getString("k"))
    }

    @Test
    fun `file key value store persists across instances`() {
        val file = File(temp.root, "prefs/profile.json")
        val writer = FileKeyValueStore(file)
        writer.putString("theme", "dark")
        writer.putString("lang", "ml")
        writer.remove("lang")

        val reader = FileKeyValueStore(file)
        assertTrue(reader.contains("theme"))
        assertEquals("dark", reader.getString("theme"))
        assertFalse(reader.contains("lang"))
        assertNull(reader.getString("lang"))
    }
}
