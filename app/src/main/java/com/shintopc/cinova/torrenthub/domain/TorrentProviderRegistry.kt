/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.domain

import com.shintopc.cinova.torrenthub.data.TorrentHubRepository
import com.shintopc.cinova.torrenthub.data.TorrentHubSettings
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.model.SearchProviderInfo
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.providers.TorznabSearchProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import java.util.concurrent.ConcurrentHashMap

class TorrentProviderRegistry(
    private val builtinProviders: List<SearchProvider>,
    private val repository: TorrentHubRepository,
    private val settings: TorrentHubSettings,
    private val httpClient: TorrentHubHttpClient,
) {
    private val providerErrors = MutableStateFlow<Map<SearchProviderId, String>>(emptyMap())
    private val providerAvailability = MutableStateFlow<Map<SearchProviderId, Boolean>>(emptyMap())
    private val sessionErrors = ConcurrentHashMap<SearchProviderId, String>()

    init {
        val defaultIds = builtinProviders.filter { it.enabledByDefault }.map { it.id }.toSet()
        settings.initializeDefaultProvidersIfNeeded(defaultIds)
    }

    fun observeProviderInfos(): Flow<List<SearchProviderInfo>> = combine(
        repository.torznabConfigs,
        settings.enabledProviderIds,
        settings.safeMode,
        providerErrors,
        providerAvailability,
    ) { torznabConfigs, enabledIds, safeMode, errors, availability ->
        val enabled = enabledIds.orEmpty()
        val builtinInfos = builtinProviders.map { p ->
            val allowedBySafeMode = !safeMode || p.safety == SearchProviderSafety.Safe
            SearchProviderInfo(
                id = p.id,
                name = p.name,
                url = p.url,
                supportedCategories = p.supportedCategories,
                safety = p.safety,
                isEnabled = allowedBySafeMode && (p.id in enabled),
                isTorznab = false,
                lastError = errors[p.id],
                isAvailable = availability[p.id],
            )
        }
        val torznabInfos = torznabConfigs.map { cfg ->
            SearchProviderInfo(
                id = cfg.id,
                name = cfg.name,
                url = cfg.url,
                supportedCategories = cfg.supportedCategories,
                safety = SearchProviderSafety.Safe,
                isEnabled = cfg.id in enabled,
                isTorznab = true,
                lastError = errors[cfg.id],
                isAvailable = availability[cfg.id],
            )
        }
        builtinInfos + torznabInfos
    }

    fun getAllProviders(): List<SearchProvider> {
        val torznab = repository.torznabConfigs.value.map { TorznabSearchProvider(it, httpClient) }
        return builtinProviders + torznab
    }

    fun getEnabledProviders(category: TorrentCategory = TorrentCategory.All): List<SearchProvider> {
        val safeMode = settings.safeMode.value
        val enabledIds = settings.enabledProviderIds.value.orEmpty()
        return getAllProviders().filter { provider ->
            val safeAllowed = !safeMode || provider.safety == SearchProviderSafety.Safe
            val catAllowed = category == TorrentCategory.All || category in provider.supportedCategories
            safeAllowed && (provider.id in enabledIds) && catAllowed
        }
    }

    fun getEnabledLatestProviders(category: TorrentCategory = TorrentCategory.All): List<LatestTorrentsProvider> =
        getEnabledProviders(category).filterIsInstance<LatestTorrentsProvider>()

    fun getEnabledTopProviders(category: TorrentCategory = TorrentCategory.All): List<TopTorrentsProvider> =
        getEnabledProviders(category).filterIsInstance<TopTorrentsProvider>()

    fun findProviderById(id: SearchProviderId): SearchProvider? =
        getAllProviders().firstOrNull { it.id == id }

    fun findDetailsProvider(detailsPageUrl: String, providerName: String): TorrentDetailsProvider? {
        val detailsProviders = getAllProviders().filterIsInstance<TorrentDetailsProvider>()
        return detailsProviders.firstOrNull { detailsPageUrl.startsWith(it.url, ignoreCase = true) }
            ?: detailsProviders.firstOrNull { p ->
                p.alternateUrlDomains.any { domain -> detailsPageUrl.startsWith(domain, ignoreCase = true) }
            }
            ?: detailsProviders.firstOrNull { it.name.equals(providerName, ignoreCase = true) }
    }

    fun recordProviderError(providerId: SearchProviderId, message: String) {
        sessionErrors[providerId] = message
        providerErrors.value = sessionErrors.toMap()
    }

    fun clearProviderError(providerId: SearchProviderId) {
        if (sessionErrors.remove(providerId) != null) {
            providerErrors.value = sessionErrors.toMap()
        }
    }

    suspend fun checkAvailability() = coroutineScope {
        val providers = getAllProviders()
        val results = providers.map { p ->
            async {
                val ok = httpClient.checkReachable(p.url)
                p.id to ok
            }
        }.awaitAll().toMap()
        providerAvailability.value = results
    }
}
