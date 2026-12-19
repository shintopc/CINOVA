package com.shintopc.cinova.sources.repository

import com.shintopc.cinova.sources.model.CinovaEcosystem

enum class InstallerPreset(
    val label: String,
    val languages: Set<String> = emptySet(),
    val categories: Set<String> = emptySet(),
) {
    INDIA("India", languages = setOf("malayalam", "hindi", "tamil", "telugu", "kannada")),
    INTERNATIONAL("International", languages = setOf("english", "multi")),
    MALAYALAM("Malayalam", languages = setOf("malayalam")),
    ENGLISH("English", languages = setOf("english")),
    TAMIL("Tamil", languages = setOf("tamil")),
    MOVIES("Movies", categories = setOf("movies", "movie")),
    SERIES("Series", categories = setOf("series", "tv")),
    ANIME("Anime", categories = setOf("anime")),
}

enum class CandidateCompatibility {
    COMPATIBLE,
    ALREADY_INSTALLED,
    UNSUPPORTED_BINARY,
    REVIEW_REQUIRED,
}

data class InstallerCandidate(
    val key: String,
    val name: String,
    val repoUrl: String,
    val ecosystem: CinovaEcosystem?,
    val fileExtension: String = "js",
    val version: String = "1.0.0",
    val language: String = "",
    val categories: Set<String> = emptySet(),
    val sha256: String? = null,
)

data class SmartInstallPlan(
    val preset: InstallerPreset,
    val compatible: List<InstallerCandidate>,
    val alreadyInstalled: List<InstallerCandidate>,
    val unsupported: List<InstallerCandidate>,
    val reviewRequired: List<InstallerCandidate>,
)

data class SmartInstallItemResult(
    val key: String,
    val name: String,
    val installed: Boolean,
    val enabledByDefault: Boolean = false,
    val error: String? = null,
)

/**
 * Guided, Windows-safe Smart Installer planner.
 *
 * Rules:
 * - Android DEX binaries (`.cs3`, `.hiki`, `.apk`) are always classified as `UNSUPPORTED_BINARY`.
 * - Unknown ecosystems are classified as `REVIEW_REQUIRED`.
 * - Mangayomi is excluded.
 * - Every newly installed extension ALWAYS remains `enabledByDefault = false` until explicitly
 *   enabled through Developer Options (Milestone 2.9.1 default-deny policy).
 */
object SmartInstallerCore {
    private val SUPPORTED_ECOSYSTEMS = setOf(
        CinovaEcosystem.NUVIO,
        CinovaEcosystem.VEGA,
        CinovaEcosystem.ZANGETSU,
        CinovaEcosystem.SKYSTREAM,
        CinovaEcosystem.STREMIO,
    )
    private val UNSUPPORTED_EXTS = setOf("cs3", "hiki", "apk", "dex")

    fun matchesPreset(candidate: InstallerCandidate, preset: InstallerPreset): Boolean {
        val langMatch = preset.languages.isEmpty() ||
            candidate.language.lowercase() in preset.languages
        val catMatch = preset.categories.isEmpty() ||
            candidate.categories.any { it.lowercase() in preset.categories }
        return langMatch && catMatch
    }

    fun classify(
        candidate: InstallerCandidate,
        existingInstalledKeys: Set<String>,
    ): CandidateCompatibility {
        if (candidate.key in existingInstalledKeys) return CandidateCompatibility.ALREADY_INSTALLED
        val ext = candidate.fileExtension.trim().lowercase().removePrefix(".")
        if (ext in UNSUPPORTED_EXTS) return CandidateCompatibility.UNSUPPORTED_BINARY
        val eco = candidate.ecosystem ?: return CandidateCompatibility.REVIEW_REQUIRED
        if (eco == CinovaEcosystem.CLOUDSTREAM || eco == CinovaEcosystem.HIKARI) {
            return CandidateCompatibility.UNSUPPORTED_BINARY
        }
        return if (eco in SUPPORTED_ECOSYSTEMS) CandidateCompatibility.COMPATIBLE else CandidateCompatibility.REVIEW_REQUIRED
    }

    fun planInstall(
        preset: InstallerPreset,
        candidates: List<InstallerCandidate>,
        existingInstalledKeys: Set<String>,
    ): SmartInstallPlan {
        val filtered = candidates.filter { matchesPreset(it, preset) }
        val compatible = mutableListOf<InstallerCandidate>()
        val alreadyInstalled = mutableListOf<InstallerCandidate>()
        val unsupported = mutableListOf<InstallerCandidate>()
        val reviewRequired = mutableListOf<InstallerCandidate>()

        for (c in filtered) {
            when (classify(c, existingInstalledKeys)) {
                CandidateCompatibility.COMPATIBLE -> compatible += c
                CandidateCompatibility.ALREADY_INSTALLED -> alreadyInstalled += c
                CandidateCompatibility.UNSUPPORTED_BINARY -> unsupported += c
                CandidateCompatibility.REVIEW_REQUIRED -> reviewRequired += c
            }
        }
        return SmartInstallPlan(
            preset = preset,
            compatible = compatible,
            alreadyInstalled = alreadyInstalled,
            unsupported = unsupported,
            reviewRequired = reviewRequired,
        )
    }

    suspend fun installSelected(
        selected: List<InstallerCandidate>,
        existingInstalledKeys: Set<String>,
        installer: suspend (InstallerCandidate) -> Result<Unit>,
    ): List<SmartInstallItemResult> = selected.map { candidate ->
        when (classify(candidate, existingInstalledKeys)) {
            CandidateCompatibility.ALREADY_INSTALLED -> SmartInstallItemResult(
                key = candidate.key,
                name = candidate.name,
                installed = false,
                enabledByDefault = false,
                error = "Already installed",
            )
            CandidateCompatibility.UNSUPPORTED_BINARY -> SmartInstallItemResult(
                key = candidate.key,
                name = candidate.name,
                installed = false,
                enabledByDefault = false,
                error = "Unsupported Android binary on Windows JDK 21",
            )
            CandidateCompatibility.REVIEW_REQUIRED -> SmartInstallItemResult(
                key = candidate.key,
                name = candidate.name,
                installed = false,
                enabledByDefault = false,
                error = "Review required before installing unknown extension",
            )
            CandidateCompatibility.COMPATIBLE -> installer(candidate).fold(
                onSuccess = {
                    SmartInstallItemResult(
                        key = candidate.key,
                        name = candidate.name,
                        installed = true,
                        enabledByDefault = false, // Strictly enforced default-deny
                    )
                },
                onFailure = { err ->
                    SmartInstallItemResult(
                        key = candidate.key,
                        name = candidate.name,
                        installed = false,
                        enabledByDefault = false,
                        error = err.message ?: "Installation failed",
                    )
                },
            )
        }
    }
}
