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
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.MagnetUriProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class EpubLibre(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "epublibre"
    override val name = "EpubLibre"
    override val url = "https://epublibre.org"
    override val supportedCategories = setOf(TorrentCategory.Books)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsPageParser = EpubLibreResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/catalogo/index/0/nuevo/todos/sin/todos/$query/ajax"
        val responseJson = networkClient.postJson(
            url = requestUrl,
            headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
        ) ?: return emptyList()

        return resultsPageParser.parseJson(responseJson)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/catalogo/index/0/nuevo/novedades/sin/todos/--/ajax"
        val responseJson = networkClient.postJson(
            url = requestUrl,
            headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
        ) ?: return emptyList()

        return resultsPageParser.parseJson(responseJson)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/catalogo/index/0/valorado/novedades/sin/todos/--/ajax"
        val responseJson = networkClient.postJson(
            url = requestUrl,
            headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
        ) ?: return emptyList()

        return resultsPageParser.parseJson(responseJson)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return EpubLibreDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val detailsPageHtml = networkClient.getText(detailsPageUrl)
        return EpubLibreDetailsPageParser.parse(detailsPageHtml)
    }
}

private class EpubLibreResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parseJson(json: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        val html = json.asObject().getString("contenido") ?: return@withContext emptyList()
        Jsoup.parse(html)
            .select(LIST_ITEM)
            .mapNotNull(::parseListItem)
    }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val bookName = listItem.selectFirst(BOOK_NAME)?.ownText() ?: return null
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("href") ?: return null

        val bookRemoteId = detailsPageUrl.takeLastWhile { it != '/' }.takeIf { it.isNotBlank() }
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = bookRemoteId ?: detailsPageUrl,
        )
        val torrentName = buildString {
            append(bookName)

            val authorName = listItem.selectFirst(BOOK_AUTHOR)?.ownText()
            authorName?.let {
                append(" - ")
                append(it)
            }
        }

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            providerName = providerName,
            category = TorrentCategory.Books,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            detailsPageUrl = detailsPageUrl,
        )
    }

    private companion object {
        private const val LIST_ITEM = "div.span2"
        private const val BOOK_NAME = "a#stk > div.texto-portada > h1"
        private const val BOOK_AUTHOR = "a#stk > div.texto-portada > h2"
        private const val DETAILS_PAGE_URL = "a#stk"
    }
}

private object EpubLibreDetailsPageParser {
    private const val BOOK_NAME = "div#titulo_libro"
    private const val POSTER_URL = "img#portada"
    private const val DESCRIPTION = "div.detalle"
    private const val MAGNET_URI = "a#en_desc"

    suspend fun parse(html: String): TorrentDetails? = withContext(Dispatchers.Default) {
        val dom = Jsoup.parse(html)
        val bookName = dom.selectFirst(BOOK_NAME)?.text() ?: return@withContext null
        val magnetUri = dom.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
        val posterUrl = dom.selectFirst(POSTER_URL)?.attr("src")
        val description = dom.selectFirst(DESCRIPTION)?.html()

        TorrentDetails(
            infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
            name = bookName,
            category = TorrentCategory.Books,
            magnetUri = magnetUri,
            posterUrl = posterUrl,
            description = description,
        )
    }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}