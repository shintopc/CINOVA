/*
 * Yumeiro — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.online

import com.lagradost.cloudstream3.TvType
import com.shintopc.cinova.profiles.Profiles

/** Tells 18+ extensions and titles apart, so their activity can be kept private. */
object AdultContent {
    const val STURDYFISHSTICK_REPO = "https://raw.githubusercontent.com/techmind09/sturdyfishstick/main/repo.json"

    private val adultKeywordRegex = Regex(
        "(?i)(?:\\b(?:nsfw|porn|xxx|hentai|jav|erotic|xvideos|pornhub|xnxx|xhamster|brazzers|onlyfans|nhentai|hanime|rule34|uncensored|adult\\s*only)\\b|18\\+)",
    )

    fun hasAdultKeyword(text: String?): Boolean = !text.isNullOrBlank() && adultKeywordRegex.containsMatchIn(text)

    fun isAdultType(type: String?): Boolean = type != null && (type.equals("NSFW", true) || type == "18+")

    fun isAdultText(title: String?, subtitle: String? = null, type: String? = null): Boolean =
        isAdultType(type) || hasAdultKeyword(title) || hasAdultKeyword(subtitle)

    /**
     * An extension that only serves 18+ content (CloudStream marks these with TvType.NSFW,
     * or has an adult keyword in its name).
     * FREEZE-1: answered from [loadedAdultApis] (one pass per extension change). It used to rebuild the whole
     * provider list per call, and screens call it once per provider while composing, so Home spun the main
     * thread for minutes with many extensions (2.0.0 freeze report, Input dispatching timed out).
     */
    fun isAdultApi(api: String): Boolean = loadedAdultApis()[api] == true || hasAdultKeyword(api)

    /**
     * NB11-OB1 (ADR-035): should a title CloudStream marks NSFW be dropped? 18+ off drops it everywhere; 18+ on but
     * private drops it from feed rows (home rows, paging, recommendations) of mixed extensions, while search and
     * opening the title stay available, the same rule as hideInFeeds() for whole 18+ extensions.
     */
    fun dropNsfw(nsfw: Boolean, feed: Boolean, adultOn: Boolean, private: Boolean): Boolean =
        nsfw && (!adultOn || (feed && private))

    fun allowProvider(
        api: String,
        adultOn: Boolean,
        adultPrivate: Boolean,
        forFeed: Boolean = true,
        mode: Profiles.ContentMode = Profiles.currentContentMode(),
    ): Boolean = when (mode) {
        Profiles.ContentMode.STRICT_BLOCK -> !isAdultApi(api)
        Profiles.ContentMode.NSFW_ONLY -> isAdultApi(api)
        Profiles.ContentMode.STANDARD -> if (forFeed) !((!adultOn || adultPrivate) && isAdultApi(api)) else adultOn || !isAdultApi(api)
    }

    fun allowItem(
        api: String,
        title: String?,
        type: String?,
        feed: Boolean,
        adultOn: Boolean,
        adultPrivate: Boolean,
        mode: Profiles.ContentMode = Profiles.currentContentMode(),
    ): Boolean = when (mode) {
        Profiles.ContentMode.STRICT_BLOCK -> !isAdultApi(api) && !isAdultText(title, type = type)
        Profiles.ContentMode.NSFW_ONLY -> isAdultApi(api) || isAdultText(title, type = type)
        Profiles.ContentMode.STANDARD -> !dropNsfw(isAdultType(type), feed, adultOn, adultPrivate)
    }

    fun effectiveAdultForMarket(
        adultOn: Boolean,
        mode: Profiles.ContentMode = Profiles.currentContentMode(),
    ): Boolean = mode == Profiles.ContentMode.NSFW_ONLY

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

    fun isAdult(api: String, type: String?): Boolean = isAdultType(type) || isAdultApi(api)

    /**
     * NBUG-11 (ADR-023): every loaded extension → is it 18+-only. One pass over the loaded list, so a
     * screen does not rebuild the provider list once per title. Missing name = not loaded.
     */
    fun loadedAdultApis(): Map<String, Boolean> = memo.get(ExtensionManager.providerStamp()) {
        runCatching {
            val extensionOf = ExtensionManager.extensionLookup()
            ExtensionManager.providers().associate { p ->
                val types = p.supportedTypes
                val ext = extensionOf(p)
                p.name to ((types.isNotEmpty() && types.all { it == TvType.NSFW }) ||
                    ext?.let { e -> e.tvTypes.any { it.equals("NSFW", true) } || hasAdultKeyword(e.name) } == true ||
                    hasAdultKeyword(p.name))
            }
        }.getOrDefault(emptyMap())
    }

    private val memo = StampMemo<Map<String, Boolean>>()

    /**
     * NBUG-11 (ADR-023): what is known about an online title without a stored 18+ mark: its extension
     * if loaded ([loaded]), else Continue watching's mark for the same title; null = unknown.
     */
    fun knownAdult(api: String?, url: String?, loaded: Map<String, Boolean>): Boolean? {
        if (api.isNullOrBlank()) return null
        loaded[api]?.let { return it }
        return if (OnlineHistory.entries.value.any { it.api == api && it.url == url && OnlineHistory.isAdult(it) }) true else null
    }

    /**
     * NBUG-11 (ADR-023): true if a counted online play must stay out of feeds while 18+ is hidden.
     * Stored mark first (an extension now known as 18+-only still wins); unknown stays out (fail closed).
     */
    fun hidePlay(adult: Boolean?, api: String?, url: String?, loaded: Map<String, Boolean>): Boolean {
        if (adult == true) return true
        if (!api.isNullOrBlank() && loaded[api] == true) return true
        if (adult == false) return false
        return knownAdult(api, url, loaded) ?: true
    }

    /** True when 18+ items must stay out of feeds (Strict block, or 18+ off / private in Standard). */
    fun hideInFeeds(): Boolean = when (Profiles.currentContentMode()) {
        Profiles.ContentMode.STRICT_BLOCK -> true
        Profiles.ContentMode.NSFW_ONLY -> false
        Profiles.ContentMode.STANDARD -> !OnlineSettings.adult.value || OnlineSettings.adultPrivate.value
    }
}
