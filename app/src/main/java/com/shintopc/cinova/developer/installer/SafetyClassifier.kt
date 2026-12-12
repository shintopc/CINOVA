/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.sources.directory.TrustClassification

/**
 * Unified safety classification and language normalization layer.
 *
 * Combines native ecosystem NSFW flags, repository adult-only metadata, extension
 * categories/types, descriptions, tags, and [AdultContent] keyword detection.
 * Keyword detection alone never guarantees [SafetyClassification.SAFE].
 */
object SafetyClassifier {

    private val languageAliases = mapOf(
        "malayalam" to "ml", "ml-in" to "ml",
        "english" to "en", "en-us" to "en", "en-gb" to "en", "en-in" to "en",
        "hindi" to "hi", "hi-in" to "hi",
        "tamil" to "ta", "ta-in" to "ta",
        "telugu" to "te", "te-in" to "te",
        "kannada" to "kn", "kn-in" to "kn",
        "marathi" to "mr",
        "bengali" to "bn", "bangla" to "bn",
        "gujarati" to "gu",
        "punjabi" to "pa",
        "odia" to "or", "oriya" to "or",
        "urdu" to "ur",
        "japanese" to "ja", "jp" to "ja",
        "korean" to "ko", "kr" to "ko",
        "spanish" to "es",
        "french" to "fr",
        "german" to "de",
        "portuguese" to "pt", "pt-br" to "pt",
        "chinese" to "zh", "zh-cn" to "zh", "zh-tw" to "zh",
        "arabic" to "ar",
        "indonesian" to "id",
        "thai" to "th",
        "vietnamese" to "vi",
        "russian" to "ru",
        "italian" to "it",
        "turkish" to "tr",
        "all" to "multi", "multisub" to "multi", "multilingual" to "multi",
    )

    val INDIAN_PRIORITY_LANGUAGES = setOf("ml", "en", "ta", "hi")
    val INDIAN_REGIONAL_LANGUAGES = setOf("ml", "ta", "hi", "te", "kn", "mr", "bn", "gu", "pa", "or", "ur")

    private val age18PlusRegex = Regex(
        """(?i)(?:\b18\+\b|18\s*\+|adult[\s_-]*only|age[\s_-]*restricted|mature[\s_-]*only)""",
    )

    private val nsfwTagSet = setOf("nsfw", "hentai", "porn", "xxx", "erotic", "ecchi-18", "jav")

    fun normalizeLanguage(raw: String?): String {
        val cleaned = raw?.trim()?.lowercase().orEmpty()
        if (cleaned.isBlank() || cleaned == "unknown" || cleaned == "none" || cleaned == "null") return ""
        return languageAliases[cleaned] ?: cleaned.substringBefore('_').let { languageAliases[it] ?: it }
    }

    fun languageDisplayName(code: String): String = when (normalizeLanguage(code)) {
        "" -> "Unknown"
        "ml" -> "Malayalam (ML)"
        "en" -> "English (EN)"
        "ta" -> "Tamil (TA)"
        "hi" -> "Hindi (HI)"
        "te" -> "Telugu (TE)"
        "kn" -> "Kannada (KN)"
        "mr" -> "Marathi (MR)"
        "bn" -> "Bengali (BN)"
        "ja" -> "Japanese (JA)"
        "ko" -> "Korean (KO)"
        "es" -> "Spanish (ES)"
        "multi" -> "Multilingual"
        else -> code.uppercase()
    }

    fun isIndianRegional(langCode: String?, tags: List<String> = emptyList(), name: String = "", description: String? = null): Boolean {
        val norm = normalizeLanguage(langCode)
        if (norm in INDIAN_REGIONAL_LANGUAGES) return true
        val combined = (tags + listOfNotNull(name, description)).joinToString(" ").lowercase()
        return listOf("india", "indian", "malayalam", "tamil", "hindi", "telugu", "kannada", "kerala", "bollywood", "kollywood", "mollywood", "tollywood")
            .any { it in combined }
    }

    data class ClassificationInput(
        val name: String,
        val description: String? = null,
        val nativeNsfw: Boolean? = null,
        val contentWarningLevel: Int? = null,
        val tvTypesOrTypes: List<String> = emptyList(),
        val categories: List<String> = emptyList(),
        val tags: List<String> = emptyList(),
        val repoName: String = "",
        val repoUrl: String = "",
        val repoDescription: String = "",
        val repoAdultOnly: Boolean = false,
        val trust: TrustClassification = TrustClassification.COMMUNITY,
        val explicitSafeFlag: Boolean? = null,
    )

