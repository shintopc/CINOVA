package com.shintopc.cinova.sources.stremio

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import java.io.File

/**
 * Persists saved Stremio addon manifest URLs in `stremio/addons.json` via [SafeJsonStore].
 */
class StremioAddonStore(
    private val paths: AppPaths,
    logger: CoreLogger = ConsoleCoreLogger,
) {
    private val jsonStore = SafeJsonStore(logger)
    private val lock = Any()

    private fun file(): File = paths.dataFile("stremio/addons.json")

    fun listUrls(): List<String> = synchronized(lock) {
        val res = jsonStore.read(file()) { text ->
            val arr = JSONArray(text)
            List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
        }
        res.value.orEmpty()
    }

    fun addUrl(url: String): List<String> = synchronized(lock) {
        val clean = url.trim()
        if (clean.isEmpty()) return@synchronized listUrls()
        val next = (listUrls() + clean).distinct()
        jsonStore.write(file(), JSONArray(next).toString())
        next
    }

    fun removeUrl(url: String): List<String> = synchronized(lock) {
        val next = listUrls().filterNot { it == url }
        jsonStore.write(file(), JSONArray(next).toString())
        next
    }
}
