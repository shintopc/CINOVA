package com.shintopc.cinova.desktop.storage

import com.shintopc.cinova.data.PlayCountsStore
import com.shintopc.cinova.log.ConsoleCoreLogger
import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.online.OnlineBookmarksStore
import com.shintopc.cinova.online.OnlineHistoryStore
import com.shintopc.cinova.profiles.ProfilesStore
import com.shintopc.cinova.storage.AppPaths
import com.shintopc.cinova.storage.FileKeyValueStore
import com.shintopc.cinova.storage.KeyValueStore
import com.shintopc.cinova.storage.KeyValueStoreProvider
import com.shintopc.cinova.storage.SafeJsonStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object WindowsAppPaths {
    fun resolve(
        localAppData: String? = System.getenv("LOCALAPPDATA"),
        appData: String? = System.getenv("APPDATA"),
        userHome: String = System.getProperty("user.home"),
    ): AppPaths {
        val localRoot = localAppData?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(File(File(userHome, "AppData"), "Local"), "").let { it }
        val dataDir = File(localRoot, "CINOVA")
        val cacheDir = File(dataDir, "cache")
        val roamingDir = appData?.takeIf { it.isNotBlank() }?.let { File(File(it), "CINOVA") }
        return AppPaths(
            dataDir = dataDir,
            cacheDir = cacheDir,
            roamingDir = roamingDir,
        )
    }
}

class WindowsKeyValueStoreProvider(
    private val paths: AppPaths,
    private val logger: CoreLogger = ConsoleCoreLogger,
) : KeyValueStoreProvider {
    private val stores = ConcurrentHashMap<String, KeyValueStore>()

    override fun store(name: String): KeyValueStore {
        val safeName = name.trim().replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "default" }
        return stores.computeIfAbsent(safeName) {
            FileKeyValueStore(paths.dataFile("prefs/$safeName.json"), logger)
        }
    }
}

object DesktopStorage {
    val logger: CoreLogger = ConsoleCoreLogger
    lateinit var paths: AppPaths
        private set
    lateinit var prefs: KeyValueStoreProvider
        private set
    val jsonStore: SafeJsonStore = SafeJsonStore(logger)
    val profiles: ProfilesStore = ProfilesStore()
    val playCounts: PlayCountsStore = PlayCountsStore()
    val history: OnlineHistoryStore = OnlineHistoryStore(logger)
    val bookmarks: OnlineBookmarksStore = OnlineBookmarksStore(logger)
    @Volatile
    private var initialized = false

    fun isInitialized(): Boolean = initialized

    @Synchronized
    fun init(customPaths: AppPaths? = null) {
        if (initialized && customPaths == null) return
        val resolved = (customPaths ?: WindowsAppPaths.resolve()).ensureDirectories()
        paths = resolved
        prefs = WindowsKeyValueStoreProvider(resolved, logger)
        profiles.unload()
        profiles.init(prefs)
        playCounts.resetForReload()
        playCounts.ensureLoaded(prefs.store(PlayCountsStore.PREFS))
        reloadProfileStores()
        initialized = true
        logger.i("DesktopStorage", "Initialized storage at ${resolved.dataDir.absolutePath}")
    }

    @Synchronized
    fun reloadProfileStores() {
        history.unloadForTests()
        history.ensureLoaded(profiles.file(paths, OnlineHistoryStore.FILE_NAME))
        bookmarks.unloadForTests()
        bookmarks.ensureLoaded(profiles.file(paths, OnlineBookmarksStore.FILE_NAME))
    }
}
