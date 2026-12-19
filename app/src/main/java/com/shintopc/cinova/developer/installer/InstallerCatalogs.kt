/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import java.util.Locale

data class CountryOption(val code: String, val name: String)
data class LanguageOption(val code: String, val name: String)
data class ContentCategoryOption(val id: String, val label: String, val aliases: Set<String>)

/**
 * Stable datasets for Profile Country, Language, Regional, Content Category, and Icon selection.
 */
object InstallerCatalogs {

    val PROFILE_ICONS = listOf(
        "shield" to "Shield",
        "india" to "India",
        "globe" to "Global",
        "movie" to "Cinema",
        "anime" to "Anime",
        "tune" to "Custom",
        "star" to "Featured",
    )

    val REGIONS = listOf(
        "South Asia",
        "India",
        "North America",
        "Europe",
        "East Asia",
        "Southeast Asia",
        "Middle East",
        "Latin America",
        "Global",
    )

    val CONTENT_CATEGORIES = listOf(
        ContentCategoryOption("movies", "Movies", setOf("movies", "movie", "film", "films")),
        ContentCategoryOption("tv_series", "TV Series", setOf("tv", "tv series", "tvseries", "series", "show", "shows")),
        ContentCategoryOption("anime", "Anime", setOf("anime")),
        ContentCategoryOption("anime_movies", "Anime Movies", setOf("anime movies", "animemovie", "anime movie", "ova")),
        ContentCategoryOption("documentaries", "Documentaries", setOf("documentary", "documentaries", "doc")),
        ContentCategoryOption("asian_drama", "Asian Drama", setOf("asian drama", "asiandrama", "kdrama", "cdrama", "drama")),
        ContentCategoryOption("cartoon", "Cartoon", setOf("cartoon", "cartoons", "animation")),
        ContentCategoryOption("live", "Live TV", setOf("live", "live tv", "iptv", "sports")),
        ContentCategoryOption("manga", "Manga", setOf("manga", "manhwa", "manhua", "comics")),
        ContentCategoryOption("short_drama", "Short Drama", setOf("short drama", "shortdrama")),
        ContentCategoryOption("audio", "Audio & Music", setOf("audio", "music", "audiobook", "podcast")),
        ContentCategoryOption("18_plus", "18+", setOf("18+", "18_plus", "eighteen_plus", "adult")),
        ContentCategoryOption("nsfw", "NSFW", setOf("nsfw", "xxx", "hentai", "erotic")),
        ContentCategoryOption("other", "Other", setOf("other", "others", "video", "general")),
    )

    val ADULT_CATEGORY_IDS = setOf("18_plus", "nsfw")

    val PINNED_LANGUAGE_CODES = listOf(
        "ml", "en", "ta", "hi", "te", "kn", "mr", "bn", "gu", "pa", "or", "ur",
        "ja", "ko", "zh", "es", "fr", "de", "pt", "ar", "id", "th", "vi", "ru", "it", "tr", "multi",
    )

    val ALL_COUNTRIES: List<CountryOption> by lazy {
        val list = Locale.getISOCountries().map { code ->
            val name = Locale("", code).getDisplayCountry(Locale.ENGLISH).ifBlank { code }
            CountryOption(code.uppercase(Locale.US), name)
        }.sortedBy { it.name.lowercase(Locale.US) }
        val india = list.firstOrNull { it.code == "IN" }
        val us = list.firstOrNull { it.code == "US" }
        val gb = list.firstOrNull { it.code == "GB" }
        val pinned = listOfNotNull(india, us, gb)
        val pinnedCodes = pinned.map { it.code }.toSet()
        pinned + list.filterNot { it.code in pinnedCodes }
    }

    val ALL_LANGUAGES: List<LanguageOption> by lazy {
        val iso = Locale.getISOLanguages().map { code ->
            val norm = SafetyClassifier.normalizeLanguage(code).ifBlank { code.lowercase(Locale.US) }
            val label = Locale(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { norm.uppercase(Locale.US) }
            LanguageOption(norm, label)
        }.distinctBy { it.code }
        val byCode = iso.associateBy { it.code }
        val pinned = PINNED_LANGUAGE_CODES.map { code ->
            val name = when (code) {
                "multi" -> "Multilingual"
                else -> byCode[code]?.name ?: SafetyClassifier.languageDisplayName(code).substringBefore(" (")
            }
            LanguageOption(code, name)
        }
        val pinnedSet = pinned.map { it.code }.toSet()
        pinned + iso.filterNot { it.code in pinnedSet }.sortedBy { it.name.lowercase(Locale.US) }
    }

    fun countryName(code: String): String {
        val upper = code.trim().uppercase(Locale.US)
        if (upper.isBlank()) return "Global"
        return ALL_COUNTRIES.firstOrNull { it.code == upper }?.name ?: upper
    }

    fun categoryLabel(idOrLabel: String): String {
        val lower = idOrLabel.trim().lowercase(Locale.US)
        return CONTENT_CATEGORIES.firstOrNull { it.id == lower || lower in it.aliases }?.label ?: idOrLabel
    }

    fun categoryId(idOrLabel: String): String {
        val lower = idOrLabel.trim().lowercase(Locale.US)
        return CONTENT_CATEGORIES.firstOrNull { it.id == lower || lower in it.aliases }?.id ?: lower
    }

    fun isAdultCategory(idOrLabel: String): Boolean = categoryId(idOrLabel) in ADULT_CATEGORY_IDS

    fun isAdultOnlyCategorySelection(selectedProfileCategories: Set<String>): Boolean =
        selectedProfileCategories.isNotEmpty() && selectedProfileCategories.all { isAdultCategory(it) }

    fun allows18PlusCategory(selectedProfileCategories: Set<String>): Boolean =
        selectedProfileCategories.any { categoryId(it) == "18_plus" }

    fun allowsNsfwCategory(selectedProfileCategories: Set<String>): Boolean =
        selectedProfileCategories.any { categoryId(it) == "nsfw" }

    fun matchesCategories(selectedProfileCategories: Set<String>, extensionCategories: List<String>): Boolean {
        if (selectedProfileCategories.isEmpty()) return true
        if (extensionCategories.isEmpty()) return false
        val extLower = extensionCategories.map { it.trim().lowercase(Locale.US) }.toSet()
        return selectedProfileCategories.any { sel ->
            val lower = sel.trim().lowercase(Locale.US)
            val option = CONTENT_CATEGORIES.firstOrNull { it.id == lower || lower in it.aliases }
            if (option != null) {
                extLower.any { it == option.id || it in option.aliases }
            } else {
                lower in extLower
            }
        }
    }

    /**
     * Matches an extension against profile categories, also honoring [SafetyClassification]
     * for 18+ and NSFW categories across ecosystems whose native category labels omit them
     * (e.g. Mangayomi, Aniyomi, Mihon, Script, Stremio).
     */
    fun matchesExtensionCategories(
        selectedProfileCategories: Set<String>,
        extensionCategories: List<String>,
        safetyClassification: SafetyClassification,
    ): Boolean {
        if (selectedProfileCategories.isEmpty()) return true
        if (safetyClassification == SafetyClassification.EIGHTEEN_PLUS && allows18PlusCategory(selectedProfileCategories)) {
            return true
        }
        if (safetyClassification == SafetyClassification.NSFW && allowsNsfwCategory(selectedProfileCategories)) {
            return true
        }
        return matchesCategories(selectedProfileCategories, extensionCategories)
    }
}
