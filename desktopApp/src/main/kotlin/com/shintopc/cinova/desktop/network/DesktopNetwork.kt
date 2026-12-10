package com.shintopc.cinova.desktop.network

import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.NetworkConfiguration
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.stream.IptvPlaylistLoader
import com.shintopc.cinova.stream.IptvPlaylistStore

/**
 * Windows Desktop HTTP client initialization using standard JVM DNS, OkHttp 5.5.1,
 * configurable timeouts/proxy, and in-memory cookie merging.
 */
object DesktopNetwork {
    lateinit var client: HttpClientProvider
        private set

    lateinit var playlistLoader: IptvPlaylistLoader
        private set

    lateinit var playlistStore: IptvPlaylistStore
        private set

    val imageCache: DesktopImageCache = DesktopImageCache({ clientOrNull() })

    @Volatile
    private var initialized = false

    fun clientOrNull(): HttpClientProvider? = if (initialized) client else null

    fun playlistStoreOrNull(): IptvPlaylistStore? = if (initialized) playlistStore else null

    @Synchronized
    fun init(config: NetworkConfiguration = NetworkConfiguration()) {
        if (initialized && config == NetworkConfiguration()) return
        client = createDefaultHttpClientProvider(
            configuration = config,
            logger = DesktopStorage.logger,
        )
        playlistLoader = IptvPlaylistLoader(
            httpClient = client,
            logger = DesktopStorage.logger,
        )
        playlistStore = IptvPlaylistStore(
            paths = DesktopStorage.paths,
            prefsProvider = DesktopStorage.prefs,
            loader = playlistLoader,
            logger = DesktopStorage.logger,
        )
        initialized = true
        DesktopStorage.logger.i("DesktopNetwork", "Initialized desktop HTTP client (proxy=${config.proxy})")
    }
}
