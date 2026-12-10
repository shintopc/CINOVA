package com.shintopc.cinova.storage

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import org.json.JSONObject
import java.io.File

/**
 * Pure-JVM file-backed [KeyValueStore] using [SafeJsonStore] for atomic JSON persistence.
 */
class FileKeyValueStore(
    private val file: File,
    logger: CoreLogger = NoopCoreLogger,
) : KeyValueStore {
    private val store = SafeJsonStore(logger)
    private val values = LinkedHashMap<String, String>()
    private var loaded = false

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val json = store.read(file) { JSONObject(it) }.value ?: return
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (!json.isNull(k)) {
                values[k] = json.optString(k)
            }
        }
    }

    @Synchronized
    private fun persist() {
        val root = JSONObject()
        values.forEach { (k, v) -> root.put(k, v) }
        store.write(file, root.toString())
    }

    @Synchronized
    override fun getString(key: String): String? {
        ensureLoaded()
        return values[key]
    }

    @Synchronized
    override fun putString(key: String, value: String) {
        ensureLoaded()
        values[key] = value
        persist()
    }

    @Synchronized
    override fun remove(key: String) {
        ensureLoaded()
        if (values.remove(key) != null) {
            persist()
        }
    }

    @Synchronized
    override fun contains(key: String): Boolean {
        ensureLoaded()
        return key in values
    }

    @Synchronized
    override fun clear() {
        ensureLoaded()
        if (values.isNotEmpty()) {
            values.clear()
            persist()
        }
    }
}
