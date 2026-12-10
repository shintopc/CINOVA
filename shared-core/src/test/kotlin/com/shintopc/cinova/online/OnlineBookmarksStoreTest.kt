package com.shintopc.cinova.online

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnlineBookmarksStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `save duplicate toggleWatchLater toggleFavorite and reopen persist`() {
        val file = File(temp.root, OnlineBookmarksStore.FILE_NAME)
        val store1 = OnlineBookmarksStore()

        store1.save(file, "Cine", "u1", "Movie 1", null, emptyMap(), "Movie", OnlineBookmarksStore.Status.WATCHING, now = 10L)
        store1.save(file, "Cine", "u1", "Movie 1 Updated", null, emptyMap(), "Movie", OnlineBookmarksStore.Status.PLAN, now = 20L)
        assertEquals(1, store1.items.value.size)
        assertEquals("Movie 1 Updated", store1.items.value[0].name)

        assertEquals(
            OnlineBookmarksStore.Change.ADDED,
            store1.toggleFavorite(file, "Cine", "u2", "Fav Only", null, emptyMap(), "Series"),
        )
        assertFalse(store1.isSaved("Cine", "u2"))
        assertTrue(store1.marks.value["Cine|u2"]!!.favorite)

        val store2 = OnlineBookmarksStore()
        store2.ensureLoaded(file)
        assertEquals(2, store2.items.value.size)
        assertEquals(OnlineBookmarksStore.Status.NONE, store2.get("Cine", "u2")!!.status)
    }

    @Test
    fun `malformed bookmarks json loads safely`() {
        val file = File(temp.root, OnlineBookmarksStore.FILE_NAME)
        file.writeText("{bad")
        val store = OnlineBookmarksStore()
        store.ensureLoaded(file)
        assertTrue(store.items.value.isEmpty())
    }
}
