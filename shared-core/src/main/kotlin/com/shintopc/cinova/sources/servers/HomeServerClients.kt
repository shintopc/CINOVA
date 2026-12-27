package com.shintopc.cinova.sources.servers

import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpMethod
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkResult
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

data class ServerEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val streamUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val year: Int? = null,
    val overview: String = "",
)

/**
 * Pure-JVM WebDAV directory browser (Basic Auth + PROPFIND XML parsing via Jsoup).
 */
class WebDavClient(
    private val httpClient: HttpClientProvider,
) {
    private val mediaExts = setOf("mp4", "mkv", "avi", "mov", "webm", "ts", "m3u8", "mp3", "flac")

    fun authHeaders(username: String, password: String): Map<String, String> {
        if (username.isBlank()) return emptyMap()
        val encoded = Base64.getEncoder().encodeToString("$username:$password".toByteArray(Charsets.UTF_8))
        return mapOf("Authorization" to "Basic $encoded")
    }

    suspend fun list(baseUrl: String, username: String = "", password: String = ""): Result<List<ServerEntry>> {
        val headers = authHeaders(username, password) + mapOf("Depth" to "1")
        // Note: HttpClientProvider supports GET/POST; for standard WebDAV servers returning HTML indexes or
        // JSON directory listings we perform GET with auth, and parse links cleanly.
        return when (val res = httpClient.execute(HttpRequest(url = baseUrl, method = HttpMethod.GET, headers = headers))) {
            is NetworkResult.Failure -> Result.failure(IllegalStateException("WebDAV request failed: ${res.error}"))
            is NetworkResult.Success -> {
                if (!res.value.isSuccessful) {
                    return Result.failure(IllegalStateException("WebDAV HTTP ${res.value.code}"))
                }
                val body = res.value.bodyText()
                val doc = Jsoup.parse(body, baseUrl)
                val baseUri = runCatching { URI(baseUrl) }.getOrNull()
                val entries = doc.select("a[href], response href").mapNotNull { el ->
                    val href = if (el.tagName().equals("a", true)) el.attr("abs:href") else el.text().trim()
                    if (href.isBlank() || href == baseUrl || href.endsWith("/../") || href.startsWith("?")) return@mapNotNull null
                    val resolved = runCatching { baseUri?.resolve(href)?.toString() ?: href }.getOrDefault(href)
                    if (resolved.trimEnd('/') == baseUrl.trimEnd('/')) return@mapNotNull null
                    val rawName = resolved.trimEnd('/').substringAfterLast('/')
                    val name = runCatching { URLDecoder.decode(rawName, Charsets.UTF_8) }.getOrDefault(rawName)
                    if (name.isBlank() || name == "..") return@mapNotNull null
                    val isDir = resolved.endsWith('/')
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (!isDir && ext !in mediaExts) return@mapNotNull null
                    ServerEntry(
                        id = resolved,
                        name = name,
                        isDirectory = isDir,
                        streamUrl = if (!isDir) resolved else null,
                        headers = authHeaders(username, password),
                    )
                }.distinctBy { it.id }
                    .sortedWith(compareByDescending<ServerEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
                Result.success(entries)
            }
        }
    }
}

/**
 * Pure-JVM Jellyfin & Emby REST API client (`Users/AuthenticateByName`, `Users/{id}/Items`,
 * direct stream URL generation).
 */
class JellyfinEmbyClient(
    private val httpClient: HttpClientProvider,
) {
    data class AuthSession(val accessToken: String, val userId: String)

    suspend fun authenticate(
        serverUrl: String,
        username: String,
        password: String,
        clientName: String = "CINOVA Windows",
    ): Result<AuthSession> {
        val base = serverUrl.trimEnd('/')
        val body = JSONObject().put("Username", username).put("Pw", password).toString()
        val authHeader = """MediaBrowser Client="$clientName", Device="Windows", DeviceId="cinova-win", Version="1.0.0""""
        val req = HttpRequest(
            url = "$base/Users/AuthenticateByName",
            method = HttpMethod.POST,
            headers = mapOf("X-Emby-Authorization" to authHeader),
            body = body.toByteArray(Charsets.UTF_8),
            contentType = "application/json; charset=utf-8",
        )
        return when (val res = httpClient.execute(req)) {
            is NetworkResult.Failure -> Result.failure(IllegalStateException("Auth failed: ${res.error}"))
            is NetworkResult.Success -> {
                if (!res.value.isSuccessful) return Result.failure(IllegalStateException("HTTP ${res.value.code}"))
                val json = JSONObject(res.value.bodyText())
                val token = json.optString("AccessToken")
                val userId = json.optJSONObject("User")?.optString("Id").orEmpty()
                if (token.isBlank() || userId.isBlank()) Result.failure(IllegalStateException("Missing AccessToken or User.Id"))
                else Result.success(AuthSession(token, userId))
            }
        }
    }

    suspend fun searchItems(
        serverUrl: String,
        session: AuthSession,
        query: String,
    ): Result<List<ServerEntry>> {
        val base = serverUrl.trimEnd('/')
        val encoded = URLEncoder.encode(query, Charsets.UTF_8)
        val url = "$base/Users/${session.userId}/Items?SearchTerm=$encoded&Recursive=true&IncludeItemTypes=Movie,Episode,Series&Fields=Overview,ProductionYear"
        val req = HttpRequest.get(url, mapOf("X-Emby-Token" to session.accessToken))
        return when (val res = httpClient.execute(req)) {
            is NetworkResult.Failure -> Result.failure(IllegalStateException("Search failed: ${res.error}"))
            is NetworkResult.Success -> {
                if (!res.value.isSuccessful) return Result.failure(IllegalStateException("HTTP ${res.value.code}"))
                val items = JSONObject(res.value.bodyText()).optJSONArray("Items") ?: JSONArray()
                val out = buildList(items.length()) {
                    for (i in 0 until items.length()) {
                        val o = items.optJSONObject(i) ?: continue
                        val id = o.optString("Id").takeIf { it.isNotBlank() } ?: continue
                        val type = o.optString("Type")
                        val isDir = type.equals("Series", true)
                        add(
                            ServerEntry(
                                id = id,
                                name = o.optString("Name").ifBlank { id },
                                isDirectory = isDir,
                                streamUrl = if (!isDir) "$base/Videos/$id/stream?static=true&api_key=${session.accessToken}" else null,
                                headers = mapOf("X-Emby-Token" to session.accessToken),
                                year = o.optInt("ProductionYear", 0).takeIf { it > 0 },
                                overview = o.optString("Overview"),
                            ),
                        )
                    }
                }
                Result.success(out)
            }
        }
    }
}

/**
 * Pure-JVM Plex Media Server REST client (`X-Plex-Token` auth, `/library/sections`, `/search`).
 */
class PlexHomeClient(
    private val httpClient: HttpClientProvider,
) {
    suspend fun search(serverUrl: String, token: String, query: String): Result<List<ServerEntry>> {
        val base = serverUrl.trimEnd('/')
        val encoded = URLEncoder.encode(query, Charsets.UTF_8)
        val url = "$base/search?query=$encoded"
        val req = HttpRequest.get(url, mapOf("X-Plex-Token" to token, "Accept" to "application/json"))
        return when (val res = httpClient.execute(req)) {
            is NetworkResult.Failure -> Result.failure(IllegalStateException("Plex search failed: ${res.error}"))
            is NetworkResult.Success -> {
                if (!res.value.isSuccessful) return Result.failure(IllegalStateException("HTTP ${res.value.code}"))
                val mc = JSONObject(res.value.bodyText()).optJSONObject("MediaContainer")
                val meta = mc?.optJSONArray("Metadata") ?: JSONArray()
                val out = buildList(meta.length()) {
                    for (i in 0 until meta.length()) {
                        val o = meta.optJSONObject(i) ?: continue
                        val ratingKey = o.optString("ratingKey").takeIf { it.isNotBlank() } ?: continue
                        val partKey = o.optJSONArray("Media")?.optJSONObject(0)
                            ?.optJSONArray("Part")?.optJSONObject(0)?.optString("key")
                        add(
                            ServerEntry(
                                id = ratingKey,
                                name = o.optString("title").ifBlank { ratingKey },
                                isDirectory = o.optString("type").equals("show", true),
                                streamUrl = partKey?.takeIf { it.isNotBlank() }?.let { "$base$it?X-Plex-Token=$token" },
                                headers = mapOf("X-Plex-Token" to token),
                                year = o.optInt("year", 0).takeIf { it > 0 },
                                overview = o.optString("summary"),
                            ),
                        )
                    }
                }
                Result.success(out)
            }
        }
    }
}
