package com.shintopc.cinova.profiles

import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.FileKeyValueStore
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class ProfilesStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class FolderPrefsProvider(private val dir: File) : KeyValueStoreProvider {
        private val map = ConcurrentHashMap<String, KeyValueStore>()
        override fun store(name: String): KeyValueStore =
            map.computeIfAbsent(name) { FileKeyValueStore(File(dir, "$name.json")) }
    }

    @Test
    fun `add select contentMode pin lockout and reopen persist`() {
        val prefsDir = temp.newFolder("prefs")
        val provider1 = FolderPrefsProvider(prefsDir)
        val store1 = ProfilesStore()

        val list = store1.all(provider1)
        assertEquals(1, list.size)
        assertEquals(ProfilesStore.DEFAULT, list[0].id)

        val kid = store1.add(provider1, "Kids", "AO")
        assertTrue(store1.setContentMode(provider1, kid.id, ProfilesStore.ContentMode.STRICT_BLOCK))
        assertTrue(store1.setPin(provider1, kid.id, "1234"))
        assertEquals(ProfilesStore.PinCheck.OK, store1.checkPin(provider1, kid.id, "1234"))
        assertTrue(store1.select(provider1, kid.id))

        val store2 = ProfilesStore()
        store2.init(FolderPrefsProvider(prefsDir))
        assertEquals(kid.id, store2.currentId(FolderPrefsProvider(prefsDir)))
        assertEquals(ProfilesStore.ContentMode.STRICT_BLOCK, store2.currentContentMode())
        assertTrue(store2.find(FolderPrefsProvider(prefsDir), kid.id)!!.hasPin)
    }

    @Test
    fun `pin lockout recovery questions and profile isolation paths work`() {
        val provider = FolderPrefsProvider(temp.newFolder("prefs2"))
        val paths = AppPaths(temp.newFolder("data"), temp.newFolder("cache")).ensureDirectories()
        val store = ProfilesStore()
        val p = store.add(provider, "Private", "SAKURA")
        assertTrue(store.setPin(provider, p.id, "5678"))

        repeat(5) {
            store.checkPin(provider, p.id, "0000", now = 1_000L + it)
        }
        assertEquals(ProfilesStore.PinCheck.LOCKED_OUT, store.checkPin(provider, p.id, "5678", now = 2_000L))
        assertTrue(store.lockoutLeft(provider, p.id, now = 2_000L) > 0L)

        assertTrue(store.select(provider, p.id))
        assertEquals("online_history.json", File(paths.dataFile("profiles/${p.id}"), "online_history.json").name)
        assertTrue(store.file(paths, "online_history.json").path.contains("profiles"))
        assertEquals("yt_history@p${p.id}", store.prefsName("yt_history"))

        assertTrue(store.remove(provider, p.id))
        assertEquals(ProfilesStore.DEFAULT, store.currentId(provider))
        assertFalse(store.file(paths, "online_history.json").path.contains("profiles"))
    }
}
