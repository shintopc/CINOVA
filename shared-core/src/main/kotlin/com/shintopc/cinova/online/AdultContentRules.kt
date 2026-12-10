package com.shintopc.cinova.online

/**
 * Platform-independent 18+ / NSFW keyword, type, and repository classification rules.
 */
object AdultContentRules {
    const val STURDYFISHSTICK_REPO = "https://raw.githubusercontent.com/techmind09/sturdyfishstick/main/repo.json"

    private val adultKeywordRegex = Regex(
        "(?i)(?:\\b(?:nsfw|porn|xxx|hentai|jav|erotic|xvideos|pornhub|xnxx|xhamster|brazzers|onlyfans|nhentai|hanime|rule34|uncensored|adult\\s*only)\\b|18\\+)",
    )

    fun hasAdultKeyword(text: String?): Boolean = !text.isNullOrBlank() && adultKeywordRegex.containsMatchIn(text)

    fun isAdultType(type: String?): Boolean = type != null && (type.equals("NSFW", true) || type == "18+")

    fun isAdultText(title: String?, subtitle: String? = null, type: String? = null): Boolean =
        isAdultType(type) || hasAdultKeyword(title) || hasAdultKeyword(subtitle)

    fun dropNsfw(nsfw: Boolean, feed: Boolean, adultOn: Boolean, private: Boolean): Boolean =
        nsfw && (!adultOn || (feed && private))

    fun isNsfwRepo(
        url: String,
        name: String? = null,
        description: String? = null,
        adultOnly: Boolean = false,
    ): Boolean =
        adultOnly ||
            url.equals(STURDYFISHSTICK_REPO, ignoreCase = true) ||
            hasAdultKeyword(name) ||
            hasAdultKeyword(description) ||
            hasAdultKeyword(url)
}
