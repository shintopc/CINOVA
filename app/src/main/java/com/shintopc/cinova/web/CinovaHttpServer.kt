/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.MainAPI
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.data.repository.OfflineMediaRepository
import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.LinkEvent
import com.shintopc.cinova.online.OnlineBookmarks
import com.shintopc.cinova.online.OnlineDetail
import com.shintopc.cinova.online.OnlineEpisode
import com.shintopc.cinova.online.OnlineHistory
import com.shintopc.cinova.online.OnlineItem
import com.shintopc.cinova.online.OnlineKind
import com.shintopc.cinova.online.OnlineLink
import com.shintopc.cinova.online.OnlinePlayback
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.OnlineRow
import com.shintopc.cinova.online.OnlineSettings
import com.shintopc.cinova.online.OnlineSubtitle
import com.shintopc.cinova.online.SearchRanker
import com.shintopc.cinova.online.meta.TitleFacts
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.stream.DrmScheme
import com.shintopc.cinova.stream.Resolution
import com.shintopc.cinova.stream.StreamFormat
import com.shintopc.cinova.stream.StreamResolver
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Embedded HTTP + WebSocket server hosted by the CINOVA Android app.
 * Binds to all local interfaces (`0.0.0.0`) so Wi-Fi, Hotspot, and USB tethering clients can connect
 * reliably, while [WebAuthManager.isLocalLanClient] restricts access strictly to LAN/loopback IPs.
 */
