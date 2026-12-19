/*
 * CINOVA TorrentHub — Persistent settings backed by SharedPreferences + StateFlow.
 * Safe Mode is enabled by default.
 */
package com.shintopc.cinova.torrenthub.data

import android.content.Context
import android.content.SharedPreferences
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.model.SortCriteria
import com.shintopc.cinova.torrenthub.model.SortOptions
import com.shintopc.cinova.torrenthub.model.SortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TorrentHubSettings(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _safeMode = MutableStateFlow(prefs.getBoolean(KEY_SAFE_MODE, true))
    val safeMode: StateFlow<Boolean> = _safeMode.asStateFlow()

    private val _saveSearchHistory = MutableStateFlow(prefs.getBoolean(KEY_SAVE_SEARCH_HISTORY, true))
    val saveSearchHistory: StateFlow<Boolean> = _saveSearchHistory.asStateFlow()

    private val _maxResults = MutableStateFlow(prefs.getInt(KEY_MAX_RESULTS, 150))
    val maxResults: StateFlow<Int> = _maxResults.asStateFlow()

    private val _defaultSort = MutableStateFlow(readSortOptions())
    val defaultSort: StateFlow<SortOptions> = _defaultSort.asStateFlow()

    private val _enabledProviderIds = MutableStateFlow(readEnabledProviders())
    val enabledProviderIds: StateFlow<Set<SearchProviderId>?> = _enabledProviderIds.asStateFlow()

    fun setSafeMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAFE_MODE, enabled).apply()
        _safeMode.value = enabled
    }

    fun setSaveSearchHistory(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SAVE_SEARCH_HISTORY, enabled).apply()
        _saveSearchHistory.value = enabled
    }

    fun setMaxResults(limit: Int) {
        val clamped = limit.coerceIn(0, 1000)
        prefs.edit().putInt(KEY_MAX_RESULTS, clamped).apply()
        _maxResults.value = clamped
    }

    fun setDefaultSort(options: SortOptions) {
        prefs.edit()
            .putString(KEY_SORT_CRITERIA, options.criteria.name)
            .putString(KEY_SORT_ORDER, options.order.name)
            .apply()
        _defaultSort.value = options
    }

    fun initializeDefaultProvidersIfNeeded(defaultIds: Set<SearchProviderId>) {
        if (prefs.contains(KEY_ENABLED_PROVIDERS_INITIALIZED)) return
        prefs.edit()
            .putStringSet(KEY_ENABLED_PROVIDERS, defaultIds)
            .putBoolean(KEY_ENABLED_PROVIDERS_INITIALIZED, true)
            .apply()
        _enabledProviderIds.value = defaultIds
    }

    fun setProviderEnabled(id: SearchProviderId, enabled: Boolean) {
        val current = _enabledProviderIds.value.orEmpty().toMutableSet()
        if (enabled) current.add(id) else current.remove(id)
        setProvidersEnabled(current)
    }

    fun setProvidersEnabled(ids: Set<SearchProviderId>) {
        val copy = ids.toSet()
        prefs.edit()
            .putStringSet(KEY_ENABLED_PROVIDERS, copy)
            .putBoolean(KEY_ENABLED_PROVIDERS_INITIALIZED, true)
            .apply()
        _enabledProviderIds.value = copy
    }

    private fun readEnabledProviders(): Set<SearchProviderId>? {
        if (!prefs.contains(KEY_ENABLED_PROVIDERS_INITIALIZED)) return null
        return prefs.getStringSet(KEY_ENABLED_PROVIDERS, emptySet())?.toSet().orEmpty()
    }

    private fun readSortOptions(): SortOptions {
        val criteriaName = prefs.getString(KEY_SORT_CRITERIA, SortCriteria.Default.name)
        val orderName = prefs.getString(KEY_SORT_ORDER, SortOrder.Default.name)
        val criteria = runCatching { SortCriteria.valueOf(criteriaName ?: "") }.getOrDefault(SortCriteria.Default)
        val order = runCatching { SortOrder.valueOf(orderName ?: "") }.getOrDefault(SortOrder.Default)
        return SortOptions(criteria, order)
    }

    companion object {
        private const val PREFS_NAME = "cinova_torrent_hub_prefs"
        private const val KEY_SAFE_MODE = "safe_mode"
        private const val KEY_SAVE_SEARCH_HISTORY = "save_search_history"
        private const val KEY_MAX_RESULTS = "max_results"
        private const val KEY_SORT_CRITERIA = "sort_criteria"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_ENABLED_PROVIDERS = "enabled_providers"
        private const val KEY_ENABLED_PROVIDERS_INITIALIZED = "enabled_providers_initialized"
    }
}
