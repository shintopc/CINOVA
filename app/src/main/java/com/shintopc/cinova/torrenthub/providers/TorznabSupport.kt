/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.providers

import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.model.TorznabConfig
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

object TorznabFunctions {
    const val SEARCH = "search"
    const val CAPS = "caps"
}

object TorznabUtils {
    fun normalizeApiUrl(url: String): String {
        val trimmed = url.trim().trimEnd('/')
        return if (trimmed.endsWith("/api", ignoreCase = true)) trimmed else "$trimmed/api"
    }
}

object TorznabCategoryMapper {
    fun getCatParamValue(category: TorrentCategory): String? = when (category) {
        TorrentCategory.All -> null
        TorrentCategory.Movies -> "2000"
        TorrentCategory.Series -> "5000"
        TorrentCategory.Anime -> "5070"
        TorrentCategory.Apps -> "4000"
        TorrentCategory.Books -> "7000"
        TorrentCategory.Games -> "1000"
        TorrentCategory.Music -> "3000"
        TorrentCategory.Porn -> "6000"
        TorrentCategory.Other -> "8000"
    }

    fun fromCategoryId(id: Int): TorrentCategory? = when (id) {
        in 1000..1999 -> TorrentCategory.Games
        in 2000..2999 -> TorrentCategory.Movies
        in 3000..3999 -> TorrentCategory.Music
        in 4000..4999 -> TorrentCategory.Apps
        5070 -> TorrentCategory.Anime
        in 5000..5999 -> TorrentCategory.Series
        in 6000..6999 -> TorrentCategory.Porn
        in 7000..7999 -> TorrentCategory.Books
        in 8000..8999 -> TorrentCategory.Other
        else -> null
    }
}

class TorznabResultsXmlParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    private companion object {
        private const val ITEM = "channel > item"
        private const val GUID = "guid"
        private const val TITLE = "title"
        private const val SIZE = "size"
        private const val PUB_DATE = "pubDate"
        private const val COMMENTS = "comments"
        private const val ENCLOSURE = "enclosure"
        private const val LINK = "link"

        private const val SIZE_ATTR = """torznab|attr[name="size"]"""
        private const val SEEDERS_ATTR = """torznab|attr[name="seeders"]"""
        private const val PEERS_ATTR = """torznab|attr[name="peers"]"""
        private const val INFO_HASH_ATTR = """torznab|attr[name="infohash"]"""
        private const val MAGNET_URI_ATTR = """torznab|attr[name="magneturl"]"""
        private const val CATEGORY_ATTR = """torznab|attr[name="category"]"""
    }

    suspend fun parse(xml: String): List<TorrentItem> = withContext(Dispatchers.Default) {
        Jsoup.parse(xml, "", Parser.xmlParser())
            .select(ITEM)
            .mapNotNull(::parseItem)
    }

    private fun parseItem(item: Element): TorrentItem? {
        val torrentName = item.selectFirst(TITLE)?.ownText()?.takeIf { it.isNotBlank() } ?: return null
        val guid = item.selectFirst(GUID)?.ownText()?.takeIf { it.isNotBlank() } ?: torrentName
        val magnetOrUrl = extractMagnetOrEnclosure(item) ?: return null

        val torrentId = TorrentUtils.createTorrentId(providerId, guid)
        val size = (item.selectFirst(SIZE)?.ownText() ?: item.selectFirst(SIZE_ATTR)?.attr("value"))
            ?.takeIf { it.isNotBlank() }
            ?.let(FileSizeUtils::formatBytes)
        val seeders = item.selectFirst(SEEDERS_ATTR)?.attr("value")?.toUIntOrNull()
        val peers = item.selectFirst(PEERS_ATTR)?.attr("value")?.toUIntOrNull()
        val uploadDate = item.selectFirst(PUB_DATE)?.ownText()?.let(TorrentDateParser::parseRFC1123)
        val category = item.select(CATEGORY_ATTR)
            .mapNotNull { it.attr("value").toIntOrNull()?.let(TorznabCategoryMapper::fromCategoryId) }
            .firstOrNull()
        val detailsPageUrl = item.selectFirst(COMMENTS)?.ownText()?.takeIf { it.isNotBlank() }
        val fileDownloadLink = item.selectFirst(ENCLOSURE)
            ?.takeIf { it.attr("type") == "application/x-bittorrent" }
            ?.attr("url")
            ?.takeIf { it.isNotBlank() }

        val magnetState = if (TorrentUtils.isValidMagnetUri(magnetOrUrl)) {
            MagnetUriState.Available(magnetOrUrl)
        } else {
            MagnetUriState.RequiresFetch(magnetOrUrl)
        }

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            providerId = providerId,
            providerName = providerName,
            magnetUri = magnetState,
            fileDownloadLink = fileDownloadLink,
            detailsPageUrl = detailsPageUrl,
        )
    }

    private fun extractMagnetOrEnclosure(item: Element): String? {
        val magnetAttr = item.selectFirst(MAGNET_URI_ATTR)?.attr("value")?.takeIf { it.isNotBlank() }
        if (magnetAttr != null) return magnetAttr

        val infoHash = item.selectFirst(INFO_HASH_ATTR)?.attr("value")?.takeIf { it.isNotBlank() }
        if (infoHash != null) return TorrentUtils.createMagnetUri(infoHash)

        val linkText = item.selectFirst(LINK)?.ownText()?.takeIf { it.startsWith("magnet:?xt=", ignoreCase = true) }
        if (linkText != null) return linkText

        return item.selectFirst(ENCLOSURE)?.attr("url")?.takeIf { it.isNotBlank() }
    }
}

class TorznabSearchProvider(
    private val config: TorznabConfig,
    private val httpClient: TorrentHubHttpClient,
) : SearchProvider {
    override val id = config.id
    override val name = config.name
    override val url = config.url
    override val supportedCategories = config.supportedCategories
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsXmlParser = TorznabResultsXmlParser(providerId = id, providerName = name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val apiUrl = TorznabUtils.normalizeApiUrl(config.url)
        val requestUrl = buildString {
            append(apiUrl)
            append("?apikey=${config.apiKey}")
            append("&extended=1")
            append("&t=${TorznabFunctions.SEARCH}")
            append("&q=$query")

            if (category != TorrentCategory.All && category in config.supportedCategories) {
                TorznabCategoryMapper.getCatParamValue(category)?.let { catId ->
                    append("&cat=$catId")
                }
            }
        }
        val responseXml = httpClient.getText(requestUrl)
        return resultsXmlParser.parse(responseXml)
    }
}
