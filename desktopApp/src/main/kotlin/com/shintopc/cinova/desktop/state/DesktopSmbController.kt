package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.security.WindowsDpapiSecretBox
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.sources.smb.SmbEntry
import com.shintopc.cinova.sources.smb.SmbShareClient
import com.shintopc.cinova.sources.smb.SmbShareConfig
import com.shintopc.cinova.sources.smb.SmbShareStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Stable
class DesktopSmbController(
    private val storeProvider: () -> SmbShareStore? = {
        if (DesktopStorage.isInitialized()) SmbShareStore(DesktopStorage.paths, DesktopStorage.logger) else null
    },
    private val client: SmbShareClient = SmbShareClient(),
    private val isEnabledProvider: () -> Boolean = { true },
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var shares by mutableStateOf<List<SmbShareConfig>>(emptyList())
        private set
    var selectedShare by mutableStateOf<SmbShareConfig?>(null)
        private set
    var currentPath by mutableStateOf("")
        private set
    var entries by mutableStateOf<List<SmbEntry>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    fun clearLoaded() {
        shares = emptyList()
        selectedShare = null
        currentPath = ""
        entries = emptyList()
    }

    fun loadInitial() {
        if (!isEnabledProvider()) {
            clearLoaded()
            errorMessage = "SMB Shares are disabled. Enable them in Settings → Developer Options."
            return
        }
        shares = storeProvider()?.listShares().orEmpty().map(::decryptShare)
        if (selectedShare == null && shares.isNotEmpty()) {
            openShare(shares.first())
        }
    }

    fun addShare(name: String, url: String, username: String, password: String): Boolean {
        if (!isEnabledProvider()) {
            errorMessage = "SMB Shares are disabled. Enable them in Settings → Developer Options."
            return false
        }
        val store = storeProvider() ?: return false
        return runCatching {
            val encryptedPass = WindowsDpapiSecretBox.protect(password)
            val created = decryptShare(store.addShare(name, url, username, encryptedPass))
            shares = store.listShares().map(::decryptShare)
            errorMessage = null
            statusMessage = "Added SMB share \"${created.name}\"."
            openShare(created)
            true
        }.getOrElse { err ->
            errorMessage = err.message ?: "Invalid SMB share URL."
            false
        }
    }

    private fun decryptShare(share: SmbShareConfig): SmbShareConfig {
        val plain = WindowsDpapiSecretBox.unprotect(share.password) ?: ""
        return share.copy(password = plain)
    }

    fun removeShare(id: String) {
        client.unregister(id)
        shares = storeProvider()?.removeShare(id).orEmpty().map(::decryptShare)
        if (selectedShare?.id == id) {
            selectedShare = shares.firstOrNull()
            currentPath = ""
            entries = emptyList()
            selectedShare?.let(::openShare)
        }
    }

    fun openShare(share: SmbShareConfig) {
        selectedShare = share
        browsePath(share, "")
    }

    fun openDirectory(entry: SmbEntry) {
        val share = selectedShare ?: return
        if (!entry.isDirectory) return
        browsePath(share, entry.path)
    }

    fun navigateUp() {
        val share = selectedShare ?: return
        if (currentPath.isBlank()) return
        val parent = currentPath.substringBeforeLast('/', "")
        browsePath(share, parent)
    }

    fun refresh() {
        val share = selectedShare ?: return
        browsePath(share, currentPath)
    }

    fun streamUrlFor(entry: SmbEntry): String? {
        val share = selectedShare ?: return null
        return client.streamUrl(share, entry.path)
    }

    private fun browsePath(share: SmbShareConfig, path: String) {
        if (!isEnabledProvider()) {
            errorMessage = "SMB Shares are disabled. Enable them in Settings → Developer Options."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = null
            client.list(share, path).onSuccess { list ->
                currentPath = path
                entries = list
            }.onFailure { err ->
                errorMessage = err.message ?: "Failed to connect to ${share.url}."
            }
            isLoading = false
        }
    }
}
