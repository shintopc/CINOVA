package com.shintopc.cinova.backup

import com.shintopc.cinova.log.CoreLogger
import com.shintopc.cinova.log.NoopCoreLogger
import com.shintopc.cinova.storage.SafeJsonStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupPayload(
    val version: Int = DesktopBackupManager.CURRENT_VERSION,
    val createdAtMs: Long = System.currentTimeMillis(),
    val appName: String = "CINOVA",
    val settings: Map<String, String> = emptyMap(),
    val profilesJson: String? = null,
    val repositoriesJson: String? = null,
    val ecosystemStatesReadOnly: Map<String, Boolean> = emptyMap(),
)

data class BackupValidation(
    val valid: Boolean,
    val version: Int = 0,
    val createdAtMs: Long = 0L,
    val settingsCount: Int = 0,
    val hasProfiles: Boolean = false,
    val hasRepositories: Boolean = false,
    val error: String? = null,
)

data class RestoreSelection(
    val restoreSettings: Boolean = true,
    val restoreProfiles: Boolean = true,
    val restoreRepositories: Boolean = true,
)

data class RestoreResult(
    val success: Boolean,
    val appliedSettings: Map<String, String> = emptyMap(),
    val appliedProfilesJson: String? = null,
    val appliedRepositoriesJson: String? = null,
    val error: String? = null,
)

/**
 * Versioned, secret-stripping backup & restore manager backed by [SafeJsonStore].
 *
 * Security invariants:
 * - Strips sensitive keys (`api_key`, `password`, `token`, `cookie`, `authorization`, `secret`).
 * - Never includes downloaded media files.
 * - NEVER enables any ecosystem on restore (preserves default-deny policy strictly).
 * - Rejects corrupt JSON or incompatible future backup versions without touching user data.
 */
class DesktopBackupManager(
    logger: CoreLogger = NoopCoreLogger,
) {
    private val jsonStore = SafeJsonStore(logger)

    fun exportToFile(targetFile: File, payload: BackupPayload): Result<BackupValidation> = runCatching {
        val safeSettings = sanitizeMap(payload.settings)
        val root = JSONObject()
            .put("format", FORMAT_ID)
            .put("version", CURRENT_VERSION)
            .put("app", payload.appName)
            .put("createdAtMs", payload.createdAtMs)
            .put("settings", JSONObject(safeSettings))
            .put("profilesJson", payload.profilesJson ?: JSONObject.NULL)
            .put("repositoriesJson", payload.repositoriesJson ?: JSONObject.NULL)
            .put(
                "ecosystems",
                JSONObject().apply {
                    payload.ecosystemStatesReadOnly.forEach { (k, v) -> put(k, v) }
                },
            )
            .put("redactedSecrets", true)

        jsonStore.write(targetFile, root.toString(2))
        BackupValidation(
            valid = true,
            version = CURRENT_VERSION,
            createdAtMs = payload.createdAtMs,
            settingsCount = safeSettings.size,
            hasProfiles = !payload.profilesJson.isNullOrBlank(),
            hasRepositories = !payload.repositoriesJson.isNullOrBlank(),
        )
    }

    fun inspectFile(backupFile: File): BackupValidation {
        if (!backupFile.isFile) {
            return BackupValidation(valid = false, error = "Backup file not found.")
        }
        val root = jsonStore.read(backupFile) { JSONObject(it) }.value
            ?: return BackupValidation(valid = false, error = "Backup file is unreadable or corrupt JSON.")
        return validateJson(root)
    }

    fun restoreFromFile(
        backupFile: File,
        selection: RestoreSelection = RestoreSelection(),
    ): RestoreResult {
        if (!backupFile.isFile) {
            return RestoreResult(success = false, error = "Backup file not found.")
        }
        val root = jsonStore.read(backupFile) { JSONObject(it) }.value
            ?: return RestoreResult(success = false, error = "Backup file is unreadable or corrupt JSON.")
        val validation = validateJson(root)
        if (!validation.valid) {
            return RestoreResult(success = false, error = validation.error)
        }

        val settingsOut = if (selection.restoreSettings) {
            val sObj = root.optJSONObject("settings") ?: JSONObject()
            val raw = buildMap<String, String> {
                sObj.keys().forEach { k -> put(k, sObj.optString(k)) }
            }
            sanitizeMap(raw)
        } else {
            emptyMap()
        }

        val profilesOut = if (selection.restoreProfiles && !root.isNull("profilesJson")) {
            root.optString("profilesJson").takeIf { it.isNotBlank() }
        } else {
            null
        }

        val reposOut = if (selection.restoreRepositories && !root.isNull("repositoriesJson")) {
            root.optString("repositoriesJson").takeIf { it.isNotBlank() }
        } else {
            null
        }

        // Note: ecosystems are intentionally NEVER returned for auto-enabling (default-deny).
        return RestoreResult(
            success = true,
            appliedSettings = settingsOut,
            appliedProfilesJson = profilesOut,
            appliedRepositoriesJson = reposOut,
        )
    }

    private fun validateJson(root: JSONObject): BackupValidation {
        val format = root.optString("format")
        if (format != FORMAT_ID) {
            return BackupValidation(valid = false, error = "Unsupported backup format: '$format'.")
        }
        val version = root.optInt("version", 0)
        if (version <= 0 || version > CURRENT_VERSION) {
            return BackupValidation(
                valid = false,
                version = version,
                error = "Incompatible backup version $version (supported: 1..$CURRENT_VERSION).",
            )
        }
        val settingsCount = root.optJSONObject("settings")?.length() ?: 0
        val hasProfiles = !root.isNull("profilesJson") && root.optString("profilesJson").isNotBlank()
        val hasRepos = !root.isNull("repositoriesJson") && root.optString("repositoriesJson").isNotBlank()
        return BackupValidation(
            valid = true,
            version = version,
            createdAtMs = root.optLong("createdAtMs", 0L),
            settingsCount = settingsCount,
            hasProfiles = hasProfiles,
            hasRepositories = hasRepos,
        )
    }

    companion object {
        const val FORMAT_ID = "cinova-desktop-backup"
        const val CURRENT_VERSION = 1

        private val SENSITIVE_KEY_RX = Regex(
            """(api_?key|password|passwd|token|cookie|authorization|secret|pin_?hash|pin_?salt|eco_enabled_|dev_options_unlocked)""",
            RegexOption.IGNORE_CASE,
        )

        fun sanitizeMap(input: Map<String, String>): Map<String, String> =
            input.filterKeys { key -> !SENSITIVE_KEY_RX.containsMatchIn(key) }
    }
}
