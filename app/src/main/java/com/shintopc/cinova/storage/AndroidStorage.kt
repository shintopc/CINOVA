package com.shintopc.cinova.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.shintopc.cinova.log.CoreLogger

object AndroidCoreLogger : CoreLogger {
    override fun d(tag: String, message: String) {
        Log.d(tag, message)
    }

    override fun i(tag: String, message: String) {
        Log.i(tag, message)
    }

    override fun w(tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
    }

    override fun e(tag: String, message: String, throwable: Throwable?) {
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
    }
}

class AndroidKeyValueStore(
    private val prefs: SharedPreferences,
    private val syncCommit: Boolean = false,
) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).finish()
    }

    override fun getInt(key: String, defaultValue: Int): Int = prefs.getInt(key, defaultValue)

    override fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).finish()
    }

    override fun getLong(key: String, defaultValue: Long): Long = prefs.getLong(key, defaultValue)

    override fun putLong(key: String, value: Long) {
        prefs.edit().putLong(key, value).finish()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).finish()
    }

    override fun contains(key: String): Boolean = prefs.contains(key)

    override fun clear() {
        prefs.edit().clear().finish()
    }

    private fun SharedPreferences.Editor.finish() {
        if (syncCommit) commit() else apply()
    }
}

class AndroidKeyValueStoreProvider(
    context: Context,
    private val syncCommit: Boolean = false,
) : KeyValueStoreProvider {
    private val appContext = context.applicationContext

    override fun store(name: String): KeyValueStore =
        AndroidKeyValueStore(appContext.getSharedPreferences(name, Context.MODE_PRIVATE), syncCommit)
}

object AndroidAppPaths {
    fun from(context: Context): AppPaths {
        val app = context.applicationContext
        return AppPaths(
            dataDir = app.filesDir,
            cacheDir = app.cacheDir,
        )
    }
}