    fun classify(input: ClassificationInput): SafetyResult {
        val normalizedTypes = input.tvTypesOrTypes.map { it.trim().lowercase() }
        val normalizedTags = input.tags.map { it.trim().lowercase() }
        val normalizedCats = input.categories.map { it.trim().lowercase() }

        val hasNativeNsfw = input.nativeNsfw == true ||
            (input.contentWarningLevel != null && input.contentWarningLevel >= 2) ||
            normalizedTypes.any { it == "nsfw" } ||
            normalizedTags.any { it in nsfwTagSet }

        val has18PlusType = normalizedTypes.any { it == "18+" } ||
            normalizedCats.any { it == "18+" } ||
            (input.contentWarningLevel == 1)

        val textBlob = listOfNotNull(
            input.name,
            input.description,
            input.repoName,
            input.repoDescription,
        ).joinToString(" ")

        val hasAdultKeyword = AdultContent.hasAdultKeyword(input.name) ||
            AdultContent.hasAdultKeyword(input.description) ||
            AdultContent.isNsfwRepo(input.repoUrl, input.repoName, input.repoDescription, input.repoAdultOnly)

        val has18PlusText = age18PlusRegex.containsMatchIn(textBlob) || input.repoAdultOnly

        val hasConflictingExplicitSafe = input.explicitSafeFlag == true &&
            (hasNativeNsfw || has18PlusType || hasAdultKeyword || input.repoAdultOnly)

        // Most restrictive classification wins when adult/NSFW signals are present.
        if (hasNativeNsfw) {
            return SafetyResult(
                classification = SafetyClassification.NSFW,
                reason = if (hasConflictingExplicitSafe) {
                    "Conflicting metadata: marked safe in one field, but native NSFW metadata is present."
                } else {
                    "Native ecosystem metadata marks this extension as NSFW."
                },
                conflictingMetadata = hasConflictingExplicitSafe,
            )
        }

        if (hasAdultKeyword && !has18PlusText) {
            return SafetyResult(
                classification = SafetyClassification.NSFW,
                reason = "Adult/NSFW keyword detected in extension or repository metadata.",
                conflictingMetadata = input.nativeNsfw == false || hasConflictingExplicitSafe,
            )
        }

        if (has18PlusType || has18PlusText || input.repoAdultOnly) {
            return SafetyResult(
                classification = SafetyClassification.EIGHTEEN_PLUS,
                reason = when {
                    input.repoAdultOnly -> "Repository is marked adult-only (18+)."
                    has18PlusType -> "Extension metadata marks this as 18+ / age-restricted content."
                    else -> "Description or metadata indicates 18+ / age-restricted content."
                },
                conflictingMetadata = input.nativeNsfw == false || hasConflictingExplicitSafe,
            )
        }

        // Insufficient or unverified metadata must never be silently treated as SAFE.
        val hasStructuredTypes = normalizedTypes.isNotEmpty() || normalizedCats.isNotEmpty()
        val hasDescriptiveContext = !input.description.isNullOrBlank() || input.repoDescription.isNotBlank()
        val hasTrustSignal = input.trust == TrustClassification.OFFICIAL ||
            input.trust == TrustClassification.COMMUNITY

        if (input.trust == TrustClassification.UNVERIFIED || input.trust == TrustClassification.UNAVAILABLE) {
            return SafetyResult(
                classification = SafetyClassification.UNKNOWN,
                reason = "Repository trust is ${input.trust.label.lowercase()}; manual review required.",
            )
        }

        if (input.nativeNsfw == false && (hasStructuredTypes || hasTrustSignal)) {
            return SafetyResult(
                classification = SafetyClassification.SAFE,
                reason = "Native metadata marks non-NSFW with verified ${if (hasStructuredTypes) "category/type" else "repository"} metadata and no adult indicators.",
            )
        }

        if (hasStructuredTypes && hasTrustSignal && (hasDescriptiveContext || input.explicitSafeFlag == true)) {
            return SafetyResult(
                classification = SafetyClassification.SAFE,
                reason = "Supported by repository trust (${input.trust.label}) and declared content categories without adult indicators.",
            )
        }

        return SafetyResult(
            classification = SafetyClassification.UNKNOWN,
            reason = when {
                input.nativeNsfw == null && !hasStructuredTypes ->
                    "Missing native safety flag and content categories; manual review required."
                !hasDescriptiveContext ->
                    "Insufficient extension description and safety metadata; manual review required."
                else ->
                    "Unverified safety metadata; manual review required."
            },
        )
    }

    fun isAllowedByPolicy(
        classification: SafetyClassification,
        policy: SafetyPolicy,
        manuallyApprovedUnknown: Boolean = false,
    ): Boolean = when (classification) {
        SafetyClassification.SAFE -> true
        SafetyClassification.EIGHTEEN_PLUS -> policy == SafetyPolicy.ALLOW_18_PLUS || policy == SafetyPolicy.ALLOW_ALL_WITH_REVIEW
        SafetyClassification.NSFW -> policy == SafetyPolicy.ALLOW_ALL_WITH_REVIEW
        SafetyClassification.UNKNOWN -> manuallyApprovedUnknown
    }
}
