package com.shintopc.cinova.desktop.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.orchestration.CinovaSourceOrchestrator
import com.shintopc.cinova.storage.KeyValueStoreProvider

enum class EcosystemId(
    val displayName: String,
    val description: String,
    val cinovaEcosystem: CinovaEcosystem? = null,
) {
    NUVIO("Nuvio", "JavaScript scraper plugins (streams & subtitles)", CinovaEcosystem.NUVIO),
    VEGA("Vega", "CommonJS JavaScript provider modules (catalog, search & streams)", CinovaEcosystem.VEGA),
    ZANGETSU("Zangetsu", "JavaScript provider plugins (catalog, search & streams)", CinovaEcosystem.ZANGETSU),
    SKYSTREAM("SkyStream", ".sky JavaScript plugin archives (search & streams)", CinovaEcosystem.SKYSTREAM),
    STREMIO("Stremio Add-ons", "HTTP addon catalogs, search & streams", CinovaEcosystem.STREMIO),
    TORRENT("Torrent Providers", "YTS, TorrentsCSV, Nyaa, TPB, AnimeTosho, SubsPlease, InternetArchive, Knaben", CinovaEcosystem.TORRENT),
    IPTV("IPTV / Live TV", "M3U playlists & live TV channels", CinovaEcosystem.IPTV),
    JELLYFIN("Jellyfin", "Self-hosted Jellyfin media servers", CinovaEcosystem.JELLYFIN),
    EMBY("Emby", "Self-hosted Emby media servers", CinovaEcosystem.EMBY),
    PLEX("Plex", "Self-hosted Plex media servers", CinovaEcosystem.PLEX),
    SMB("SMB Shares", "Windows / LAN SMB network shares", CinovaEcosystem.SMB),
    WEBDAV("WebDAV", "WebDAV HTTP file servers", CinovaEcosystem.WEBDAV),
}

/**
 * Simple, default-DENY Developer Options unlock & global Ecosystem Access Control.
 *
 * Every external content ecosystem starts DISABLED until explicitly enabled by the user inside
 * Developer Options (unlocked by clicking the version text 7 times in Settings → About CINOVA,
 * matching Android's `DeveloperMode.REQUIRED_VERSION_TAPS`).
 * Missing, corrupt, or unknown persisted values always resolve to DISABLED.
 */
@Stable
class EcosystemAccessController(
    private val prefsProvider: () -> KeyValueStoreProvider? = {
        if (DesktopStorage.isInitialized()) DesktopStorage.prefs else null
    },
    private val onEcosystemChanged: ((EcosystemId, Boolean) -> Unit)? = null,
) {
    companion object {
        const val STORE_NAME = "ecosystem_access"
        const val REQUIRED_VERSION_TAPS = 7
        const val TAP_WINDOW_MS = 2_500L
        private const val KEY_DEV_UNLOCKED = "dev_options_unlocked"
        private const val KEY_ECO_PREFIX = "eco_enabled_"
    }

    var developerOptionsUnlocked by mutableStateOf(false)
        private set

    var unlockMessage by mutableStateOf<String?>(null)
        private set

    private val enabledMap = mutableStateMapOf<EcosystemId, Boolean>()
    private var versionTaps = 0
    private var lastTapMs = 0L

    init {
        EcosystemId.entries.forEach { enabledMap[it] = false }
    }

    fun load() {
        val store = prefsProvider()?.store(STORE_NAME)
        developerOptionsUnlocked = store?.getString(KEY_DEV_UNLOCKED)?.toBooleanStrictOrNull() ?: false
        EcosystemId.entries.forEach { id ->
            val raw = store?.getString("$KEY_ECO_PREFIX${id.name}")
            // Default-DENY: missing, corrupt, or unknown values always evaluate to false.
            enabledMap[id] = raw?.toBooleanStrictOrNull() == true
        }
    }

    fun isEnabled(id: EcosystemId): Boolean = enabledMap[id] == true

    fun isCinovaEcosystemEnabled(eco: CinovaEcosystem): Boolean {
        val match = EcosystemId.entries.firstOrNull { it.cinovaEcosystem == eco } ?: return false
        return isEnabled(match)
    }

    fun setEnabled(id: EcosystemId, enabled: Boolean) {
        val previous = enabledMap[id] == true
        enabledMap[id] = enabled
        prefsProvider()?.store(STORE_NAME)?.putString("$KEY_ECO_PREFIX${id.name}", enabled.toString())
        if (previous != enabled) {
            onEcosystemChanged?.invoke(id, enabled)
        }
    }

    fun applyAllToOrchestrator(orchestrator: CinovaSourceOrchestrator) {
        // Apply strict default-DENY to every ecosystem in the orchestrator.
        CinovaEcosystem.entries.forEach { eco ->
            orchestrator.setEcosystemEnabled(eco, isCinovaEcosystemEnabled(eco))
        }
    }

    fun registerVersionTap(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (developerOptionsUnlocked) {
            unlockMessage = "Developer Options is already enabled."
            return true
        }
        versionTaps = if (nowMs - lastTapMs <= TAP_WINDOW_MS) versionTaps + 1 else 1
        lastTapMs = nowMs
        if (versionTaps >= REQUIRED_VERSION_TAPS) {
            versionTaps = 0
            developerOptionsUnlocked = true
            prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEV_UNLOCKED, "true")
            unlockMessage = "Developer Options enabled."
            return true
        }
        val remaining = REQUIRED_VERSION_TAPS - versionTaps
        unlockMessage = if (remaining <= 4) "$remaining more click${if (remaining == 1) "" else "s"} to enable Developer Options." else null
        return false
    }

    fun disableDeveloperOptions() {
        developerOptionsUnlocked = false
        versionTaps = 0
        unlockMessage = "Developer Options disabled."
        prefsProvider()?.store(STORE_NAME)?.putString(KEY_DEV_UNLOCKED, "false")
    }

    fun enabledCount(): Int = EcosystemId.entries.count { isEnabled(it) }
    fun disabledCount(): Int = EcosystemId.entries.count { !isEnabled(it) }
}
