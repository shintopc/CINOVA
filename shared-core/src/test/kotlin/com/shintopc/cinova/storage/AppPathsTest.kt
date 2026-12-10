package com.shintopc.cinova.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppPathsTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `ensureDirectories creates data cache and roaming dirs`() {
        val root = temp.newFolder("cinova")
        val data = File(root, "data")
        val cache = File(root, "data/cache")
        val roaming = File(root, "roaming")

        val paths = AppPaths(data, cache, roaming).ensureDirectories()
        assertTrue(paths.dataDir.isDirectory)
        assertTrue(paths.cacheDir.isDirectory)
        assertTrue(paths.roamingDir!!.isDirectory)
        assertEquals(File(data, "prefs/settings.json").canonicalPath, paths.dataFile("prefs/settings.json").canonicalPath)
        assertEquals(File(cache, "img/thumb.png").canonicalPath, paths.cacheFile("img/thumb.png").canonicalPath)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `blank directory path throws`() {
        AppPaths(File(""), temp.newFolder("cache"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `regular file as directory throws`() {
        val file = temp.newFile("not_a_dir")
        AppPaths(file, temp.newFolder("cache"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `path traversal outside root throws`() {
        val paths = AppPaths(temp.newFolder("data"), temp.newFolder("cache")).ensureDirectories()
        paths.dataFile("../outside.json")
    }
}
