/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.domain

import android.net.Uri
import com.shintopc.cinova.torrenthub.data.TorrentHubSettings
import com.shintopc.cinova.torrenthub.model.GetTorrentDetailsResponse
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchProviderError
import com.shintopc.cinova.torrenthub.model.SearchResultsState
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.providers.MagnetUriProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class TorrentSearchManager(
    private val registry: TorrentProviderRegistry,
    private val settings: TorrentHubSettings,
) {
    private val resolvedMagnetCache = ConcurrentHashMap<String, String>()

    fun searchTorrents(
        query: String,
        category: TorrentCategory = TorrentCategory.All,
    ): Flow<SearchResultsState> {
        val enabledProviders = registry.getEnabledProviders(category)
        val maxResults = settings.maxResults.value
        val safeMode = settings.safeMode.value

        if (enabledProviders.isEmpty()) {
            return channelFlow { send(SearchResultsState()) }
        }

        val encodedQuery = Uri.encode(query.trim())
        return channelFlow {
            enabledProviders.forEach { provider ->
                launch {
                    val outcome = runCatchingProvider(provider) {
                        search(encodedQuery, category)
                    }
                    send(outcome)
                }
            }
        }
            .runningFold(SearchResultsState(totalProviders = enabledProviders.size)) { acc, outcome ->
                val nextCompleted = acc.completedProviders + 1
                when (outcome) {
                    is ProviderOutcome.Success -> {
                        val filtered = if (safeMode) outcome.items.filterNot { it.isNSFW } else outcome.items
                        val (merged, dups) = mergeWithDeduplication(acc.torrents, filtered)
                        acc.copy(
                            torrents = merged,
                            completedProviders = nextCompleted,
                            duplicatesRemoved = acc.duplicatesRemoved + dups,
                        )
                    }
                    is ProviderOutcome.Failure -> acc.copy(
                        errors = acc.errors + outcome.error,
                        completedProviders = nextCompleted,
                    )
                }
            }
            .transformWhile { state ->
                if (maxResults > 0 && state.torrents.size >= maxResults) {
                    emit(state.copy(torrents = state.torrents.take(maxResults)))
                    false
                } else {
                    emit(state)
                    true
                }
            }
            .flowOn(Dispatchers.IO)
    }

    fun getLatestTorrents(category: TorrentCategory = TorrentCategory.All): Flow<List<TorrentItem>> {
        val providers = registry.getEnabledLatestProviders(category)
        val safeMode = settings.safeMode.value
        if (providers.isEmpty()) return channelFlow { send(emptyList()) }

        return channelFlow {
            providers.forEach { provider ->
                launch {
                    val res = runCatchingProvider(provider) { getLatestTorrents(category) }
                    if (res is ProviderOutcome.Success) {
                        val items = if (safeMode) res.items.filterNot { it.isNSFW } else res.items
                        send(items)
                    }
                }
            }
        }
            .runningFold(emptyList<TorrentItem>()) { acc, batch ->
                mergeWithDeduplication(acc, batch).first
            }
            .flowOn(Dispatchers.IO)
    }

    fun getTopTorrents(category: TorrentCategory = TorrentCategory.All): Flow<List<TorrentItem>> {
        val providers = registry.getEnabledTopProviders(category)
        val safeMode = settings.safeMode.value
        if (providers.isEmpty()) return channelFlow { send(emptyList()) }

        return channelFlow {
            providers.forEach { provider ->
                launch {
                    val res = runCatchingProvider(provider) { getTopTorrents(category) }
                    if (res is ProviderOutcome.Success) {
                        val items = if (safeMode) res.items.filterNot { it.isNSFW } else res.items
                        send(items)
                    }
                }
            }
        }
            .runningFold(emptyList<TorrentItem>()) { acc, batch ->
                mergeWithDeduplication(acc, batch).first
            }
            .flowOn(Dispatchers.IO)
    }

    suspend fun getTorrentDetails(
        detailsPageUrl: String,
        providerName: String,
    ): GetTorrentDetailsResponse {
        if (detailsPageUrl.isBlank()) return GetTorrentDetailsResponse.UnsupportedUrl
        val provider = registry.findDetailsProvider(detailsPageUrl, providerName)
            ?: return GetTorrentDetailsResponse.UnsupportedUrl

        return try {
            val details = provider.getDetails(detailsPageUrl)
            if (details != null) {
                GetTorrentDetailsResponse.Success(details)
            } else {
                GetTorrentDetailsResponse.Unavailable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GetTorrentDetailsResponse.Error(e.message ?: "Failed to load torrent details")
        }
    }

    suspend fun resolveMagnetUri(item: TorrentItem): Result<String> {
        resolvedMagnetCache[item.id]?.let { cached ->
            if (TorrentUtils.isValidMagnetUri(cached)) return Result.success(cached)
        }

        return when (val state = item.magnetUri) {
            is MagnetUriState.Available -> {
                if (TorrentUtils.isValidMagnetUri(state.value)) {
                    resolvedMagnetCache[item.id] = state.value
                    Result.success(state.value)
                } else if (!item.fileDownloadLink.isNullOrBlank()) {
                    Result.success(item.fileDownloadLink)
                } else {
                    Result.failure(IllegalArgumentException("Invalid or unsupported magnet URI"))
                }
            }
            is MagnetUriState.RequiresFetch -> {
                val provider = registry.findProviderById(item.providerId)
                if (provider is MagnetUriProvider && state.url.isNotBlank()) {
                    runCatching {
                        val fetched = provider.getMagnetUri(state.url)
                        require(TorrentUtils.isValidMagnetUri(fetched)) {
                            "Provider returned an invalid magnet URI"
                        }
                        resolvedMagnetCache[item.id] = fetched
                        fetched
                    }
                } else if (!item.fileDownloadLink.isNullOrBlank()) {
                    Result.success(item.fileDownloadLink)
                } else if (state.url.startsWith("http", ignoreCase = true) && state.url.endsWith(".torrent", ignoreCase = true)) {
                    Result.success(state.url)
                } else {
                    Result.failure(IllegalStateException("Magnet URI is not available for this result"))
                }
            }
        }
    }

    private suspend inline fun <T : SearchProvider> runCatchingProvider(
        provider: T,
        crossinline block: suspend T.() -> List<TorrentItem>,
    ): ProviderOutcome {
        return try {
            val items = provider.block()
            registry.clearProviderError(provider.id)
            ProviderOutcome.Success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            registry.recordProviderError(provider.id, msg)
            ProviderOutcome.Failure(
                SearchProviderError(
                    providerId = provider.id,
                    providerName = provider.name,
                    message = msg,
                ),
            )
        }
    }

    companion object {
        fun mergeWithDeduplication(
            existing: List<TorrentItem>,
            incoming: List<TorrentItem>,
        ): Pair<List<TorrentItem>, Int> {
            if (incoming.isEmpty()) return existing to 0

            val seenKeys = HashSet<String>(existing.size + incoming.size)
            existing.forEach { seenKeys.add(dedupKey(it)) }

            val added = ArrayList<TorrentItem>(incoming.size)
            var duplicates = 0
            for (item in incoming) {
                val key = dedupKey(item)
                if (seenKeys.add(key)) {
                    added.add(item)
                } else {
                    duplicates++
                }
            }
            return (existing + added) to duplicates
        }

        fun dedupKey(item: TorrentItem): String {
            val hash = TorrentUtils.extractInfoHashOrNull(item.availableMagnetOrNull())
            if (!hash.isNullOrBlank()) return "btih:$hash"
            return "name:${item.name.trim().lowercase()}|${item.size.orEmpty().trim().lowercase()}"
        }
    }

    private sealed interface ProviderOutcome {
        data class Success(val items: List<TorrentItem>) : ProviderOutcome
        data class Failure(val error: SearchProviderError) : ProviderOutcome
    }
}
