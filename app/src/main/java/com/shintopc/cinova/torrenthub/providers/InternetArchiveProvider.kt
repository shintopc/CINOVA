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
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getArray
import com.shintopc.cinova.torrenthub.network.getLong
import com.shintopc.cinova.torrenthub.network.getObject
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * Public-domain and openly licensed media & software archive via Internet Archive.
 */
class InternetArchiveProvider(
    private val httpClient: TorrentHubHttpClient,
) : SearchProvider, LatestTorrentsProvider, TopTorrentsProvider, TorrentDetailsProvider {
    override val id = "internetarchive"
    override val name = "InternetArchive"
    override val url = "https://archive.org"
    override val supportedCategories = setOf(
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = true

    private val resultsJsonParser = IAResultsJsonParser(id, name, url)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/advancedsearch.php")
            append("?q=title:($query)")
            appendCategory(category)
            append("&fl[]=title,item_size,publicdate,mediatype,identifier,btih")
            append("&rows=80")
            append("&page=1")
            append("&output=json")
        }
        val responseJson = httpClient.getJson(requestUrl) ?: return emptyList()
        return resultsJsonParser.parse(responseJson.asObject()).orEmpty()
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/advancedsearch.php?q=btih:*")
            appendCategory(category)
            append("&fl[]=title,item_size,publicdate,mediatype,identifier,btih")
            append("&sort[]=publicdate+desc")
            append("&rows=40")
            append("&page=1")
            append("&output=json")
        }
        val responseJson = httpClient.getJson(requestUrl) ?: return emptyList()
        return resultsJsonParser.parse(responseJson.asObject()).orEmpty()
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/advancedsearch.php?q=btih:*")
            appendCategory(category)
            append("&fl[]=title,item_size,publicdate,mediatype,identifier,btih")
            append("&sort[]=downloads+desc")
            append("&rows=40")
            append("&page=1")
            append("&output=json")
        }
        val responseJson = httpClient.getJson(requestUrl) ?: return emptyList()
        return resultsJsonParser.parse(responseJson.asObject()).orEmpty()
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val identifier = detailsPageUrl.trimEnd('/').substringAfterLast('/')
        if (identifier.isBlank()) return null
        val metadataUrl = "https://archive.org/metadata/$identifier"
        val json = httpClient.getJson(metadataUrl)?.asObject() ?: return null
        return IAMetadataJsonParser.parse(json, name, detailsPageUrl)
    }

    private fun StringBuilder.appendCategory(category: TorrentCategory) {
        if (category == TorrentCategory.All) return
        append("%20AND%20mediatype:%28")
        when (category) {
            TorrentCategory.Apps -> append("software")
            TorrentCategory.Books -> append("texts")
            TorrentCategory.Movies -> append("movies")
            TorrentCategory.Music -> append("audio")
            else -> append("other")
        }
        append("%29")
    }
}

private class IAResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
    private val providerUrl: String,
) {
    suspend fun parse(json: JsonObject): List<TorrentItem>? = withContext(Dispatchers.Default) {
        json.getObject("response")
            ?.getArray("docs")
            ?.mapNotNull { runCatching { it.asObject() }.getOrNull() }
            ?.mapNotNull(::parseDocObject)
    }

    private fun parseDocObject(obj: JsonObject): TorrentItem? {
        val name = obj.getString("title") ?: return null
        val infoHash = obj.getString("btih")?.lowercase()?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val magnetUri = TorrentUtils.createMagnetUri(infoHash)

        val remoteId = obj.getString("identifier")
        val torrentId = TorrentUtils.createTorrentId(providerId, remoteId ?: infoHash)
        val size = obj.getLong("item_size")?.let { FileSizeUtils.formatBytes(it.toFloat()) }
        val uploadDate = obj.getString("publicdate")?.let(TorrentDateParser::parseIso)
        val category = obj.getString("mediatype")?.let(::categoryFromMediaType)
        val detailsPageUrl = remoteId?.let { "$providerUrl/details/$it" }

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            uploadDate = uploadDate,
            category = category,
            providerId = providerId,
            providerName = providerName,
            magnetUri = MagnetUriState.Available(magnetUri),
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private object IAMetadataJsonParser {
    suspend fun parse(
        json: JsonObject,
        providerName: String,
        detailsPageUrl: String,
    ): TorrentDetails? = withContext(Dispatchers.Default) {
        val size = json.getLong("item_size")?.toFloat()?.let(FileSizeUtils::formatBytes)
        val metadataObj = json.getObject("metadata") ?: return@withContext null
        val name = metadataObj.getString("title") ?: return@withContext null
        val uploadDate = metadataObj.getString("publicdate")
            ?.let { TorrentDateParser.parse(date = it, format = "yyyy-MM-dd HH:mm:ss") }
        val description = metadataObj.getString("description")
        val category = metadataObj.getString("mediatype")?.let(::categoryFromMediaType)

        val torrentObj = json.getArray("files")
            ?.mapNotNull { runCatching { it.asObject() }.getOrNull() }
            ?.find { it.containsKey("btih") }
        val id = metadataObj.getString("identifier")
        val infoHash = torrentObj?.getString("btih")
        val torrentFileName = torrentObj?.getString("name")
        val fileDownloadLink = if (id != null && torrentFileName != null) {
            "https://archive.org/download/$id/$torrentFileName"
        } else null
        val posterUrl = id?.let { "https://archive.org/services/img/$it" }

        TorrentDetails(
            name = name,
            size = size,
            uploadDate = uploadDate,
            category = category,
            description = description,
            posterUrl = posterUrl,
            magnetUri = infoHash?.let(TorrentUtils::createMagnetUri),
            fileDownloadLink = fileDownloadLink,
            providerName = providerName,
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private fun categoryFromMediaType(mediaType: String): TorrentCategory = when (mediaType.lowercase()) {
    "software" -> TorrentCategory.Apps
    "texts" -> TorrentCategory.Books
    "movies" -> TorrentCategory.Movies
    "audio", "etree" -> TorrentCategory.Music
    else -> TorrentCategory.Other
}
