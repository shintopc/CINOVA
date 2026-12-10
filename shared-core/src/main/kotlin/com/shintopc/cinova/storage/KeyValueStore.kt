package com.shintopc.cinova.storage

/**
 * Minimal platform-independent key-value store (mirrors Android SharedPreferences string operations).
 */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getInt(key: String, defaultValue: Int = 0): Int = getString(key)?.toIntOrNull() ?: defaultValue
    fun putInt(key: String, value: Int) = putString(key, value.toString())
    fun getLong(key: String, defaultValue: Long = 0L): Long = getString(key)?.toLongOrNull() ?: defaultValue
    fun putLong(key: String, value: Long) = putString(key, value.toString())
    fun remove(key: String)
    fun contains(key: String): Boolean
    fun clear() = Unit
}

interface KeyValueStoreProvider {
    fun store(name: String): KeyValueStore
}

/** Thread-safe in-memory [KeyValueStore] for tests and ephemeral previews. */
class InMemoryKeyValueStore : KeyValueStore {
    private val map = LinkedHashMap<String, String>()

    @Synchronized
    override fun getString(key: String): String? = map[key]

    @Synchronized
    override fun putString(key: String, value: String) {
        map[key] = value
    }

    @Synchronized
    override fun remove(key: String) {
        map.remove(key)
    }

    @Synchronized
    override fun contains(key: String): Boolean = key in map

    @Synchronized
    override fun clear() {
        map.clear()
    }
}