class CinovaHttpServer(
    private val context: Context,
    val boundHost: String,
    val boundPort: Int,
) : NanoWSD(null, boundPort) {

    companion object {
        private const val TAG = "CinovaHttpServer"
        private const val MAX_BODY_BYTES = 256 * 1024
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = CopyOnWriteArraySet<CinovaWebSocket>()
    private val mediaRepo by lazy { OfflineMediaRepository(context.applicationContext) }
    private val linkCache = ConcurrentHashMap<String, List<OnlineLink>>()
    private val subCache = ConcurrentHashMap<String, List<OnlineSubtitle>>()
    @Volatile private var homeJob: Job? = null
    private val homeSeq = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var tmdbHomeJob: Job? = null
    private val tmdbHomeSeq = java.util.concurrent.atomic.AtomicLong(0L)

    fun activeWebSocketCount(): Int = sockets.size

    fun broadcastEvent(type: String, payload: JsonObject = buildJsonObject {}) {
        val msg = buildJsonObject {
            put("type", type)
            put("payload", payload)
        }.toString()
        for (ws in sockets) {
            runCatching { ws.send(msg) }
        }
    }

    fun shutdownCleanly() {
        broadcastEvent("server_stopping", buildJsonObject {
            put("reason", "Server stopped by user or system")
        })
        for (ws in sockets) {
            runCatching { ws.close(WebSocketFrame.CloseCode.GoingAway, "Server stopping", false) }
        }
        sockets.clear()
        scope.cancel()
        runCatching { stop() }
    }

    override fun openWebSocket(handshake: IHTTPSession): WebSocket {
        val token = handshake.parameters["token"]?.firstOrNull()
        val remoteIp = handshake.remoteIpAddress
        val valid = WebAuthManager.isLocalLanClient(remoteIp) && WebAuthManager.validateSession(token) != null
        return CinovaWebSocket(handshake, valid)
    }

    override fun serveHttp(session: IHTTPSession): Response {
        val uri = session.uri ?: "/"
        val method = session.method
        val origin = session.headers["origin"]
        val remoteIp = session.remoteIpAddress

        if (!WebAuthManager.isLocalLanClient(remoteIp)) {
            return addSecurityHeaders(
                jsonError(Response.Status.FORBIDDEN, "NON_LOCAL_CLIENT", "Only local network clients are permitted"),
                origin,
            )
        }

        val altHosts = WebNetworkMonitor.allLanAddresses.value.mapNotNull { it.hostAddress }
        if (!WebAuthManager.isAllowedOrigin(origin, boundHost, boundPort, altHosts)) {
            return addSecurityHeaders(
                jsonError(Response.Status.FORBIDDEN, "CORS_DENIED", "Origin not allowed"),
                origin,
            )
        }

        if (method == Method.OPTIONS) {
            return addSecurityHeaders(newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, ""), origin)
        }

        val response = runCatching {
            if (uri.startsWith("/api/v1/")) {
                handleApi(session, uri, method)
            } else {
                serveStaticAsset(uri)
            }
        }.getOrElse { e ->
            Log.e(TAG, "Unhandled error for $method $uri", e)
            jsonError(Response.Status.INTERNAL_ERROR, "INTERNAL_ERROR", e.message ?: "Unexpected server error")
        }

        return addSecurityHeaders(response, origin)
    }

    private fun handleApi(session: IHTTPSession, uri: String, method: Method): Response {
        // Public endpoints
        if (uri == "/api/v1/health" && method == Method.GET) {
            val token = extractSessionToken(session)
            val authed = WebAuthManager.validateSession(token) != null
            return jsonOk(buildJsonObject {
                put("ok", true)
                put("app", "CINOVA")
                put("version", BuildConfig.VERSION_NAME)
                put("apiVersion", "v1")
                put("requirePin", WebServerSettings.requirePin.value)
                put("authenticated", authed)
                put("host", boundHost)
                put("port", boundPort)
            })
        }

        if (uri == "/api/v1/auth/login" && method == Method.POST) {
            val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
            val pin = body["pin"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val ua = session.headers["user-agent"].orEmpty()
            return handleAuthResult(
                WebAuthManager.authenticateWithPin(
                    pinAttempt = pin,
                    expectedPin = WebServerSettings.pin.value,
                    requirePin = WebServerSettings.requirePin.value,
                    clientIp = session.remoteIpAddress.orEmpty(),
                    userAgent = ua,
                    ttlMinutes = WebServerSettings.sessionTtlMinutes.value,
                ),
            )
        }

        if (uri == "/api/v1/auth/pair" && method == Method.POST) {
            val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
            val code = body["code"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val ua = session.headers["user-agent"].orEmpty()
            return handleAuthResult(
                WebAuthManager.authenticateWithPairCode(
                    codeAttempt = code,
                    clientIp = session.remoteIpAddress.orEmpty(),
                    userAgent = ua,
                    ttlMinutes = WebServerSettings.sessionTtlMinutes.value,
                ),
            )
        }

        // Everything else requires a valid session token
        val sessionToken = extractSessionToken(session)
        val authSession = WebAuthManager.validateSession(sessionToken)
            ?: return jsonError(Response.Status.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required or session expired")

        // Proxy routes
        if (uri.startsWith("/api/v1/proxy/")) {
            return handleProxy(session, uri, method, authSession.token)
        }

        return when {
            uri == "/api/v1/auth/logout" && method == Method.POST -> {
                WebAuthManager.revokeSession(authSession.token)
                jsonOk(buildJsonObject { put("ok", true) })
            }
            uri == "/api/v1/auth/session" && method == Method.GET -> {
                jsonOk(buildJsonObject {
                    put("valid", true)
                    put("expiresAt", authSession.expiresAt)
                    put("activeClients", WebAuthManager.activeSessions.value.size)
                    put("serverUrl", "http://$boundHost:$boundPort")
                })
            }
            uri == "/api/v1/home" && method == Method.GET -> handleHome(session, authSession.token)
            uri == "/api/v1/home/page" && method == Method.GET -> handleHomePage(session, authSession.token)
            uri == "/api/v1/tmdb/home" && method == Method.GET -> handleTmdbHome(session, authSession.token)
            uri == "/api/v1/tmdb/section" && method == Method.GET -> handleTmdbSection(session)
            uri == "/api/v1/tmdb/genres" && method == Method.GET -> handleTmdbGenres(session)
            uri == "/api/v1/tmdb/discover" && method == Method.GET -> handleTmdbDiscover(session)
            uri == "/api/v1/tmdb/search" && method == Method.GET -> handleTmdbSearch(session)
            uri == "/api/v1/tmdb/detail" && method == Method.GET -> handleTmdbDetail(session)
            uri == "/api/v1/tmdb/season" && method == Method.GET -> handleTmdbSeason(session)
            uri == "/api/v1/search" && method == Method.GET -> handleSearch(session, authSession.token)
            uri == "/api/v1/detail" && method == Method.GET -> handleDetail(session, authSession.token)
            uri == "/api/v1/links" && method == Method.GET -> handleLinks(session, authSession.token)
            uri == "/api/v1/playback/resolve" && method == Method.POST -> handlePlaybackResolve(session, authSession.token)
            uri == "/api/v1/watchlist" && method == Method.GET -> handleWatchlistGet(authSession.token)
            uri == "/api/v1/watchlist/toggle" && method == Method.POST -> handleWatchlistToggle(session)
            uri == "/api/v1/watchlist" && method == Method.DELETE -> handleWatchlistDelete(session)
            uri == "/api/v1/history" && method == Method.GET -> handleHistoryGet(authSession.token)
            uri == "/api/v1/history/progress" && method == Method.POST -> handleHistoryProgress(session)
            uri == "/api/v1/history" && method == Method.DELETE -> handleHistoryDelete(session)
            uri == "/api/v1/profiles" && method == Method.GET -> handleProfilesGet()
            uri == "/api/v1/profiles/select" && method == Method.POST -> handleProfilesSelect(session)
            uri == "/api/v1/library" && method == Method.GET -> handleLibraryGet(authSession.token)
            uri == "/api/v1/extensions" && method == Method.GET -> handleExtensionsGet()
            uri == "/api/v1/extensions/toggle" && method == Method.POST -> handleExtensionsToggle(session)
            uri == "/api/v1/extensions/sync" && method == Method.POST -> handleExtensionsSync()
            uri == "/api/v1/extensions/repos" && method == Method.POST -> handleExtensionsAddRepo(session)
            uri == "/api/v1/extensions/repos" && method == Method.DELETE -> handleExtensionsRemoveRepo(session)
            uri == "/api/v1/settings" && method == Method.GET -> handleSettingsGet()
            uri == "/api/v1/settings" && method == Method.PATCH -> handleSettingsPatch(session)
            uri == "/api/v1/perf" && method == Method.GET -> handlePerfGet()
            else -> jsonError(Response.Status.NOT_FOUND, "NOT_FOUND", "Unknown API endpoint: $method $uri")
        }
    }

    private fun handleAuthResult(result: WebAuthManager.AuthResult): Response = when (result) {
        is WebAuthManager.AuthResult.Success -> {
            val p = Profiles.current(context)
            jsonOk(buildJsonObject {
                put("token", result.session.token)
                put("expiresAt", result.session.expiresAt)
                put("expiresInSec", ((result.session.expiresAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L))
                putJsonObject("profile") {
                    put("id", p.id)
                    put("name", p.name)
                    put("initial", p.initial)
                }
            })
        }
        is WebAuthManager.AuthResult.LockedOut -> jsonError(
            Response.Status.TOO_MANY_REQUESTS,
            "AUTH_LOCKED_OUT",
            "Too many failed attempts. Retry in ${result.retryAfterSec}s.",
            buildJsonObject { put("retryAfterSec", result.retryAfterSec) },
        )
        WebAuthManager.AuthResult.InvalidCredentials -> jsonError(
            Response.Status.UNAUTHORIZED,
            "INVALID_CREDENTIALS",
            "Incorrect PIN or pairing code",
        )
    }

    private fun handleProxy(session: IHTTPSession, uri: String, method: Method, sessionToken: String): Response {
        val isHead = method == Method.HEAD
        if (method != Method.GET && !isHead) {
            return jsonError(Response.Status.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Proxy supports GET/HEAD only")
        }
        val range = session.headers["range"]
        return when {
            uri.startsWith("/api/v1/proxy/stream/") -> {
                val token = uri.removePrefix("/api/v1/proxy/stream/").substringBefore('/')
                val overrideUrl = session.parameters["u"]?.firstOrNull()
                WebMediaProxy.serveStream(context, token, overrideUrl, sessionToken, range, isHead)
            }
            uri.startsWith("/api/v1/proxy/subtitle/") -> {
                val token = uri.removePrefix("/api/v1/proxy/subtitle/").substringBefore('/')
                WebMediaProxy.serveSubtitle(context, token)
            }
            uri.startsWith("/api/v1/proxy/image/") -> {
                val token = uri.removePrefix("/api/v1/proxy/image/").substringBefore('/')
                WebMediaProxy.serveImage(context, token)
            }
            uri.startsWith("/api/v1/proxy/local/") -> {
                if (!WebServerSettings.allowLocalLibrary.value) {
                    return jsonError(Response.Status.FORBIDDEN, "LOCAL_LIBRARY_DISABLED", "Local library access is disabled in CINOVA Settings")
                }
                val id = uri.removePrefix("/api/v1/proxy/local/").toLongOrNull()
                    ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_MEDIA_ID", "Invalid local media ID")
                WebMediaProxy.serveLocalVideo(context, id, range, isHead)
            }
            else -> jsonError(Response.Status.NOT_FOUND, "NOT_FOUND", "Unknown proxy route")
        }
    }

    private fun handleHome(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val totalStart = System.nanoTime()
        if (!ExtensionManager.state.value.ready) {
            WebPerfMonitor.measure("home_ensure_loaded") { ExtensionManager.ensureLoaded(context) }
        }
        OnlineBookmarks.ensureLoaded(context)
        OnlineHistory.ensureLoaded(context)

        val providerName = session.parameters["provider"]?.firstOrNull()?.takeIf { it.isNotBlank() }
        val force = session.parameters["refresh"]?.firstOrNull() == "true"
        val progressive = session.parameters["progressive"]?.firstOrNull() == "true"

        val allProviders = allVideoProviders()
        val targetApi = if (providerName != null) {
            allProviders.firstOrNull { it.name.equals(providerName, ignoreCase = true) }
        } else {
            allProviders.firstOrNull()
        }

        val cachedRows: List<OnlineRow>? = if (targetApi != null && !force) {
            WebPerfMonitor.measure("home_cache_lookup", targetApi.name) {
                OnlineRepository.feedHome(targetApi)
            }
        } else {
            null
        }
        val stale = targetApi != null && OnlineRepository.takeStaleHome(targetApi.name)
        val needsLive = targetApi != null && (force || cachedRows == null || stale)
        val requestId = homeSeq.incrementAndGet()

        val initialRows: List<OnlineRow> = if (targetApi == null) {
            emptyList()
        } else if (progressive && needsLive) {
            homeJob?.cancel()
            homeJob = scope.launch {
                val liveStart = System.nanoTime()
                var firstRowRecorded = false
                runCatching {
                    OnlineRepository.home(targetApi, force = true) { partial ->
                        if (homeSeq.get() != requestId) return@home
                        if (!firstRowRecorded && partial.isNotEmpty()) {
                            firstRowRecorded = true
                            WebPerfMonitor.record("home_first_row", (System.nanoTime() - liveStart) / 1_000_000L, targetApi.name)
                        }
                        broadcastEvent("home_rows", buildJsonObject {
                            put("requestId", requestId)
                            put("provider", targetApi.name)
                            putJsonArray("rows") {
                                for (row in partial) add(rowToJson(row, sessionToken))
                            }
                        })
                    }
                }.onSuccess { finalRows ->
                    WebPerfMonitor.record("home_live_full", (System.nanoTime() - liveStart) / 1_000_000L, targetApi.name)
                    if (homeSeq.get() == requestId) {
                        broadcastEvent("home_done", buildJsonObject {
                            put("requestId", requestId)
                            put("provider", targetApi.name)
                            putJsonArray("rows") {
                                for (row in finalRows) add(rowToJson(row, sessionToken))
                            }
                        })
                    }
                }.onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException && homeSeq.get() == requestId) {
                        broadcastEvent("home_done", buildJsonObject {
                            put("requestId", requestId)
                            put("provider", targetApi.name)
                            put("error", err.message ?: "Failed to load provider home")
                        })
                    }
                }
            }
            cachedRows.orEmpty()
        } else if (needsLive) {
            WebPerfMonitor.measure("home_live_blocking", targetApi.name) {
                OnlineRepository.home(targetApi, force = force)
            }
        } else {
            cachedRows.orEmpty()
        }

        val continueWatching = OnlineHistory.forFeed(OnlineHistory.entries.value).take(16)
        val watchlist = OnlineBookmarks.items.value.filter { it.listed }.take(16)

        val resp = jsonOk(buildJsonObject {
            put("requestId", requestId)
            put("activeProvider", targetApi?.name)
            put("loading", progressive && needsLive)
            put("stale", stale)
            putJsonArray("providers") {
                for (api in allProviders) {
                    add(buildJsonObject {
                        put("name", api.name)
                        put("lang", api.lang)
                        put("ecosystem", SourceHub.ecosystemOf(api).label)
                    })
                }
            }
            putJsonArray("continueWatching") {
                for (e in continueWatching) add(historyToJson(e, sessionToken))
            }
            putJsonArray("watchlist") {
                for (b in watchlist) add(bookmarkToJson(b, sessionToken))
            }
            putJsonArray("rows") {
                for (row in initialRows) add(rowToJson(row, sessionToken))
            }
        })
        WebPerfMonitor.record("home_http_response", (System.nanoTime() - totalStart) / 1_000_000L, targetApi?.name ?: "none")
        resp
    }

    private fun handleHomePage(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val apiName = session.parameters["api"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api is required")
        val pageName = session.parameters["pageName"]?.firstOrNull().orEmpty()
        val pageData = session.parameters["pageData"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "pageData is required")
        val pageNum = session.parameters["page"]?.firstOrNull()?.toIntOrNull()?.coerceAtLeast(1) ?: 1

        val api = findProvider(apiName)
            ?: return@runBlocking jsonError(Response.Status.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider '$apiName' is not loaded")
        val page = OnlineRepository.page(api, pageName, pageData, pageNum)
        jsonOk(buildJsonObject {
            put("hasNext", page.hasNext)
            putJsonArray("items") {
                for (item in page.items) add(itemToJson(item, sessionToken))
            }
        })
    }

    private fun handleSearch(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val q = session.parameters["q"]?.firstOrNull()?.trim().orEmpty()
        if (q.isBlank()) {
            return@runBlocking jsonError(Response.Status.BAD_REQUEST, "EMPTY_QUERY", "Search query 'q' is required")
        }
        val providerFilter = session.parameters["api"]?.firstOrNull()?.takeIf { it.isNotBlank() }
        ExtensionManager.ensureLoaded(context)
        val apis = if (providerFilter != null) {
            listOfNotNull(findProvider(providerFilter))
        } else {
            allVideoProviders()
        }
        if (apis.isEmpty()) {
            return@runBlocking jsonOk(buildJsonObject {
                put("query", q)
                putJsonArray("items") {}
                putJsonArray("sources") {}
            })
        }

        val perSource = LinkedHashMap<String, List<OnlineItem>>()
        val sourceOrder = apis.map { it.name }
        val errors = LinkedHashMap<String, String?>()

        withTimeoutOrNull(25_000L) {
            OnlineRepository.search(q, apis).collect { upd ->
                perSource[upd.api] = upd.items
                errors[upd.api] = upd.error
            }
        }

        val ranked = SearchRanker.rank(q, perSource, sourceOrder)
        jsonOk(buildJsonObject {
            put("query", q)
            putJsonArray("items") {
                for (r in ranked) {
                    add(buildJsonObject {
                        put("item", itemToJson(r.item, sessionToken))
                        put("score", r.score)
                        put("alsoOn", r.alsoOn)
                        putJsonArray("sources") {
                            add(JsonPrimitive(r.item.api))
                        }
                    })
                }
            }
            putJsonArray("sources") {
                for (name in sourceOrder) {
                    add(buildJsonObject {
                        put("api", name)
                        put("count", perSource[name]?.size ?: 0)
                        put("error", errors[name])
                    })
                }
            }
        })
    }

    private fun handleDetail(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val apiName = session.parameters["api"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api is required")
        val url = session.parameters["url"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url is required")
        val force = session.parameters["refresh"]?.firstOrNull() == "true"

        ExtensionManager.ensureLoaded(context)
        OnlineBookmarks.ensureLoaded(context)
        OnlineHistory.ensureLoaded(context)

        val api = findProvider(apiName)
            ?: return@runBlocking jsonError(Response.Status.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider '$apiName' is not loaded")

        val detail = OnlineRepository.load(api, url, force)
        val facts = runCatching { TitleFacts.load(context, detail) }.getOrElse { TitleFacts.fromDetail(detail) }
        val bookmark = OnlineBookmarks.get(detail.api, detail.url)
        val history = OnlineHistory.entry(detail.api, detail.url)

        jsonOk(detailToJson(detail, facts, bookmark, history, sessionToken))
    }

    private fun handleLinks(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val apiName = session.parameters["api"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api is required")
        val data = session.parameters["data"]?.firstOrNull()
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "data is required")

        ExtensionManager.ensureLoaded(context)
        val api = findProvider(apiName)
            ?: return@runBlocking jsonError(Response.Status.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider '$apiName' is not loaded")

        val collectedLinks = mutableListOf<OnlineLink>()
        val collectedSubs = mutableListOf<OnlineSubtitle>()
        var ok = true
        var lastError: String? = null

        withTimeoutOrNull(25_000L) {
            OnlineRepository.links(api, data).collect { ev ->
                when (ev) {
                    is LinkEvent.Link -> collectedLinks.add(ev.link)
                    is LinkEvent.Subtitle -> collectedSubs.add(ev.subtitle)
                    is LinkEvent.Skipped -> Unit
                    is LinkEvent.Done -> {
                        ok = ev.ok
                        lastError = ev.error
                    }
                }
            }
        }

        val sorted = OnlineRepository.sortLinks(collectedLinks)
        val cacheKey = "$apiName|$data"
        linkCache[cacheKey] = sorted
        subCache[cacheKey] = collectedSubs

        jsonOk(buildJsonObject {
            put("ok", ok)
            put("error", lastError)
            putJsonArray("links") {
                sorted.forEachIndexed { idx, link ->
                    add(buildJsonObject {
                        put("index", idx)
                        put("name", link.name)
                        put("source", link.source)
                        put("quality", link.quality)
                        put("qualityLabel", link.qualityLabel)
                        put("formatLabel", link.formatLabel)
                        put("container", link.container)
                        put("isHls", link.isHls)
                        put("isDash", link.isDash)
                        put("audioOnly", link.audioOnly)
                    })
                }
            }
            putJsonArray("subtitles") {
                collectedSubs.forEachIndexed { idx, sub ->
                    val subToken = WebMediaProxy.registerSubtitle(sub.url, sub.headers)
                    add(buildJsonObject {
                        put("index", idx)
                        put("language", sub.language)
                        put("langTag", OnlinePlayback.languageTag(sub.language) ?: "und")
                        put("url", "/api/v1/proxy/subtitle/$subToken?token=$sessionToken")
                    })
                }
            }
        })
    }

    private fun handlePlaybackResolve(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val body = readJsonBody(session)
            ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val apiName = body["api"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val data = body["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val title = body["title"]?.jsonPrimitive?.contentOrNull ?: "CINOVA Stream"
        val linkIndex = body["linkIndex"]?.jsonPrimitive?.intOrNull ?: 0
        val poster = body["poster"]?.jsonPrimitive?.contentOrNull

        val cacheKey = "$apiName|$data"
        val links = linkCache[cacheKey]
        val link = links?.getOrNull(linkIndex)
            ?: return@runBlocking jsonError(Response.Status.NOT_FOUND, "LINK_NOT_FOUND", "Stream link not found; fetch /api/v1/links first")
        val subs = subCache[cacheKey].orEmpty()

        val api = findProvider(apiName)
        OnlinePlayback.registerInterceptors(api, link)
        val req = OnlinePlayback.request(title, link, subs, poster)

        val resolveStart = System.nanoTime()
        val confident = StreamResolver.isConfident(req)
        var resolution = StreamResolver.resolve(context, req, thorough = !confident)
        var usedThorough = !confident
        if (confident && (resolution is Resolution.Failed || resolution is Resolution.NeedsBrowser)) {
            usedThorough = true
            resolution = StreamResolver.resolve(context, req, thorough = true)
        }
        WebPerfMonitor.record(
            if (usedThorough) "stream_resolve_thorough" else "stream_resolve_fast",
            (System.nanoTime() - resolveStart) / 1_000_000L,
            link.source,
        )
        when (resolution) {
            is Resolution.Playable -> {
                val resolvedReq = resolution.request
                val headers = buildMap {
                    putAll(resolvedReq.headers)
                    resolvedReq.userAgent?.let { put("User-Agent", it) }
                    resolvedReq.referer?.let { put("Referer", it) }
                    resolvedReq.origin?.let { put("Origin", it) }
                    resolvedReq.cookie?.let { put("Cookie", it) }
                }
                val isHls = resolvedReq.format == StreamFormat.HLS ||
                    resolvedReq.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                val isDash = resolvedReq.format == StreamFormat.DASH ||
                    resolvedReq.url.substringBefore('?').endsWith(".mpd", ignoreCase = true)
                val isRtsp = resolvedReq.format == StreamFormat.RTSP
                val browserSupported = !isRtsp && resolvedReq.drmScheme == DrmScheme.NONE
                val streamToken = WebMediaProxy.registerStream(resolvedReq.url, headers, resolvedReq.format.mimeType)
                val proxyUrl = "/api/v1/proxy/stream/$streamToken?token=$sessionToken"

                val subArr = buildJsonArray {
                    for (s in resolvedReq.subtitles) {
                        val subToken = WebMediaProxy.registerSubtitle(s.url, s.headers)
                        add(buildJsonObject {
                            put("language", s.label)
                            put("langTag", s.language ?: OnlinePlayback.languageTag(s.label) ?: "und")
                            put("url", "/api/v1/proxy/subtitle/$subToken?token=$sessionToken")
                        })
                    }
                }

                jsonOk(buildJsonObject {
                    put("playable", browserSupported)
                    put("proxyUrl", proxyUrl)
                    put("format", when {
                        isHls -> "hls"
                        isDash -> "dash"
                        isRtsp -> "rtsp"
                        else -> "progressive"
                    })
                    put("mimeType", resolvedReq.format.mimeType ?: "video/mp4")
                    put("drmProtected", resolvedReq.drmScheme != DrmScheme.NONE)
                    put("unsupportedReason", when {
                        isRtsp -> "RTSP streams are not supported by standard web browsers. Play on the Android device instead."
                        resolvedReq.drmScheme != DrmScheme.NONE ->
                            "DRM-protected (${resolvedReq.drmScheme.label}) stream requires the native Android ExoPlayer."
                        else -> null
                    })
                    put("subtitles", subArr)
                })
            }
            is Resolution.NeedsBrowser -> jsonOk(buildJsonObject {
                put("playable", false)
                put("unsupportedReason", "Provider requires an interactive Android WebView challenge (${resolution.reason}). Open this title on the Android app.")
            })
            is Resolution.Handoff -> jsonOk(buildJsonObject {
                put("playable", false)
                put("unsupportedReason", "Requires native ${resolution.platform} app handoff (${resolution.reason}).")
            })
            is Resolution.Playlist -> jsonOk(buildJsonObject {
                put("playable", false)
                put("unsupportedReason", "Playlist response (${resolution.channels.size} channels) is not directly playable here.")
            })
            is Resolution.Failed -> jsonError(
                Response.Status.INTERNAL_ERROR,
                "STREAM_RESOLVE_FAILED",
                "${resolution.title}: ${resolution.message}",
            )
        }
    }

    private fun handleWatchlistGet(sessionToken: String): Response {
        OnlineBookmarks.ensureLoaded(context)
        val items = OnlineBookmarks.items.value
        return jsonOk(buildJsonObject {
            putJsonArray("items") {
                for (b in items) add(bookmarkToJson(b, sessionToken))
            }
        })
    }

    private fun handleWatchlistToggle(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val api = body["api"]?.jsonPrimitive?.contentOrNull ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api required")
        val url = body["url"]?.jsonPrimitive?.contentOrNull ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        val name = body["name"]?.jsonPrimitive?.contentOrNull ?: ""
        val posterUrl = body["posterUrl"]?.jsonPrimitive?.contentOrNull
        val type = body["type"]?.jsonPrimitive?.contentOrNull
        val action = body["action"]?.jsonPrimitive?.contentOrNull ?: "watchLater"

        OnlineBookmarks.ensureLoaded(context)
        val item = OnlineItem(name = name, url = url, api = api, posterUrl = posterUrl, type = type)
        when (action) {
            "favorite" -> OnlineBookmarks.toggleFavorite(context, item)
            "status" -> {
                val statusName = body["status"]?.jsonPrimitive?.contentOrNull
                val status = OnlineBookmarks.Status.entries.firstOrNull { it.name == statusName } ?: OnlineBookmarks.Status.PLAN
                if (OnlineBookmarks.get(api, url) == null) {
                    OnlineBookmarks.save(context, item, status)
                } else {
                    OnlineBookmarks.setStatus(context, api, url, status)
                }
            }
            else -> OnlineBookmarks.toggleWatchLater(context, item)
        }
        val updated = OnlineBookmarks.get(api, url)
        return jsonOk(buildJsonObject {
            put("saved", updated != null)
            put("status", updated?.status?.name ?: OnlineBookmarks.Status.NONE.name)
            put("favorite", updated?.favorite ?: false)
        })
    }

    private fun handleWatchlistDelete(session: IHTTPSession): Response {
        val api = session.parameters["api"]?.firstOrNull() ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api required")
        val url = session.parameters["url"]?.firstOrNull() ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        OnlineBookmarks.ensureLoaded(context)
        OnlineBookmarks.remove(context, api, url)
        return jsonOk(buildJsonObject { put("ok", true) })
    }

    private fun handleHistoryGet(sessionToken: String): Response {
        OnlineHistory.ensureLoaded(context)
        val list = OnlineHistory.forFeed(OnlineHistory.entries.value)
        return jsonOk(buildJsonObject {
            putJsonArray("entries") {
                for (e in list) add(historyToJson(e, sessionToken))
            }
        })
    }

    private fun handleHistoryProgress(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val api = body["api"]?.jsonPrimitive?.contentOrNull ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api required")
        val url = body["url"]?.jsonPrimitive?.contentOrNull ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        val name = body["name"]?.jsonPrimitive?.contentOrNull ?: ""
        val posterUrl = body["posterUrl"]?.jsonPrimitive?.contentOrNull
        val type = body["type"]?.jsonPrimitive?.contentOrNull ?: "Movie"
        val version = body["version"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val episodeData = body["episodeData"]?.jsonPrimitive?.contentOrNull
        val episodeLabel = body["episodeLabel"]?.jsonPrimitive?.contentOrNull
        val positionMs = body["positionMs"]?.jsonPrimitive?.longOrNull ?: 0L
        val durationMs = body["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L

        val detail = OnlineDetail(
            api = api,
            url = url,
            name = name,
            kind = if (episodeData != null) OnlineKind.SERIES else OnlineKind.MOVIE,
            type = type,
            posterUrl = posterUrl,
            backgroundUrl = null,
            posterHeaders = emptyMap(),
            plot = null,
            year = null,
            tags = emptyList(),
            durationMin = null,
            score = null,
            contentRating = null,
            playData = episodeData ?: url,
            episodes = emptyMap(),
            seasonNames = emptyMap(),
            recommendations = emptyList(),
        )
        val ep = if (episodeData != null) {
            OnlineEpisode(data = episodeData, name = episodeLabel, season = null, episode = null, posterUrl = null, description = null, runtimeMin = null)
        } else null
        OnlineHistory.ensureLoaded(context)
        OnlineHistory.record(context, detail, version, ep, positionMs, durationMs)
        return jsonOk(buildJsonObject { put("ok", true) })
    }

    private fun handleHistoryDelete(session: IHTTPSession): Response {
        OnlineHistory.ensureLoaded(context)
        if (session.parameters["all"]?.firstOrNull() == "true") {
            OnlineHistory.clear(context)
            return jsonOk(buildJsonObject { put("ok", true) })
        }
        val api = session.parameters["api"]?.firstOrNull() ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "api required")
        val url = session.parameters["url"]?.firstOrNull() ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        OnlineHistory.remove(context, api, url)
        return jsonOk(buildJsonObject { put("ok", true) })
    }

    private fun handleProfilesGet(): Response {
        Profiles.init(context)
        val currentId = Profiles.currentId(context)
        val all = Profiles.all(context)
        return jsonOk(buildJsonObject {
            put("currentId", currentId)
            putJsonArray("profiles") {
                for (p in all) {
                    add(buildJsonObject {
                        put("id", p.id)
                        put("name", p.name)
                        put("initial", p.initial)
                        put("hasPin", p.hasPin)
                        put("contentMode", p.contentMode.name)
                    })
                }
            }
        })
    }

    private fun handleProfilesSelect(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val id = body["id"]?.jsonPrimitive?.contentOrNull ?: return jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "id required")
        val pin = body["pin"]?.jsonPrimitive?.contentOrNull.orEmpty()
        Profiles.init(context)
        val target = Profiles.find(context, id)
            ?: return jsonError(Response.Status.NOT_FOUND, "PROFILE_NOT_FOUND", "Profile not found")
        if (target.hasPin) {
            when (Profiles.checkPin(context, id, pin)) {
                Profiles.PinCheck.OK -> Unit
                Profiles.PinCheck.WRONG -> return jsonError(Response.Status.UNAUTHORIZED, "WRONG_PROFILE_PIN", "Incorrect profile PIN")
                Profiles.PinCheck.LOCKED_OUT -> return jsonError(Response.Status.TOO_MANY_REQUESTS, "PROFILE_LOCKED_OUT", "Profile PIN temporarily locked")
                Profiles.PinCheck.NO_PIN -> Unit
            }
        }
        Profiles.select(context, id)
        OnlineBookmarks.ensureLoaded(context)
        OnlineHistory.ensureLoaded(context)
        return jsonOk(buildJsonObject {
            put("ok", true)
            put("currentId", id)
        })
    }

    private fun handleLibraryGet(sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        if (!WebServerSettings.allowLocalLibrary.value) {
            return@runBlocking jsonOk(buildJsonObject {
                put("enabled", false)
                putJsonArray("videos") {}
                putJsonArray("continueWatching") {}
            })
        }
        val videos = runCatching { mediaRepo.videoItems.first() }.getOrDefault(emptyList())
        val continueList = runCatching { mediaRepo.continueWatchingVideos.first() }.getOrDefault(emptyList())
        jsonOk(buildJsonObject {
            put("enabled", true)
            putJsonArray("videos") {
                for (v in videos.take(200)) {
                    add(buildJsonObject {
                        put("id", v.id)
                        put("title", v.title)
                        put("durationMs", v.durationMs)
                        put("resolution", v.resolution)
                        put("folderName", v.folderName)
                        put("playbackPositionMs", v.playbackPositionMs)
                        put("streamUrl", "/api/v1/proxy/local/${v.id}?token=$sessionToken")
                    })
                }
            }
            putJsonArray("continueWatching") {
                for (v in continueList.take(20)) {
                    add(buildJsonObject {
                        put("id", v.id)
                        put("title", v.title)
                        put("durationMs", v.durationMs)
                        put("playbackPositionMs", v.playbackPositionMs)
                        put("streamUrl", "/api/v1/proxy/local/${v.id}?token=$sessionToken")
                    })
                }
            }
        })
    }

    private fun handleExtensionsGet(): Response = runBlocking(Dispatchers.IO) {
        ExtensionManager.ensureLoaded(context)
        val snap = ExtensionManager.state.value
        val eco = EcosystemRegistry.state.value
        jsonOk(buildJsonObject {
            put("ready", snap.ready)
            put("enabledCount", snap.enabledCount)
            putJsonArray("installed") {
                for (ext in snap.installed) {
                    val info = snap.info(ext.key)
                    add(buildJsonObject {
                        put("key", ext.key)
                        put("name", ext.name)
                        put("version", ext.version)
                        put("lang", ext.language)
                        put("enabled", ext.enabled)
                        put("loaded", info.loaded)
                        put("error", info.error)
                        put("repoName", ext.repoName)
                    })
                }
            }
            putJsonArray("repos") {
                for (r in snap.repos) {
                    add(buildJsonObject {
                        put("url", r.url)
                        put("name", r.name)
                        put("enabled", r.enabled)
                    })
                }
            }
            putJsonArray("ecosystems") {
                for (e in eco.installed) {
                    add(buildJsonObject {
                        put("key", e.key)
                        put("name", e.name)
                        put("ecosystem", e.ecosystem.label)
                        put("version", e.version)
                        put("lang", e.lang)
                    })
                }
            }
            putJsonObject("capabilities") {
                put("canToggleExtension", true)
                put("canSyncRepos", true)
                put("canAddRemoveRepo", true)
                put("canInstallApkFromBrowser", false)
                put("androidOnlyReason", "Installing APK/CS3 files and native plugin settings dialogs require the Android device.")
            }
        })
    }

    private fun handleExtensionsToggle(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val body = readJsonBody(session) ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val key = body["key"]?.jsonPrimitive?.contentOrNull ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "key required")
        val enabled = body["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        ExtensionManager.setEnabled(context, key, enabled)
        jsonOk(buildJsonObject { put("ok", true) })
    }

    private fun handleExtensionsSync(): Response = runBlocking(Dispatchers.IO) {
        val res = ExtensionManager.sync(context, force = true)
        jsonOk(buildJsonObject {
            put("installedCount", res.installed.size)
            put("updatedCount", res.updated.size)
            put("failedCount", res.failed.size)
            put("error", res.error)
        })
    }

    private fun handleExtensionsAddRepo(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val body = readJsonBody(session) ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        val url = body["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (url.isBlank()) return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        val repo = ExtensionManager.addRepository(context, url)
        jsonOk(buildJsonObject {
            put("url", repo.url)
            put("name", repo.name)
        })
    }

    private fun handleExtensionsRemoveRepo(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val url = session.parameters["url"]?.firstOrNull() ?: return@runBlocking jsonError(Response.Status.BAD_REQUEST, "MISSING_PARAM", "url required")
        ExtensionManager.removeRepository(context, url)
        jsonOk(buildJsonObject { put("ok", true) })
    }

    private fun handleSettingsGet(): Response {
        OnlineSettings.init(context)
        return jsonOk(buildJsonObject {
            putJsonObject("server") {
                put("host", boundHost)
                put("port", boundPort)
                put("requirePin", WebServerSettings.requirePin.value)
                put("sessionTtlMinutes", WebServerSettings.sessionTtlMinutes.value)
                put("allowLocalLibrary", WebServerSettings.allowLocalLibrary.value)
                put("activeClients", WebAuthManager.activeSessions.value.size)
                put("tmdbConfigured", TmdbDiscoveryService.isConfigured(context))
            }
            putJsonObject("playback") {
                put("subtitleLang", OnlineSettings.subtitleLang.value)
                put("skipIntro", OnlineSettings.skipIntro.value)
                put("autoSkip", OnlineSettings.autoSkip.value)
                put("adult", OnlineSettings.adult.value)
            }
            putJsonArray("androidOnlyFeatures") {
                add(JsonPrimitive("TorrServer / libtorrent P2P torrent streaming"))
                add(JsonPrimitive("Anime4K GPU shader upscaling"))
                add(JsonPrimitive("External Android players (VLC, mpv, MX Player) & PiP"))
                add(JsonPrimitive("System APK extension installation & native equalizer"))
            }
        })
    }

    private fun handleSettingsPatch(session: IHTTPSession): Response {
        val body = readJsonBody(session) ?: return jsonError(Response.Status.BAD_REQUEST, "INVALID_JSON", "Invalid JSON body")
        OnlineSettings.init(context)
        body["subtitleLang"]?.jsonPrimitive?.contentOrNull?.let { OnlineSettings.setSubtitleLang(context, it) }
        body["skipIntro"]?.jsonPrimitive?.booleanOrNull?.let { OnlineSettings.setSkipIntro(context, it) }
        body["autoSkip"]?.jsonPrimitive?.booleanOrNull?.let { OnlineSettings.setAutoSkip(context, it) }
        body["adult"]?.jsonPrimitive?.booleanOrNull?.let { OnlineSettings.setAdult(context, it) }
        body["tmdbKey"]?.jsonPrimitive?.contentOrNull?.let {
            OnlineSettings.setTmdbKey(context, it)
            TmdbDiscoveryService.clearCache()
        }
        return handleSettingsGet()
    }

    private fun handlePerfGet(): Response {
        val list = WebPerfMonitor.recent()
        return jsonOk(buildJsonObject {
            putJsonArray("metrics") {
                for (m in list) {
                    add(buildJsonObject {
                        put("stage", m.stage)
                        put("durationMs", m.durationMs)
                        put("detail", m.detail)
                        put("atMs", m.atMs)
                    })
                }
            }
        })
    }

    // --- TMDB Hybrid Discovery Handlers ---

    private fun tmdbToResponse(res: TmdbDiscoveryService.TmdbResult): Response = when (res) {
        is TmdbDiscoveryService.TmdbResult.Ok -> jsonOk(buildJsonObject {
            res.data.forEach { (k, v) -> put(k, v) }
            put("fromCache", res.fromCache)
            put("stale", res.stale)
        })
        is TmdbDiscoveryService.TmdbResult.Error -> {
            val status = Response.Status.lookup(res.status) ?: Response.Status.INTERNAL_ERROR
            jsonError(status, res.code, res.message)
        }
    }

    private fun handleTmdbHome(session: IHTTPSession, sessionToken: String): Response = runBlocking(Dispatchers.IO) {
        val t0 = System.nanoTime()
        OnlineBookmarks.ensureLoaded(context)
        OnlineHistory.ensureLoaded(context)
        val force = session.parameters["refresh"]?.firstOrNull() == "true"
        val nsfwOnly = Profiles.currentContentMode() == Profiles.ContentMode.NSFW_ONLY
        val includeAdult = TmdbDiscoveryService.isAdultAllowed(context)
        val configured = !nsfwOnly && TmdbDiscoveryService.isConfigured(context)
        val requestId = tmdbHomeSeq.incrementAndGet()

        val continueWatching = OnlineHistory.forFeed(OnlineHistory.entries.value).take(16)
        val watchlist = OnlineBookmarks.items.value.filter { it.listed }.take(16)

        val cachedSections = buildJsonObject {
            if (configured && !force) {
                for (sec in TmdbDiscoveryService.HOME_SECTIONS) {
                    TmdbDiscoveryService.getCachedSectionOnly(sec.key, 1, includeAdult)?.let { entry ->
                        put(sec.key, entry.body)
                    }
                }
            }
        }

        if (configured) {
            tmdbHomeJob?.cancel()
            tmdbHomeJob = scope.launch {
                val liveStart = System.nanoTime()
                var firstSent = false
                for (sec in TmdbDiscoveryService.HOME_SECTIONS) {
                    if (tmdbHomeSeq.get() != requestId) break
                    val res = TmdbDiscoveryService.getSection(context, sec.key, 1, forceRefresh = force, includeAdult = includeAdult)
                    if (tmdbHomeSeq.get() != requestId) break
                    when (res) {
                        is TmdbDiscoveryService.TmdbResult.Ok -> {
                            if (!firstSent) {
                                firstSent = true
                                WebPerfMonitor.record("tmdb_home_first_section", (System.nanoTime() - liveStart) / 1_000_000L, sec.key)
                            }
                            broadcastEvent("tmdb_section", buildJsonObject {
                                put("requestId", requestId)
                                put("key", sec.key)
                                put("data", res.data)
                            })
                            if (res.stale) {
                                val fresh = TmdbDiscoveryService.getSection(context, sec.key, 1, forceRefresh = true, includeAdult = includeAdult)
                                if (fresh is TmdbDiscoveryService.TmdbResult.Ok && tmdbHomeSeq.get() == requestId) {
                                    broadcastEvent("tmdb_section", buildJsonObject {
                                        put("requestId", requestId)
                                        put("key", sec.key)
                                        put("data", fresh.data)
                                    })
                                }
                            }
                        }
                        is TmdbDiscoveryService.TmdbResult.Error -> {
                            broadcastEvent("tmdb_section_error", buildJsonObject {
                                put("requestId", requestId)
                                put("key", sec.key)
                                put("code", res.code)
                                put("message", res.message)
                            })
                        }
                    }
                }
                WebPerfMonitor.record("tmdb_home_all_sections", (System.nanoTime() - liveStart) / 1_000_000L)
                if (tmdbHomeSeq.get() == requestId) {
                    broadcastEvent("tmdb_home_done", buildJsonObject { put("requestId", requestId) })
                }
            }
        }

        val resp = jsonOk(buildJsonObject {
            put("requestId", requestId)
            put("tmdbConfigured", configured)
            put("nsfwOnly", nsfwOnly)
            putJsonArray("continueWatching") {
                for (e in continueWatching) add(historyToJson(e, sessionToken))
            }
            putJsonArray("watchlist") {
                for (b in watchlist) add(bookmarkToJson(b, sessionToken))
            }
            putJsonArray("sections") {
                for (sec in TmdbDiscoveryService.HOME_SECTIONS) {
                    add(buildJsonObject {
                        put("key", sec.key)
                        put("title", sec.title)
                        put("mediaType", sec.mediaType)
                        put("language", sec.language)
                    })
                }
            }
            put("cachedSections", cachedSections)
        })
        WebPerfMonitor.record("tmdb_home_initial_http", (System.nanoTime() - t0) / 1_000_000L)
        resp
    }

    private fun handleTmdbSection(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val key = session.parameters["key"]?.firstOrNull().orEmpty()
        val page = session.parameters["page"]?.firstOrNull()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val force = session.parameters["refresh"]?.firstOrNull() == "true"
        tmdbToResponse(TmdbDiscoveryService.getSection(context, key, page, force, TmdbDiscoveryService.isAdultAllowed(context)))
    }

    private fun handleTmdbGenres(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val mt = session.parameters["mediaType"]?.firstOrNull() ?: "movie"
        tmdbToResponse(TmdbDiscoveryService.getGenres(context, mt))
    }

    private fun handleTmdbDiscover(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val mt = session.parameters["mediaType"]?.firstOrNull() ?: "movie"
        val genre = session.parameters["genre"]?.firstOrNull()?.toIntOrNull()
        val lang = session.parameters["language"]?.firstOrNull()
        val year = session.parameters["year"]?.firstOrNull()?.toIntOrNull()
        val minRating = session.parameters["minRating"]?.firstOrNull()?.toDoubleOrNull()
        val sortBy = session.parameters["sortBy"]?.firstOrNull() ?: "popularity.desc"
        val page = session.parameters["page"]?.firstOrNull()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        tmdbToResponse(
            TmdbDiscoveryService.discover(
                context = context,
                mediaType = mt,
                genreId = genre,
                language = lang,
                year = year,
                minRating = minRating,
                sortBy = sortBy,
                page = page,
                includeAdult = TmdbDiscoveryService.isAdultAllowed(context),
            ),
        )
    }

    private fun handleTmdbSearch(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val q = session.parameters["q"]?.firstOrNull().orEmpty()
        val mt = session.parameters["mediaType"]?.firstOrNull() ?: "multi"
        val lang = session.parameters["language"]?.firstOrNull()
        val genre = session.parameters["genre"]?.firstOrNull()?.toIntOrNull()
        val page = session.parameters["page"]?.firstOrNull()?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        tmdbToResponse(
            TmdbDiscoveryService.search(
                context = context,
                query = q,
                mediaType = mt,
                language = lang,
                genreId = genre,
                page = page,
                includeAdult = TmdbDiscoveryService.isAdultAllowed(context),
            ),
        )
    }

    private fun handleTmdbDetail(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val mt = session.parameters["mediaType"]?.firstOrNull() ?: "movie"
        val id = session.parameters["id"]?.firstOrNull()?.toLongOrNull() ?: 0L
        tmdbToResponse(TmdbDiscoveryService.getDetail(context, mt, id))
    }

    private fun handleTmdbSeason(session: IHTTPSession): Response = runBlocking(Dispatchers.IO) {
        val id = session.parameters["id"]?.firstOrNull()?.toLongOrNull() ?: 0L
        val season = session.parameters["season"]?.firstOrNull()?.toIntOrNull() ?: 1
        tmdbToResponse(TmdbDiscoveryService.getSeason(context, id, season))
    }

    // --- Serialization helpers ---

    private fun rowToJson(row: OnlineRow, sessionToken: String): JsonObject = buildJsonObject {
        put("api", row.api)
        put("title", row.title)
        put("pageName", row.pageName)
        put("pageData", row.pageData)
        put("hasNext", row.hasNext)
        putJsonArray("items") {
            for (item in row.items) add(itemToJson(item, sessionToken))
        }
    }

    private fun itemToJson(item: OnlineItem, sessionToken: String): JsonObject = buildJsonObject {
        put("name", item.name)
        put("url", item.url)
        put("api", item.api)
        put("posterUrl", proxiedImageUrl(item.posterUrl, item.posterHeaders, sessionToken))
        put("type", item.type)
        put("quality", item.quality)
        put("score", item.score)
    }

    private fun bookmarkToJson(b: OnlineBookmarks.Bookmark, sessionToken: String): JsonObject = buildJsonObject {
        put("api", b.api)
        put("url", b.url)
        put("name", b.name)
        put("posterUrl", proxiedImageUrl(b.posterUrl, b.posterHeaders, sessionToken))
        put("type", b.type)
        put("status", b.status.name)
        put("statusLabel", b.status.label)
        put("favorite", b.favorite)
        put("addedAt", b.addedAt)
    }

    private fun historyToJson(e: OnlineHistory.Entry, sessionToken: String): JsonObject = buildJsonObject {
        put("api", e.api)
        put("url", e.url)
        put("name", e.name)
        put("posterUrl", proxiedImageUrl(e.posterUrl, e.posterHeaders, sessionToken))
        put("type", e.type)
        put("version", e.version)
        put("episodeData", e.episodeData)
        put("episodeLabel", e.episodeLabel)
        put("positionMs", e.positionMs)
        put("durationMs", e.durationMs)
        put("fraction", e.fraction)
        put("updatedAt", e.updatedAt)
    }

    private fun detailToJson(
        d: OnlineDetail,
        facts: TitleFacts.Facts,
        bookmark: OnlineBookmarks.Bookmark?,
        history: OnlineHistory.Entry?,
        sessionToken: String,
    ): JsonObject = buildJsonObject {
        put("api", d.api)
        put("url", d.url)
        put("name", d.name)
        put("kind", d.kind.name)
        put("type", d.type)
        put("posterUrl", proxiedImageUrl(d.posterUrl, d.posterHeaders, sessionToken))
        put("backgroundUrl", proxiedImageUrl(d.backgroundUrl ?: d.posterUrl, d.posterHeaders, sessionToken))
        put("plot", d.plot)
        put("year", d.year)
        put("durationMin", facts.runtimeMin ?: d.durationMin)
        put("score", facts.rating ?: d.score)
        put("contentRating", facts.certification ?: d.contentRating)
        put("playData", d.playData)
        put("unsupportedReason", d.unsupportedReason)
        putJsonArray("tags") { for (t in d.tags) add(JsonPrimitive(t)) }
        putJsonArray("directors") { for (dir in facts.directors) add(JsonPrimitive(dir)) }
        putJsonArray("cast") {
            val castList = if (facts.cast.isNotEmpty()) facts.cast else d.cast.map { TitleFacts.Person(it.name, it.role, it.image) }
            for (c in castList.take(16)) {
                add(buildJsonObject {
                    put("name", c.name)
                    put("role", c.role)
                    put("image", c.image)
                })
            }
        }
        putJsonArray("versions") {
            for (v in d.versions) {
                add(buildJsonObject {
                    put("name", v)
                    putJsonArray("episodes") {
                        for (ep in d.episodes[v].orEmpty()) {
                            val prog = OnlineHistory.progressOf(d.api, ep.data)
                            add(buildJsonObject {
                                put("data", ep.data)
                                put("name", ep.name)
                                put("label", ep.label)
                                put("season", ep.season)
                                put("episode", ep.episode)
                                put("posterUrl", ep.posterUrl)
                                put("description", ep.description)
                                put("runtimeMin", ep.runtimeMin)
                                put("progressFraction", prog?.fraction ?: 0f)
                                put("finished", prog?.finished ?: false)
                            })
                        }
                    }
                })
            }
        }
        putJsonArray("recommendations") {
            for (rec in d.recommendations.take(20)) add(itemToJson(rec, sessionToken))
        }
        putJsonObject("bookmark") {
            put("saved", bookmark != null)
            put("status", bookmark?.status?.name ?: OnlineBookmarks.Status.NONE.name)
            put("favorite", bookmark?.favorite ?: false)
        }
        if (history != null) {
            put("history", historyToJson(history, sessionToken))
        }
    }

    private fun proxiedImageUrl(url: String?, headers: Map<String, String>, sessionToken: String): String? {
        if (url.isNullOrBlank()) return null
        if (headers.isEmpty()) return url
        val tok = WebMediaProxy.registerImage(url, headers)
        return "/api/v1/proxy/image/$tok?token=$sessionToken"
    }

    private fun allVideoProviders(): List<MainAPI> {
        val adultOn = OnlineSettings.adult.value
        val adultPrivate = OnlineSettings.adultPrivate.value
        val mode = Profiles.currentContentMode()
        return (ExtensionManager.providers() + SourceHub.providers())
            .distinctBy { it.name }
            .filter { AdultContent.allowProvider(it.name, adultOn, adultPrivate, forFeed = true, mode = mode) }
    }

    private fun findProvider(name: String): MainAPI? =
        ExtensionManager.provider(name) ?: SourceHub.providers().firstOrNull { it.name.equals(name, ignoreCase = true) }

    // --- Static Web Client Serving ---

    private fun serveStaticAsset(rawUri: String): Response {
        val cleanPath = rawUri.substringBefore('?').trimStart('/')
        val candidate = if (cleanPath.isEmpty()) "index.html" else cleanPath
        if (candidate.contains("..")) {
            return jsonError(Response.Status.FORBIDDEN, "INVALID_PATH", "Invalid asset path")
        }
        val assetPath = "web/$candidate"
        val stream = runCatching { context.assets.open(assetPath) }.getOrNull()
            ?: runCatching { context.assets.open("web/index.html") }.getOrNull()
            ?: return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "CINOVA Web Client assets not found")

        val mime = when {
            assetPath.endsWith(".html") -> "text/html; charset=utf-8"
            assetPath.endsWith(".js") -> "application/javascript; charset=utf-8"
            assetPath.endsWith(".css") -> "text/css; charset=utf-8"
            assetPath.endsWith(".svg") -> "image/svg+xml"
            assetPath.endsWith(".png") -> "image/png"
            assetPath.endsWith(".jpg") || assetPath.endsWith(".jpeg") -> "image/jpeg"
            assetPath.endsWith(".json") -> "application/json; charset=utf-8"
            else -> "application/octet-stream"
        }
        return newChunkedResponse(Response.Status.OK, mime, stream)
    }

    // --- Request / Response helpers ---

    private fun extractSessionToken(session: IHTTPSession): String? {
        val auth = session.headers["authorization"]
        if (!auth.isNullOrBlank() && auth.startsWith("Bearer ", ignoreCase = true)) {
            return auth.substring(7).trim()
        }
        return session.parameters["token"]?.firstOrNull()?.trim()
    }

    private fun readJsonBody(session: IHTTPSession): JsonObject? {
        val contentLength = session.headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength <= 0 || contentLength > MAX_BODY_BYTES) return null
        val files = HashMap<String, String>()
        return runCatching {
            session.parseBody(files)
            val raw = files["postData"].orEmpty()
            JSON.parseToJsonElement(raw).jsonObject
        }.getOrNull()
    }

    private fun jsonOk(obj: JsonObject): Response =
        newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", obj.toString())

    private fun jsonError(
        status: Response.IStatus,
        code: String,
        message: String,
        details: JsonObject? = null,
    ): Response {
        val body = buildJsonObject {
            putJsonObject("error") {
                put("code", code)
                put("message", message)
                if (details != null) put("details", details)
            }
        }
        return newFixedLengthResponse(status, "application/json; charset=utf-8", body.toString())
    }

    private fun addSecurityHeaders(resp: Response, origin: String?): Response {
        resp.addHeader("X-Content-Type-Options", "nosniff")
        resp.addHeader("X-Frame-Options", "DENY")
        resp.addHeader("Referrer-Policy", "no-referrer")
        if (!origin.isNullOrBlank() && WebAuthManager.isAllowedOrigin(origin, boundHost, boundPort)) {
            resp.addHeader("Access-Control-Allow-Origin", origin)
            resp.addHeader("Vary", "Origin")
            resp.addHeader("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE, OPTIONS")
            resp.addHeader("Access-Control-Allow-Headers", "Authorization, Content-Type")
        }
        return resp
    }

    // --- WebSocket handler ---

    inner class CinovaWebSocket(
        handshake: IHTTPSession,
        private val authorized: Boolean,
    ) : WebSocket(handshake) {
        private var searchJob: Job? = null
        private var linksJob: Job? = null
        private var sourcesJob: Job? = null

        override fun onOpen() {
            if (!authorized) {
                runCatching {
                    close(WebSocketFrame.CloseCode.PolicyViolation, "Unauthorized", false)
                }
                return
            }
            sockets.add(this)
            runCatching {
                send(buildJsonObject {
                    put("type", "connected")
                    putJsonObject("payload") {
                        put("serverUrl", "http://$boundHost:$boundPort")
                        put("activeClients", sockets.size)
                    }
                }.toString())
            }
        }

        override fun onClose(code: WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) {
            searchJob?.cancel()
            linksJob?.cancel()
            sourcesJob?.cancel()
            sockets.remove(this)
        }

        override fun onMessage(message: WebSocketFrame) {
            if (!authorized) return
            val text = message.textPayload ?: return
            val obj = runCatching { JSON.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                "ping" -> runCatching { send("""{"type":"pong"}""") }
                "cancel_search" -> searchJob?.cancel()
                "cancel_links" -> linksJob?.cancel()
                "cancel_sources" -> sourcesJob?.cancel()
                "find_sources" -> {
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val originalTitle = obj["originalTitle"]?.jsonPrimitive?.contentOrNull?.trim()
                    val year = obj["year"]?.jsonPrimitive?.intOrNull
                    val mediaType = obj["mediaType"]?.jsonPrimitive?.contentOrNull ?: "movie"
                    val season = obj["season"]?.jsonPrimitive?.intOrNull
                    val episode = obj["episode"]?.jsonPrimitive?.intOrNull
                    val token = obj["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (title.isBlank()) return
                    sourcesJob?.cancel()
                    sourcesJob = scope.launch {
                        if (!ExtensionManager.state.value.ready) ExtensionManager.ensureLoaded(context)
                        val apis = allVideoProviders()
                        val spec = WebSourceMatcher.QuerySpec(
                            title = title,
                            originalTitle = originalTitle,
                            year = year,
                            mediaType = mediaType,
                            season = season,
                            episode = episode,
                        )
                        val t0 = System.nanoTime()
                        var firstRecorded = false
                        WebSourceMatcher.discoverSources(spec, apis).collect { snap ->
                            if (!firstRecorded && snap.links.isNotEmpty()) {
                                firstRecorded = true
                                WebPerfMonitor.record("tmdb_sources_first", (System.nanoTime() - t0) / 1_000_000L, title)
                            }
                            // Populate linkCache / subCache per api|data so /api/v1/playback/resolve works directly
                            snap.links.groupBy { "${it.api}|${it.data}" }.forEach { (k, group) ->
                                linkCache[k] = group.map { it.link }
                                subCache[k] = snap.subtitles
                            }
                            val payload = buildJsonObject {
                                put("title", title)
                                put("searchedProviders", snap.searchedProviders)
                                put("totalProviders", snap.totalProviders)
                                put("done", snap.done)
                                putJsonArray("matchedProviders") {
                                    snap.matchedProviders.forEach { add(JsonPrimitive(it)) }
                                }
                                putJsonArray("links") {
                                    val perKeyIdx = HashMap<String, Int>()
                                    for (m in snap.links) {
                                        val ck = "${m.api}|${m.data}"
                                        val idx = perKeyIdx.getOrDefault(ck, 0)
                                        perKeyIdx[ck] = idx + 1
                                        add(buildJsonObject {
                                            put("api", m.api)
                                            put("data", m.data)
                                            put("index", idx)
                                            put("name", m.link.name)
                                            put("source", m.link.source)
                                            put("quality", m.link.quality)
                                            put("qualityLabel", m.link.qualityLabel)
                                            put("formatLabel", m.link.formatLabel)
                                            put("isHls", m.link.isHls)
                                            put("isDash", m.link.isDash)
                                        })
                                    }
                                }
                                putJsonArray("subtitles") {
                                    snap.subtitles.forEachIndexed { idx, sub ->
                                        val subToken = WebMediaProxy.registerSubtitle(sub.url, sub.headers)
                                        add(buildJsonObject {
                                            put("index", idx)
                                            put("language", sub.language)
                                            put("langTag", OnlinePlayback.languageTag(sub.language) ?: "und")
                                            put("url", "/api/v1/proxy/subtitle/$subToken?token=$token")
                                        })
                                    }
                                }
                            }
                            runCatching {
                                send(buildJsonObject {
                                    put("type", if (snap.done) "sources_done" else "sources_update")
                                    put("payload", payload)
                                }.toString())
                            }
                        }
                        WebPerfMonitor.record("tmdb_sources_full", (System.nanoTime() - t0) / 1_000_000L, title)
                    }
                }
                "links" -> {
                    val apiName = obj["api"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val data = obj["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val token = obj["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (apiName.isBlank() || data.isBlank()) return
                    linksJob?.cancel()
                    linksJob = scope.launch {
                        if (!ExtensionManager.state.value.ready) ExtensionManager.ensureLoaded(context)
                        val api = findProvider(apiName) ?: return@launch
                        val cacheKey = "$apiName|$data"
                        val collectedLinks = mutableListOf<OnlineLink>()
                        val collectedSubs = mutableListOf<OnlineSubtitle>()
                        val seenUrls = HashSet<String>()
                        val t0 = System.nanoTime()
                        var firstRecorded = false
                        var ok = true
                        var lastError: String? = null

                        withTimeoutOrNull(25_000L) {
                            OnlineRepository.links(api, data).collect { ev ->
                                when (ev) {
                                    is LinkEvent.Link -> {
                                        if (seenUrls.add(ev.link.url)) {
                                            collectedLinks.add(ev.link)
                                            if (!firstRecorded) {
                                                firstRecorded = true
                                                WebPerfMonitor.record("links_first", (System.nanoTime() - t0) / 1_000_000L, apiName)
                                            }
                                            val sorted = OnlineRepository.sortLinks(collectedLinks.toList())
                                            linkCache[cacheKey] = sorted
                                            subCache[cacheKey] = collectedSubs.toList()
                                            sendLinksSnapshot("links_update", apiName, data, sorted, collectedSubs, token, ok, lastError)
                                        }
                                    }
                                    is LinkEvent.Subtitle -> {
                                        collectedSubs.add(ev.subtitle)
                                        subCache[cacheKey] = collectedSubs.toList()
                                    }
                                    is LinkEvent.Skipped -> Unit
                                    is LinkEvent.Done -> {
                                        ok = ev.ok
                                        lastError = ev.error
                                    }
                                }
                            }
                        }
                        WebPerfMonitor.record("links_full", (System.nanoTime() - t0) / 1_000_000L, apiName)
                        val sorted = OnlineRepository.sortLinks(collectedLinks.toList())
                        linkCache[cacheKey] = sorted
                        subCache[cacheKey] = collectedSubs.toList()
                        sendLinksSnapshot("links_done", apiName, data, sorted, collectedSubs, token, ok, lastError)
                    }
                }
                "search" -> {
                    val query = obj["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val apiFilter = obj["api"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    val token = obj["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (query.isBlank()) return
                    searchJob?.cancel()
                    searchJob = scope.launch {
                        ExtensionManager.ensureLoaded(context)
                        val apis = if (apiFilter != null) listOfNotNull(findProvider(apiFilter)) else allVideoProviders()
                        val perSource = LinkedHashMap<String, List<OnlineItem>>()
                        val sourceOrder = apis.map { it.name }
                        OnlineRepository.search(query, apis).collect { upd ->
                            perSource[upd.api] = upd.items
                            val ranked = SearchRanker.rank(query, perSource, sourceOrder)
                            val payload = buildJsonObject {
                                put("query", query)
                                put("api", upd.api)
                                put("error", upd.error)
                                putJsonArray("items") {
                                    for (r in ranked.take(120)) {
                                        add(buildJsonObject {
                                            put("item", itemToJson(r.item, token))
                                            put("score", r.score)
                                            put("alsoOn", r.alsoOn)
                                            putJsonArray("sources") { add(JsonPrimitive(r.item.api)) }
                                        })
                                    }
                                }
                            }
                            runCatching {
                                send(buildJsonObject {
                                    put("type", "search_update")
                                    put("payload", payload)
                                }.toString())
                            }
                        }
                        runCatching {
                            send(buildJsonObject {
                                put("type", "search_done")
                                putJsonObject("payload") { put("query", query) }
                            }.toString())
                        }
                    }
                }
            }
        }

        override fun onPong(pong: WebSocketFrame?) = Unit

        override fun onException(exception: IOException?) {
            searchJob?.cancel()
            linksJob?.cancel()
            sockets.remove(this)
        }

        private fun sendLinksSnapshot(
            type: String,
            apiName: String,
            data: String,
            sorted: List<OnlineLink>,
            subs: List<OnlineSubtitle>,
            sessionToken: String,
            ok: Boolean,
            error: String?,
        ) {
            val payload = buildJsonObject {
                put("api", apiName)
                put("data", data)
                put("ok", ok)
                put("error", error)
                putJsonArray("links") {
                    sorted.forEachIndexed { idx, link ->
                        add(buildJsonObject {
                            put("index", idx)
                            put("name", link.name)
                            put("source", link.source)
                            put("quality", link.quality)
                            put("qualityLabel", link.qualityLabel)
                            put("formatLabel", link.formatLabel)
                            put("container", link.container)
                            put("isHls", link.isHls)
                            put("isDash", link.isDash)
                            put("audioOnly", link.audioOnly)
                        })
                    }
                }
                putJsonArray("subtitles") {
                    subs.forEachIndexed { idx, sub ->
                        val subToken = WebMediaProxy.registerSubtitle(sub.url, sub.headers)
                        add(buildJsonObject {
                            put("index", idx)
                            put("language", sub.language)
                            put("langTag", OnlinePlayback.languageTag(sub.language) ?: "und")
                            put("url", "/api/v1/proxy/subtitle/$subToken?token=$sessionToken")
                        })
                    }
                }
            }
            runCatching {
                send(buildJsonObject {
                    put("type", type)
                    put("payload", payload)
                }.toString())
            }
        }
    }
}
