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
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class BTDigg(private val networkClient: TorrentHubHttpClient) : SearchProvider, TorrentDetailsProvider {
    override val id = "btdigg"
    override val name = "BTDigg"
    override val url = "https://btdig.com"
    override val supportedCategories = setOf(TorrentCategory.Other)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsPageParser = BTDiggResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "https://btdig.com/search?q=$query"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return BTDiggDetailsPageParser.parse(responseHtml)
    }
}

private class BTDiggResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull(::parseListItem)
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.text() ?: return null
        val magnetUri = listItem.selectFirst(MAGNET_URI)?.attr("href") ?: return null

        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
        )

        val size = listItem.selectFirst(SIZE)?.ownText()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.ownText()
            ?.removePrefix("found ")
            ?.let(TorrentDateParser::tryParseRelative)
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href")

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            uploadDate = uploadDate,
            detailsPageUrl = detailsPageUrl,
            providerName = providerName,
            magnetUri = MagnetUriState.Available(magnetUri),
        )
    }

    private companion object {
        private const val LIST_ITEM = "div.one_result > div"
        private const val TORRENT_NAME = "div.torrent_name > a"
        private const val SIZE = "span.torrent_size"
        private const val UPLOAD_DATE = "span.torrent_age"
        private const val MAGNET_URI = "div.torrent_magnet > div.fa-magnet > a"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private object BTDiggDetailsPageParser {
    private const val TORRENT_NAME = "td:containsOwn(Name:)"
    private const val SIZE = "td:containsOwn(Size:)"
    private const val UPLOAD_DATE = "td:containsOwn(Age:)"
    private const val MAGNET_URI = """a[href^="magnet:?xt="]"""

    suspend fun parse(html: String): TorrentDetails? = withContext(Dispatchers.Default) {
        val html = Jsoup.parse(html)
        val torrentName = html.selectFirst(TORRENT_NAME)
            ?.nextElementSibling()
            ?.ownText()
            ?: return@withContext null
        val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
        val size = html.selectFirst(SIZE)?.nextElementSibling()?.ownText()
        val uploadDate = html.selectFirst(UPLOAD_DATE)
            ?.nextElementSibling()
            ?.ownText()
            ?.let { "$it ago" }
            ?.let(TorrentDateParser::tryParseRelative)

        TorrentDetails(
            infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
            name = torrentName,
            size = size,
            uploadDate = uploadDate,
            magnetUri = magnetUri,
        )
    }
}