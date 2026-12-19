package com.shintopc.cinova.sources.smb

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Persists SMB network share definitions under `smb/shares.json`.
 */
class SmbShareStore(
    private val paths: AppPaths,
    logger: CoreLogger = ConsoleCoreLogger,
) {
    private val jsonStore = SafeJsonStore(logger)
    private val lock = Any()

    private fun file(): File = paths.dataFile("smb/shares.json")

    fun listShares(): List<SmbShareConfig> = synchronized(lock) {
        val res = jsonStore.read(file()) { text ->
            val arr = JSONArray(text)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val name = o.optString("name").ifBlank { url }
                    add(
                        SmbShareConfig(
                            id = id,
                            name = name,
                            url = url,
                            username = o.optString("user"),
                            password = o.optString("pass"),
                        ),
                    )
                }
            }
        }
        res.value.orEmpty()
    }

    fun addShare(
        name: String,
        url: String,
        username: String = "",
        password: String = "",
    ): SmbShareConfig = synchronized(lock) {
        val parsed = ParsedSmbUrl.parse(url)
        val cleanUrl = buildString {
            append("smb://").append(parsed.host).append('/').append(parsed.shareName)
            if (parsed.basePath.isNotBlank()) append('/').append(parsed.basePath.replace('\\', '/'))
        }
        val config = SmbShareConfig(
            id = UUID.randomUUID().toString().take(8),
            name = name.trim().ifBlank { "${parsed.host}/${parsed.shareName}" },
            url = cleanUrl,
            username = username.trim(),
            password = password,
        )
        saveAll(listShares() + config)
        config
    }

    fun removeShare(id: String): List<SmbShareConfig> = synchronized(lock) {
        val next = listShares().filterNot { it.id == id }
        saveAll(next)
        next
    }

    private fun saveAll(shares: List<SmbShareConfig>) {
        val arr = JSONArray()
        shares.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("user", s.username)
                    .put("pass", s.password),
            )
        }
        jsonStore.write(file(), arr.toString())
    }
}
