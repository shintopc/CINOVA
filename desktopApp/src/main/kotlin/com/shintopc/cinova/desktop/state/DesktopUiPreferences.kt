package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.storage.KeyValueStoreProvider

@Stable
class DesktopUiPreferences(
    private val prefsProvider: () -> KeyValueStoreProvider? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.prefs else null
    },
) {
    companion object {
        const val STORE_NAME = "desktop_ui"
        private const val KEY_SIDEBAR_COLLAPSED = "sidebar_collapsed"
        private const val KEY_ANIMATIONS_ENABLED = "animations_enabled"
        private const val KEY_COMPACT_DENSITY = "compact_density"
        private const val KEY_DEFAULT_ROUTE = "default_route"
    }

    var sidebarCollapsed by mutableStateOf(false)
        private set

    var animationsEnabled by mutableStateOf(true)
        private set

    var compactDensity by mutableStateOf(false)
        private set

    var defaultRoute by mutableStateOf(DesktopRoute.HOME)
        private set

    fun load() {
        val store = prefsProvider()?.store(STORE_NAME) ?: return
        sidebarCollapsed = store.getString(KEY_SIDEBAR_COLLAPSED)?.toBooleanStrictOrNull() ?: false
        animationsEnabled = store.getString(KEY_ANIMATIONS_ENABLED)?.toBooleanStrictOrNull() ?: true
        compactDensity = store.getString(KEY_COMPACT_DENSITY)?.toBooleanStrictOrNull() ?: false
        val savedRoute = store.getString(KEY_DEFAULT_ROUTE)
        defaultRoute = DesktopRoute.entries.firstOrNull { it.name == savedRoute } ?: DesktopRoute.HOME
    }

    fun toggleSidebar() = updateSidebarCollapsed(!sidebarCollapsed)

    fun updateSidebarCollapsed(collapsed: Boolean) {
        sidebarCollapsed = collapsed
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_SIDEBAR_COLLAPSED, collapsed.toString())
    }

    fun updateAnimationsEnabled(enabled: Boolean) {
        animationsEnabled = enabled
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_ANIMATIONS_ENABLED, enabled.toString())
    }

    fun updateCompactDensity(compact: Boolean) {
        compactDensity = compact
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_COMPACT_DENSITY, compact.toString())
    }

    fun updateDefaultRoute(route: DesktopRoute) {
        defaultRoute = route
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEFAULT_ROUTE, route.name)
    }
}
