package com.shintopc.cinova.downloads

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomic JSON persistence for download queue tasks via [SafeJsonStore].
 */
class DownloadRepository(
    private val storeFile: File,
    logger: CoreLogger = NoopCoreLogger,
) {
    private val jsonStore = SafeJsonStore(logger)

    fun load(): List<DownloadTask> {
        val arr = jsonStore.read(storeFile) { JSONObject(it).optJSONArray("tasks") ?: JSONArray() }.value
            ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                runCatching { fromJson(o) }.getOrNull()?.let { add(it) }
            }
        }
    }

    fun save(tasks: List<DownloadTask>) {
        val root = JSONObject()
            .put("version", 1)
            .put("tasks", JSONArray().apply { tasks.forEach { put(toJson(it)) } })
        jsonStore.write(storeFile, root.toString())
    }

    private fun toJson(t: DownloadTask): JSONObject = JSONObject()
        .put("id", t.id)
        .put("title", t.title)
        .put("mediaType", t.mediaType.name)
        .put("tmdbId", t.tmdbId ?: JSONObject.NULL)
        .put("seasonNumber", t.seasonNumber ?: JSONObject.NULL)
        .put("episodeNumber", t.episodeNumber ?: JSONObject.NULL)
        .put("episodeTitle", t.episodeTitle ?: JSONObject.NULL)
        .put("posterUrl", t.posterUrl ?: JSONObject.NULL)
        .put("sourceUrl", t.sourceUrl)
        .put("destinationPath", t.destinationPath)
        .put("fileName", t.fileName)
        .put("totalBytes", t.totalBytes)
        .put("downloadedBytes", t.downloadedBytes)
        .put("createdAtMs", t.createdAtMs)
        .put("updatedAtMs", t.updatedAtMs)
        .put("status", t.status.name)
        .put("error", t.error ?: JSONObject.NULL)
        .put("supportsRange", t.supportsRange)
        .put("fileMissing", t.fileMissing)
        .put("subtitlePaths", JSONArray(t.subtitlePaths))

    private fun fromJson(o: JSONObject): DownloadTask {
        val subsArr = o.optJSONArray("subtitlePaths") ?: JSONArray()
        val subs = (0 until subsArr.length()).mapNotNull { subsArr.optString(it).takeIf { s -> s.isNotBlank() } }
        return DownloadTask(
            id = o.getString("id"),
            title = o.getString("title"),
            mediaType = runCatching { DownloadMediaType.valueOf(o.optString("mediaType")) }.getOrDefault(DownloadMediaType.OTHER),
            tmdbId = if (o.isNull("tmdbId")) null else o.optInt("tmdbId"),
            seasonNumber = if (o.isNull("seasonNumber")) null else o.optInt("seasonNumber"),
            episodeNumber = if (o.isNull("episodeNumber")) null else o.optInt("episodeNumber"),
            episodeTitle = if (o.isNull("episodeTitle")) null else o.optString("episodeTitle"),
            posterUrl = if (o.isNull("posterUrl")) null else o.optString("posterUrl"),
            sourceUrl = o.getString("sourceUrl"),
            destinationPath = o.getString("destinationPath"),
            fileName = o.getString("fileName"),
            totalBytes = o.optLong("totalBytes", -1L),
            downloadedBytes = o.optLong("downloadedBytes", 0L),
            speedBytesPerSec = 0L,
            createdAtMs = o.optLong("createdAtMs", 0L),
            updatedAtMs = o.optLong("updatedAtMs", 0L),
            status = runCatching { DownloadStatus.valueOf(o.optString("status")) }.getOrDefault(DownloadStatus.PAUSED),
            error = if (o.isNull("error")) null else o.optString("error"),
            supportsRange = o.optBoolean("supportsRange", false),
            fileMissing = o.optBoolean("fileMissing", false),
            subtitlePaths = subs,
        )
    }
}
