package com.shintopc.cinova.desktop

import com.shintopc.cinova.data.PlayCountsStore
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.desktop.storage.WindowsAppPaths
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import com.shintopc.cinova.profiles.ProfilesStore
import com.shintopc.cinova.storage.AppPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DesktopStorageTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `windows paths resolve LocalAppData and AppData cleanly`() {
        val local = temp.newFolder("Local").absolutePath
        val roaming = temp.newFolder("Roaming").absolutePath

        val paths = WindowsAppPaths.resolve(localAppData = local, appData = roaming, userHome = temp.root.absolutePath)
        assertEquals(File(local, "CINOVA").canonicalPath, paths.dataDir.canonicalPath)
        assertEquals(File(File(local, "CINOVA"), "cache").canonicalPath, paths.cacheDir.canonicalPath)
        assertEquals(File(roaming, "CINOVA").canonicalPath, paths.roamingDir!!.canonicalPath)
    }

    @Test
    fun `windows paths fall back to userHome when LocalAppData is blank`() {
        val home = temp.newFolder("UserHome")
        val paths = WindowsAppPaths.resolve(localAppData = "", appData = null, userHome = home.absolutePath)
        assertEquals(File(home, "AppData/Local/CINOVA").canonicalPath, paths.dataDir.canonicalPath)
        assertEquals(File(home, "AppData/Local/CINOVA/cache").canonicalPath, paths.cacheDir.canonicalPath)
    }

    @Test
    fun `desktop storage initializes directories and key value store`() {
        val data = File(temp.root, "CINOVA")
        val cache = File(data, "cache")
        DesktopStorage.init(AppPaths(data, cache))

        assertTrue(DesktopStorage.paths.dataDir.isDirectory)
        assertTrue(DesktopStorage.paths.cacheDir.isDirectory)

        val store = DesktopStorage.prefs.store("desktop_settings")
        store.putString("last_route", "HOME")
        assertTrue(store.contains("last_route"))
        assertEquals("HOME", store.getString("last_route"))
        store.remove("last_route")
        assertFalse(store.contains("last_route"))
    }

    @Test
    fun `shared stores persist across simulated desktop restarts`() {
        val data = File(temp.root, "CINOVA_PERSIST")
        val cache = File(data, "cache")
        val appPaths = AppPaths(data, cache)
        DesktopStorage.init(appPaths)

        val p = DesktopStorage.profiles.add(DesktopStorage.prefs, "Desktop", "GOLD")
        DesktopStorage.profiles.setContentMode(DesktopStorage.prefs, p.id, ProfilesStore.ContentMode.STRICT_BLOCK)
        DesktopStorage.profiles.select(DesktopStorage.prefs, p.id)
        DesktopStorage.reloadProfileStores()

        DesktopStorage.playCounts.record(
            DesktopStorage.prefs.store(PlayCountsStore.PREFS),
            PlayCountsStore.Kind.ONLINE,
            "Cine|1",
            "Solaris",
            "Cine",
            null,
        )
        DesktopStorage.history.record(
            targetFile = DesktopStorage.profiles.file(DesktopStorage.paths, OnlineHistoryStore.FILE_NAME),
            api = "Cine",
            url = "u1",
            name = "Solaris",
            posterUrl = null,
            posterHeaders = emptyMap(),
            type = "Movie",
            versionName = "4K",
            playData = "ep1",
            episodeLabel = null,
            isEpisode = false,
            positionMs = 15_000L,
            durationMs = 100_000L,
            adult = false,
        )
        DesktopStorage.history.flush()
        DesktopStorage.bookmarks.save(
            targetFile = DesktopStorage.profiles.file(DesktopStorage.paths, OnlineBookmarksStore.FILE_NAME),
            api = "Cine",
            url = "u1",
            name = "Solaris",
            posterUrl = null,
            posterHeaders = emptyMap(),
            type = "Movie",
        )

        // Simulate app restart by re-initializing against the same directory
        DesktopStorage.init(appPaths)
        assertEquals(p.id, DesktopStorage.profiles.currentId(DesktopStorage.prefs))
        assertEquals(ProfilesStore.ContentMode.STRICT_BLOCK, DesktopStorage.profiles.currentContentMode())
        assertEquals(1, DesktopStorage.playCounts.entries.value.size)
        assertEquals(1, DesktopStorage.history.entries.value.size)
        assertEquals(1, DesktopStorage.bookmarks.items.value.size)
    }
}
