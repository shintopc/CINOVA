/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.providers

import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Provider implementation for [LimeTorrents](https://www.limetorrents.lol).
 *
 * Extracts torrent results from the HTML search page.
 * This provider uses InfoHash, not Magnet URIs.
 */
class LimeTorrents(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    TorrentDetailsProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider {
    override val id = "limetorrents"
    override val name = "LimeTorrents"
    override val url = "https://limetorrents.fun"
    override val supportedCategories = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Unsafe
    override val enabledByDefault = false

    private val resultsPageParser = LimeTorrentsResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val categoryString = getCategorySearchString(category)
        val requestUrl = "$url/search/$categoryString/$query/date/1/"

        val responseHtml = networkClient.getText(url = requestUrl)
        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return LimeTorrentsDetailsPageParser.parse(responseHtml)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        if (category !in supportedCategories) return emptyList()

        val categoryString = getCategoryBrowseString(category)
        val requestUrl = "$url/browse-torrents/$categoryString/"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(
            html = responseHtml,
            pageUrl = requestUrl,
            searchCategory = category,
        )
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        if (category !in supportedCategories) return emptyList()

        val categoryString = getCategoryBrowseString(category)
        val requestUrl = "$url/cat_top/16/$categoryString/"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(
            html = responseHtml,
            pageUrl = requestUrl,
            searchCategory = category,
        )
    }

    /** Returns the category string used by it. */
    private fun getCategorySearchString(category: TorrentCategory): String = when (category) {
        TorrentCategory.All, TorrentCategory.Books, TorrentCategory.Porn -> "all"
        TorrentCategory.Anime -> "anime"
        TorrentCategory.Apps -> "applications"
        TorrentCategory.Games -> "games"
        TorrentCategory.Movies -> "movies"
        TorrentCategory.Music -> "music"
        TorrentCategory.Series -> "tv"
        TorrentCategory.Other -> "other"
    }

    private fun getCategoryBrowseString(category: TorrentCategory): String = when (category) {
        TorrentCategory.All -> throw IllegalStateException()
        TorrentCategory.Anime -> "Anime"
        TorrentCategory.Apps -> "Applications"
        TorrentCategory.Books -> "Other-E-books"
        TorrentCategory.Games -> "Games"
        TorrentCategory.Movies -> "Movies"
        TorrentCategory.Music -> "Music"
        TorrentCategory.Porn -> throw IllegalStateException()
        TorrentCategory.Series -> "TV-shows"
        TorrentCategory.Other -> "Other"
    }
}

private class LimeTorrentsResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(
        html: String,
        pageUrl: String,
        searchCategory: TorrentCategory? = null,
    ): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull { parseListItem(it, searchCategory) }
        }

    private fun parseListItem(listItem: Element, searchCategory: TorrentCategory? = null): TorrentItem? {
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.ownText() ?: return null
        val fileDownloadLink = listItem.selectFirst(FILE_DOWNLOAD_LINK)
            ?.attr("href")
            ?: return null
        // http://itorrents.net/torrent/7B6CAE55DB21441F06EA00A25C2A21E11752EEE2.torrent?title=...
        val infoHash = fileDownloadLink.removePrefix("http://itorrents.net/torrent/")
            .takeWhile { it != '.' }
            .lowercase()
        val torrentId = TorrentUtils.createTorrentId(providerId = providerId, sourceId = infoHash)
        val magnetUri = TorrentUtils.createMagnetUri(infoHash)
        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val (rawUploadDate, rawCategory) = listItem.selectFirst(UPLOAD_DATE_AND_CATEGORY)
            ?.ownText()
            ?.let(::parseDateAndCategory)
            ?: Pair(null, null)
        val uploadDate = rawUploadDate?.let(TorrentDateParser::tryParseRelative)
        val category = rawCategory?.let(::categoryFromRawString) ?: searchCategory
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href")

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            uploadDate = uploadDate,
            category = category,
            detailsPageUrl = detailsPageUrl,
            magnetUri = MagnetUriState.Available(magnetUri),
            fileDownloadLink = fileDownloadLink,
        )
    }

    private fun parseDateAndCategory(text: String): Pair<String?, String?> {
        // Pair<Date, TorrentCategory>
        if (!text.contains("- in")) return Pair(text.trim(), null)

        val (rawUploadDate, rawCategory) = text.split("-", limit = 2).map { it.trim() }
        return Pair(rawUploadDate, rawCategory.removePrefix("in ").removeSuffix("."))
    }

    private companion object {
        private const val LIST_ITEM = ".table2 > tbody > tr"
        private const val TORRENT_NAME = "td:nth-child(1) > div.tt-name > a:nth-child(2)"
        private const val SIZE = "td:nth-child(3)"
        private const val SEEDERS = "td.tdseed"
        private const val PEERS = "td.tdleech"
        private const val UPLOAD_DATE_AND_CATEGORY = "td:nth-child(2)"
        private const val FILE_DOWNLOAD_LINK = "td:nth-child(1) > div.tt-name > a:nth-child(1)"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private object LimeTorrentsDetailsPageParser {
    private const val INFO_HASH =
        "#content > div:nth-child(6) > div:nth-child(1) > div > table > tbody > tr:nth-child(1) > td:nth-child(2)"
    private const val NAME = "#content > h1"
    private const val SIZE =
        "#content > div:nth-child(6) > div:nth-child(1) > div > table > tbody > tr:nth-child(3) > td:nth-child(2)"
    private const val SEEDERS = "#content > span.greenish"
    private const val PEERS = "#content > span.reddish"
    private const val UPLOAD_DATE_AND_CATEGORY =
        "#content > div:nth-child(6) > div:nth-child(1) > div > table > tbody > tr:nth-child(2) > td:nth-child(2)"
    private const val MAGNET_URI = """a[href^="magnet:?"]"""
    private const val FILE_DOWNLOAD_LINK =
        "#content > div:nth-child(6) > div:nth-child(1) > div > div:nth-child(7) > div > a"

    suspend fun parse(html: String): TorrentDetails? = withContext(Dispatchers.Default) {
        val html = Jsoup.parse(html)

        val infoHash = html.selectFirst(INFO_HASH)?.ownText()?.lowercase()
            ?: return@withContext null
        val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
        val name = html.selectFirst(NAME)?.ownText() ?: return@withContext null
        val size = html.selectFirst(SIZE)?.ownText()
        val seeders = html.selectFirst(SEEDERS)
            ?.ownText()
            ?.removePrefix("Seeders : ")
            ?.trim()
            ?.toUIntOrNull()
        val peers = html.selectFirst(PEERS)
            ?.ownText()
            ?.removePrefix("Leechers : ")
            ?.trim()
            ?.toUIntOrNull()
        val (rawUploadDate, rawCategory) = html.selectFirst(UPLOAD_DATE_AND_CATEGORY)
            ?.text()
            ?.split("in", limit = 2)
            ?: listOf(null, null)
        val uploadDate = rawUploadDate?.trim()?.let(TorrentDateParser::tryParseRelative)
        val category = rawCategory?.removeSuffix(".")?.let(::categoryFromRawString)
        val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("href")

        TorrentDetails(
            infoHash = infoHash,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            magnetUri = magnetUri,
            fileDownloadLink = fileDownloadLink,
        )
    }
}

private fun categoryFromRawString(raw: String): TorrentCategory = when (raw) {
    "TV" -> TorrentCategory.Series
    "Movie" -> TorrentCategory.Movies
    "Music" -> TorrentCategory.Music
    "App" -> TorrentCategory.Apps
    "E-book" -> TorrentCategory.Books
    "Anime" -> TorrentCategory.Anime
    "Games" -> TorrentCategory.Games
    else -> TorrentCategory.Other
}