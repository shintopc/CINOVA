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
import com.shintopc.cinova.torrenthub.providers.MagnetUriProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class TheRarBg(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "therarbag"
    override val name = "TheRarBg"
    override val url = "https://therarbg.com"
    override val supportedCategories = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Porn,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Unsafe
    override val enabledByDefault = false

    private val resultsPageParser = TheRarBgResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/get-posts")
            append("/keywords:$query")

            if (category != TorrentCategory.All) {
                val category = categoryName(raw = category)
                append(":category:$category")
            }
        }
        val resultPageHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = resultPageHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return TheRarBgDetailsPageParser.parse(responseHtml)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/get-posts")
            append("/time:2D")

            if (category != TorrentCategory.All) {
                val categoryName = categoryName(category)
                append(":category:$categoryName")
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/get-posts")
            append("/time:2D:order:-se")

            if (category != TorrentCategory.All) {
                val categoryName = categoryName(category)
                append(":category:$categoryName")
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return TheRarBgDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }

    /** Returns the compatible category string. */
    private fun categoryName(raw: TorrentCategory): String = when (raw) {
        TorrentCategory.All -> ""
        TorrentCategory.Anime -> "Anime"
        TorrentCategory.Apps -> "Apps"
        TorrentCategory.Books -> "Books"
        TorrentCategory.Games -> "Games"
        TorrentCategory.Movies -> "Movies"
        TorrentCategory.Music -> "Music"
        TorrentCategory.Porn -> "XXX"
        TorrentCategory.Series -> "Tv"
        TorrentCategory.Other -> "Other"
    }
}

private class TheRarBgResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull(::parseListItem)
        }

    fun parseListItem(listItem: Element): TorrentItem? {
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)
            ?.attr("abs:href")
            ?: return null
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = detailsPageUrl,
        )
        val name = listItem.selectFirst(NAME)?.ownText() ?: return null
        val size = listItem.selectFirst(SIZE)?.attr("data-order")?.let(FileSizeUtils::formatBytes)
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.attr("data-order")
            ?.toLongOrNull()
            ?.let(TorrentDateParser::epochSecondToInstant)
        val category = listItem.selectFirst(CATEGORY)?.ownText()?.let(::categoryFromRawString)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            uploadDate = uploadDate,
            category = category,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            detailsPageUrl = detailsPageUrl,
        )
    }

    private companion object {
        private const val LIST_ITEM = "table > tbody > tr.list-entry"
        private const val NAME = "td.cellName > div > a"
        private const val SIZE = "td.sizeCell"
        private const val SEEDERS = "td:nth-child(7)"
        private const val PEERS = "td:nth-child(8)"
        private const val UPLOAD_DATE = "td:nth-child(4)"
        private const val CATEGORY = "td:nth-child(3) > a"
        private const val DETAILS_PAGE_URL = NAME
    }
}

private object TheRarBgDetailsPageParser {
    private const val NAME = "div.postContL > h4:has(+ div.table-responsive)"
    private const val MAGNET_URI = """a[href^="magnet:?"]"""

    suspend fun parse(html: String): TorrentDetails? = withContext(Dispatchers.Default) {
        val html = Jsoup.parse(html)

        val name = html.selectFirst(NAME)?.ownText() ?: return@withContext null
        val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
        val infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri)

        val detailRows = html.select("table.detailTable > tbody > tr")
            .mapNotNull { tr ->
                val label = tr.selectFirst("th")?.ownText() ?: return@mapNotNull null
                val value = tr.selectFirst("td") ?: return@mapNotNull null
                label to value
            }
            .toMap()
        val size = detailRows["Size:"]?.ownText()
        val seedersPeers = detailRows["Peers:"]?.ownText()?.trim()?.split(',')
        val seeders = seedersPeers?.firstOrNull()?.removePrefix("Seeders: ")?.toUIntOrNull()
        val peers = seedersPeers?.lastOrNull()
            ?.trim()
            ?.removePrefix("Leechers: ")
            ?.toUIntOrNull()
        val uploadDate = detailRows["Added:"]?.ownText()
            ?.let(::normalizeUploadDate)
            ?.let { TorrentDateParser.parse(date = it, format = "MMM d, yyyy, h:mm a") }
        val category = detailRows["TorrentCategory:"]?.text()?.let(::categoryFromRawString)
        val uploader = detailRows["Uploader:"]?.text()
        val description = detailRows["Description:"]?.wholeText()

        TorrentDetails(
            infoHash = infoHash,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            uploader = uploader,
            magnetUri = magnetUri,
            description = description,
        )
    }

    private fun normalizeUploadDate(date: String): String =
        date
            .replace("a.m.", "AM")
            .replace("p.m.", "PM")
            .split(' ', limit = 5)
            .let { (month, day, year, time, amPm) ->
                val fixedTime = if (time.contains(':')) time else "$time:00"
                val fixedMonth = month
                    .replace("Jan.", "Jan")
                    .replace("Feb.", "Feb")
                    .replace("March", "Mar")
                    .replace("April", "Apr")
                    .replace("May", "May")
                    .replace("June", "Jun")
                    .replace("July", "Jul")
                    .replace("Aug.", "Aug")
                    .replace("Sept.", "Sep")
                    .replace("Oct.", "Oct")
                    .replace("Nov.", "Nov")
                    .replace("Dec.", "Dec")
                "$fixedMonth $day $year $fixedTime $amPm"
            }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}

/** Returns the [TorrentCategory] that matches the string extracted from page. */
private fun categoryFromRawString(raw: String): TorrentCategory = when (raw) {
    "Anime" -> TorrentCategory.Anime
    "Apps" -> TorrentCategory.Apps
    "Books" -> TorrentCategory.Books
    "Games" -> TorrentCategory.Games
    "Movies" -> TorrentCategory.Movies
    "Music" -> TorrentCategory.Music
    "XXX" -> TorrentCategory.Porn
    "Tv" -> TorrentCategory.Series
    "Other" -> TorrentCategory.Other
    else -> TorrentCategory.Other
}