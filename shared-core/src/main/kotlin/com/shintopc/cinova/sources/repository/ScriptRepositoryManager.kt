package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.security.PublicOnly
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class RepositoryRecord(
    val url: String,
    val name: String,
    val ecosystem: CinovaEcosystem,
    val enabled: Boolean = false,
    val addedAtMs: Long = System.currentTimeMillis(),
) {
    val key: String get() = sha256(url).take(12)
}

data class InstalledPluginRecord(
    val repoUrl: String,
    val ecosystem: CinovaEcosystem,
    val id: String,
    val name: String,
    val version: String,
    val language: String? = null,
    val enabled: Boolean = false,
    val status: CinovaSourceStatus = CinovaSourceStatus.READY,
    val sha256Hashes: Map<String, String> = emptyMap(),
    val permissions: List<String> = listOf("network:public"),
    val installedAtMs: Long = System.currentTimeMillis(),
    val lastError: String? = null,
) {
    val key: String get() = "${ecosystem.name.lowercase()}:${sha256(repoUrl).take(12)}:$id"
    val storeName: String get() = key.replace(':', '_')
}

data class InstallHistoryEntry(
    val pluginKey: String,
    val action: String,
    val success: Boolean,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Pure-JVM repository and plugin registry stored at `scripts/registry.json` via [SafeJsonStore].
 */
class ScriptRepositoryManager(
    private val paths: AppPaths,
    private val logger: CoreLogger = ConsoleCoreLogger,
) {
    companion object {
        const val MAX_MANIFEST_BYTES = 1L * 1024 * 1024
        const val MAX_FILE_BYTES = 2L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 50L * 1024 * 1024

        val SUPPORTED_ECOSYSTEMS = setOf(
            CinovaEcosystem.STREMIO,
            CinovaEcosystem.NUVIO,
            CinovaEcosystem.VEGA,
            CinovaEcosystem.ZANGETSU,
            CinovaEcosystem.SKYSTREAM,
            CinovaEcosystem.CINOVA_NATIVE,
        )
    }

    private val jsonStore = SafeJsonStore(logger)
    private val lock = Any()
    private val registryFile: File get() = paths.dataFile("scripts/registry.json")

    private val repos = linkedMapOf<String, RepositoryRecord>()
    private val plugins = linkedMapOf<String, InstalledPluginRecord>()
    private val history = mutableListOf<InstallHistoryEntry>()
    private var loaded = false

    fun load() = synchronized(lock) {
        if (loaded) return@synchronized
        val res = jsonStore.read(registryFile) { JSONObject(it) }
        val root = res.value
        if (root != null) {
            root.optJSONArray("repos")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url").takeIf { it.isNotBlank() } ?: continue
                    val eco = parseEcosystem(o.optString("ecosystem")) ?: continue
                    repos[url] = RepositoryRecord(
                        url = url,
                        name = o.optString("name").ifBlank { url },
                        ecosystem = eco,
                        enabled = o.optBoolean("enabled", false),
                        addedAtMs = o.optLong("addedAtMs", 0L),
                    )
                }
            }
            root.optJSONArray("plugins")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val eco = parseEcosystem(o.optString("ecosystem")) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val repoUrl = o.optString("repoUrl")
                    val hashes = mutableMapOf<String, String>()
                    o.optJSONObject("hashes")?.let { h ->
                        h.keys().forEach { k -> hashes[k] = h.optString(k) }
                    }
                    val perms = o.optJSONArray("permissions")?.let { p ->
                        List(p.length()) { idx -> p.optString(idx) }.filter { it.isNotBlank() }
                    } ?: listOf("network:public")
                    val status = CinovaSourceStatus.entries.firstOrNull { it.name == o.optString("status") }
                        ?: if (eco in SUPPORTED_ECOSYSTEMS) CinovaSourceStatus.READY else CinovaSourceStatus.REVIEW_REQUIRED
                    val rec = InstalledPluginRecord(
                        repoUrl = repoUrl,
                        ecosystem = eco,
                        id = id,
                        name = o.optString("name").ifBlank { id },
                        version = o.optString("version").ifBlank { "1.0.0" },
                        language = o.optString("language").takeIf { it.isNotBlank() },
                        enabled = o.optBoolean("enabled", false),
                        status = status,
                        sha256Hashes = hashes,
                        permissions = perms,
                        installedAtMs = o.optLong("installedAtMs", 0L),
                        lastError = o.optString("lastError").takeIf { it.isNotBlank() },
                    )
                    plugins[rec.key] = rec
                }
            }
            root.optJSONArray("history")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    history += InstallHistoryEntry(
                        pluginKey = o.optString("pluginKey"),
                        action = o.optString("action"),
                        success = o.optBoolean("success", true),
                        message = o.optString("message"),
                        timestampMs = o.optLong("timestampMs", 0L),
                    )
                }
            }
        }
        loaded = true
    }

    fun listRepositories(): List<RepositoryRecord> = synchronized(lock) { load(); repos.values.toList() }
    fun listPlugins(): List<InstalledPluginRecord> = synchronized(lock) { load(); plugins.values.toList() }
    fun listHistory(): List<InstallHistoryEntry> = synchronized(lock) { load(); history.toList() }

    fun addRepository(url: String, name: String, ecosystem: CinovaEcosystem, enforceHttps: Boolean = true): RepositoryRecord =
        synchronized(lock) {
            load()
            val cleanUrl = url.trim()
            if (enforceHttps) {
                require(cleanUrl.startsWith("https://", ignoreCase = true)) { "Repository URL must use HTTPS" }
            }
            val rec = RepositoryRecord(url = cleanUrl, name = name.trim().ifBlank { cleanUrl }, ecosystem = ecosystem)
            repos[cleanUrl] = rec
            save()
            rec
        }

    fun removeRepository(url: String) = synchronized(lock) {
        load()
        repos.remove(url)
        save()
    }

    fun pluginDir(record: InstalledPluginRecord): File {
        val repoKey = sha256(record.repoUrl).take(12)
        return paths.dataFile("scripts/${record.ecosystem.name.lowercase()}/$repoKey/${record.id}").apply { mkdirs() }
    }

    fun registerPlugin(record: InstalledPluginRecord): InstalledPluginRecord = synchronized(lock) {
        load()
        val safeStatus = when {
            record.ecosystem !in SUPPORTED_ECOSYSTEMS -> CinovaSourceStatus.REVIEW_REQUIRED
            !record.enabled -> CinovaSourceStatus.DISABLED
            else -> record.status
        }
        val normalized = record.copy(status = safeStatus)
        plugins[normalized.key] = normalized
        recordHistory(normalized.key, "install", true, "Registered ${normalized.name} v${normalized.version} (${normalized.status.name})")
        save()
        normalized
    }

    fun setPluginEnabled(pluginKey: String, enabled: Boolean): Boolean = synchronized(lock) {
        load()
        val existing = plugins[pluginKey] ?: return@synchronized false
        val newStatus = if (enabled) {
            if (existing.ecosystem in SUPPORTED_ECOSYSTEMS) CinovaSourceStatus.READY else CinovaSourceStatus.REVIEW_REQUIRED
        } else {
            CinovaSourceStatus.DISABLED
        }
        plugins[pluginKey] = existing.copy(enabled = enabled, status = newStatus)
        recordHistory(pluginKey, if (enabled) "enable" else "disable", true, "Plugin ${if (enabled) "enabled" else "disabled"}")
        save()
        true
    }

    fun uninstallPlugin(pluginKey: String): Boolean = synchronized(lock) {
        load()
        val existing = plugins.remove(pluginKey) ?: return@synchronized false
        runCatching { pluginDir(existing).deleteRecursively() }
        recordHistory(pluginKey, "uninstall", true, "Removed ${existing.name}")
        save()
        true
    }

    fun verifyPluginIntegrity(record: InstalledPluginRecord): Boolean {
        val dir = pluginDir(record)
        if (record.sha256Hashes.isEmpty()) return true
        return record.sha256Hashes.all { (name, expectedHash) ->
            val f = File(dir, name)
            f.isFile && sha256(f.readBytes()).equals(expectedHash, ignoreCase = true)
        }
    }

    fun validateHttpsPublic(url: String) = PublicOnly.requirePublicUrl(url, allowHttp = false)

    private fun recordHistory(key: String, action: String, success: Boolean, message: String) {
        history.add(0, InstallHistoryEntry(key, action, success, message))
        while (history.size > 100) history.removeLast()
    }

    private fun parseEcosystem(name: String): CinovaEcosystem? =
        CinovaEcosystem.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun save() {
        val root = JSONObject()
        val reposArr = JSONArray()
        repos.values.forEach { r ->
            reposArr.put(
                JSONObject()
                    .put("url", r.url)
                    .put("name", r.name)
                    .put("ecosystem", r.ecosystem.name)
                    .put("enabled", r.enabled)
                    .put("addedAtMs", r.addedAtMs),
            )
        }
        val pluginsArr = JSONArray()
        plugins.values.forEach { p ->
            val hashes = JSONObject().apply { p.sha256Hashes.forEach { (k, v) -> put(k, v) } }
            pluginsArr.put(
                JSONObject()
                    .put("repoUrl", p.repoUrl)
                    .put("ecosystem", p.ecosystem.name)
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("version", p.version)
                    .put("language", p.language ?: "")
                    .put("enabled", p.enabled)
                    .put("status", p.status.name)
                    .put("hashes", hashes)
                    .put("permissions", JSONArray(p.permissions))
                    .put("installedAtMs", p.installedAtMs)
                    .put("lastError", p.lastError ?: ""),
            )
        }
        val histArr = JSONArray()
        history.forEach { h ->
            histArr.put(
                JSONObject()
                    .put("pluginKey", h.pluginKey)
                    .put("action", h.action)
                    .put("success", h.success)
                    .put("message", h.message)
                    .put("timestampMs", h.timestampMs),
            )
        }
        root.put("repos", reposArr).put("plugins", pluginsArr).put("history", histArr)
        jsonStore.write(registryFile, root.toString())
    }
}

internal fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
