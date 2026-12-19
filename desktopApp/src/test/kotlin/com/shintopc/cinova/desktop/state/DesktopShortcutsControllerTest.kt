package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopShortcutsControllerTest {

    private class MemoryStoreProvider : KeyValueStoreProvider {
        val backing = mutableMapOf<String, String>()
        private val kv = object : KeyValueStore {
            override fun getString(key: String): String? = backing[key]
            override fun putString(key: String, value: String) { backing[key] = value }
            override fun getInt(key: String, defaultValue: Int): Int = backing[key]?.toIntOrNull() ?: defaultValue
            override fun putInt(key: String, value: Int) { backing[key] = value.toString() }
            override fun getLong(key: String, defaultValue: Long): Long = backing[key]?.toLongOrNull() ?: defaultValue
            override fun putLong(key: String, value: Long) { backing[key] = value.toString() }
            override fun remove(key: String) { backing.remove(key) }
            override fun contains(key: String): Boolean = key in backing
        }
        override fun store(name: String): KeyValueStore = kv
    }

    @Test
    fun `reassigns detects conflicts persists and restores defaults`() {
        val provider = MemoryStoreProvider()
        val ctrl = DesktopShortcutsController { provider }
        ctrl.load()

        assertEquals("Ctrl+1", ctrl.keyFor("nav_home"))
        assertNull(ctrl.reassign("nav_home", "Alt+1"))
        assertEquals("Alt+1", ctrl.keyFor("nav_home"))

        // Conflict with existing Ctrl+2
        val conflict = ctrl.reassign("nav_home", "Ctrl+2")
        assertNotNull(conflict)
        assertTrue(conflict!!.contains("Live TV"))
        assertEquals("Alt+1", ctrl.keyFor("nav_home"))

        // Reload simulates restart
        val reloaded = DesktopShortcutsController { provider }
        reloaded.load()
        assertEquals("Alt+1", reloaded.keyFor("nav_home"))

        reloaded.restoreDefaults()
        assertEquals("Ctrl+1", reloaded.keyFor("nav_home"))
    }
}
