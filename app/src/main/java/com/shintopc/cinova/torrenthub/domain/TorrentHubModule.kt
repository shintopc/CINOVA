/*
 * CINOVA TorrentHub — Standalone feature module wiring.
 */
package com.shintopc.cinova.torrenthub.domain

import android.content.Context
import com.shintopc.cinova.torrenthub.data.TorrentHubRepository
import com.shintopc.cinova.torrenthub.data.TorrentHubSettings
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.InternetArchiveProvider
import com.shintopc.cinova.torrenthub.providers.LinuxTrackerProvider

object TorrentHubModule {
    @Volatile
    private var initialized = false

    lateinit var settings: TorrentHubSettings
        private set
    lateinit var repository: TorrentHubRepository
        private set
    lateinit var httpClient: TorrentHubHttpClient
        private set
    lateinit var registry: TorrentProviderRegistry
        private set
    lateinit var searchManager: TorrentSearchManager
        private set

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            settings = TorrentHubSettings(appCtx)
            repository = TorrentHubRepository(appCtx)
            httpClient = TorrentHubHttpClient(appCtx)
            val builtins = listOf(
                InternetArchiveProvider(httpClient),
                LinuxTrackerProvider(httpClient),
            )
            registry = TorrentProviderRegistry(
                builtinProviders = builtins,
                repository = repository,
                settings = settings,
                httpClient = httpClient,
            )
            searchManager = TorrentSearchManager(
                registry = registry,
                settings = settings,
            )
            initialized = true
        }
    }
}
