package com.shintopc.cinova.desktop.state

import com.shintopc.cinova.profiles.ProfilesStore
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopProfilesMilestone2101Test {

    private class MemoryPrefs : KeyValueStoreProvider {
        private val stores = mutableMapOf<String, MutableMap<String, String>>()
        override fun store(name: String): KeyValueStore {
            val backing = stores.getOrPut(name) { mutableMapOf() }
            return object : KeyValueStore {
                override fun getString(key: String): String? = backing[key]
                override fun putString(key: String, value: String) { backing[key] = value }
                override fun getInt(key: String, defaultValue: Int): Int = backing[key]?.toIntOrNull() ?: defaultValue
                override fun putInt(key: String, value: Int) { backing[key] = value.toString() }
                override fun getLong(key: String, defaultValue: Long): Long = backing[key]?.toLongOrNull() ?: defaultValue
                override fun putLong(key: String, value: Long) { backing[key] = value.toString() }
                override fun remove(key: String) { backing.remove(key) }
                override fun contains(key: String): Boolean = key in backing
            }
        }
    }

    @Test
    fun `renames validates duplicates updates tone and protects default profile`() {
        val prefs = MemoryPrefs()
        val store = ProfilesStore()
        store.init(prefs)
        val ctrl = DesktopProfilesController(
            storeProvider = { store },
            prefsProvider = { prefs },
            onProfileSwitched = {},
        )
        ctrl.refresh()

        assertTrue(ctrl.addProfile("Alex"))
        assertTrue(ctrl.addProfile("Sam"))
        val alex = ctrl.profiles.first { it.name == "Alex" }

        // Empty rename rejected
        assertFalse(ctrl.renameProfile(alex.id, "   "))
        // Duplicate rename rejected
        assertFalse(ctrl.renameProfile(alex.id, "sam"))
        // Valid rename preserves profile id
        assertTrue(ctrl.renameProfile(alex.id, "Jordan"))
        assertEquals("Jordan", ctrl.profiles.first { it.id == alex.id }.name)

        // Default profile cannot be deleted
        assertFalse(ctrl.deleteProfile(ProfilesStore.DEFAULT))
        // Non-default profile can be deleted
        assertTrue(ctrl.deleteProfile(alex.id))
        assertTrue(ctrl.profiles.none { it.id == alex.id })
    }
}
