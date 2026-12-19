package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.cast.DlnaProtocol
import com.shintopc.cinova.desktop.cast.WindowsDlnaCaster
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.stremio.StremioAddon
import com.shintopc.cinova.sources.stremio.StremioAddonClient
import com.shintopc.cinova.sources.stremio.StremioAddonStore
import com.shintopc.cinova.sources.stremio.StremioCatalog
import com.shintopc.cinova.sources.stremio.StremioCinovaSource
import com.shintopc.cinova.sources.stremio.StremioMetaItem
import com.shintopc.cinova.sources.stremio.StremioStreamItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Stable
class DesktopAddonsController(
    private val clientProvider: () -> StremioAddonClient = {
        StremioAddonClient(DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider())
    },
    private val storeProvider: () -> StremioAddonStore? = {
        if (DesktopStorage.isInitialized()) StremioAddonStore(DesktopStorage.paths, DesktopStorage.logger) else null
    },
    private val dlnaCaster: WindowsDlnaCaster = WindowsDlnaCaster(),
    private val onAddonsChanged: (List<StremioCinovaSource>) -> Unit = {},
    private val isEnabledProvider: () -> Boolean = { true },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var addons by mutableStateOf<List<StremioAddon>>(emptyList())
        private set
    var selectedAddon by mutableStateOf<StremioAddon?>(null)
        private set
    var selectedCatalog by mutableStateOf<StremioCatalog?>(null)
        private set
    var catalogItems by mutableStateOf<List<StremioMetaItem>>(emptyList())
        private set
    var selectedMeta by mutableStateOf<StremioMetaItem?>(null)
        private set
    var streams by mutableStateOf<List<StremioStreamItem>>(emptyList())
        private set
    var dlnaDevices by mutableStateOf<List<DlnaProtocol.Device>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isSearchingCast by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    fun clearLoaded() {
        addons = emptyList()
        selectedAddon = null
        selectedCatalog = null
        catalogItems = emptyList()
        selectedMeta = null
        streams = emptyList()
        onAddonsChanged(emptyList())
    }

    fun loadInitial() {
        if (!isEnabledProvider()) {
            clearLoaded()
            errorMessage = "Stremio Add-ons are disabled. Enable them in Settings → Developer Options."
            return
        }
        val urls = storeProvider()?.listUrls().orEmpty()
        if (urls.isEmpty()) return
        scope.launch {
            isLoading = true
            errorMessage = null
            val client = clientProvider()
            val loaded = urls.mapNotNull { client.fetchManifest(it).getOrNull() }
            addons = loaded
            onAddonsChanged(loaded.map { StremioCinovaSource(it, client) })
            if (selectedAddon == null && loaded.isNotEmpty()) {
                selectAddon(loaded.first())
            }
            isLoading = false
        }
    }

    fun addAddon(manifestUrl: String) {
        if (!isEnabledProvider()) {
            errorMessage = "Stremio Add-ons are disabled. Enable them in Settings → Developer Options."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            statusMessage = null
            val client = clientProvider()
            client.fetchManifest(manifestUrl).onSuccess { addon ->
                storeProvider()?.addUrl(addon.manifestUrl)
                addons = (addons.filterNot { it.manifestUrl == addon.manifestUrl } + addon)
                onAddonsChanged(addons.map { StremioCinovaSource(it, client) })
                statusMessage = "Added ${addon.name} v${addon.version}."
                if (selectedAddon == null) selectAddon(addon)
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to load Stremio addon manifest."
            }
            isLoading = false
        }
    }

    fun removeAddon(manifestUrl: String) {
        storeProvider()?.removeUrl(manifestUrl)
        addons = addons.filterNot { it.manifestUrl == manifestUrl }
        val client = clientProvider()
        onAddonsChanged(addons.map { StremioCinovaSource(it, client) })
        if (selectedAddon?.manifestUrl == manifestUrl) {
            selectedAddon = addons.firstOrNull()
            selectedCatalog = selectedAddon?.catalogs?.firstOrNull()
            catalogItems = emptyList()
        }
    }

    fun selectAddon(addon: StremioAddon) {
        selectedAddon = addon
        val cat = addon.catalogs.firstOrNull { !it.requiresExtra } ?: addon.catalogs.firstOrNull()
        selectedCatalog = cat
        if (cat != null && !cat.requiresExtra) {
            loadCatalog(addon, cat, null)
        } else {
            catalogItems = emptyList()
        }
    }

    fun selectCatalog(catalog: StremioCatalog, searchQuery: String? = null) {
        val addon = selectedAddon ?: return
        selectedCatalog = catalog
        loadCatalog(addon, catalog, searchQuery)
    }

    fun loadCatalog(addon: StremioAddon, catalog: StremioCatalog, searchQuery: String?) {
        scope.launch {
            isLoading = true
            errorMessage = null
            clientProvider().fetchCatalog(addon, catalog, searchQuery).onSuccess { items ->
                catalogItems = items
                selectedMeta = null
                streams = emptyList()
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to load catalog."
            }
            isLoading = false
        }
    }

    fun loadStreams(item: StremioMetaItem) {
        selectedMeta = item
        scope.launch {
            isLoading = true
            errorMessage = null
            streams = clientProvider().fetchStreams(addons, item.type, item.id)
            if (streams.isEmpty()) {
                statusMessage = "No HTTP streams returned by installed addons for ${item.name}."
            } else {
                statusMessage = "Found ${streams.size} stream(s) for ${item.name}."
            }
            isLoading = false
        }
    }

    fun discoverDlnaDevices() {
        scope.launch {
            isSearchingCast = true
            errorMessage = null
            val found = dlnaCaster.discover()
            dlnaDevices = found
            statusMessage = if (found.isEmpty()) {
                "No DLNA/UPnP TVs found on local network."
            } else {
                "Found ${found.size} DLNA device(s)."
            }
            isSearchingCast = false
        }
    }

    fun castToDevice(device: DlnaProtocol.Device, url: String, title: String) {
        scope.launch {
            errorMessage = null
            val mime = if (url.contains(".m3u8", ignoreCase = true)) "application/x-mpegURL" else "video/mp4"
            dlnaCaster.play(device, url, title, mime).onSuccess {
                statusMessage = "Casting \"$title\" to ${device.name}."
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to cast to ${device.name}."
            }
        }
    }
}
