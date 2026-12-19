/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.net.InetAddress

/**
 * Coordinates the lifecycle of the Android-hosted CINOVA Web Server, including LAN IP monitoring,
 * port binding, session invalidation, and the Foreground Service.
 */
object WebServerManager {
    private const val TAG = "WebServerManager"

    data class State(
        val running: Boolean = false,
        val starting: Boolean = false,
        val host: String? = null,
        val port: Int = WebServerSettings.DEFAULT_PORT,
        val url: String? = null,
        val alternateUrls: List<String> = emptyList(),
        val pairingUrl: String? = null,
        val pin: String = "000000",
        val requirePin: Boolean = true,
        val activeSessions: Int = 0,
        val networkConnected: Boolean = false,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var server: CinovaHttpServer? = null
    @Volatile private var appContext: Context? = null
    private var monitorJob: Job? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        WebServerSettings.init(ctx)
        WebNetworkMonitor.start(ctx)
        if (monitorJob == null) {
            monitorJob = scope.launch {
                launch {
                    WebNetworkMonitor.lanAddress.collectLatest { addr ->
                        onNetworkChanged(ctx, addr)
                    }
                }
                launch {
                    WebAuthManager.activeSessions.collectLatest { list ->
                        _state.value = _state.value.copy(activeSessions = list.size)
                        updateServiceNotification(ctx)
                    }
                }
                launch {
                    WebServerSettings.pin.collectLatest { pin ->
                        _state.value = _state.value.copy(pin = pin)
                    }
                }
                launch {
                    WebServerSettings.requirePin.collectLatest { req ->
                        _state.value = _state.value.copy(requirePin = req)
                    }
                }
            }
        }
        val currentAddr = WebNetworkMonitor.refreshNow(ctx)
        _state.value = _state.value.copy(
            pin = WebServerSettings.pin.value,
            requirePin = WebServerSettings.requirePin.value,
            port = WebServerSettings.port.value,
            networkConnected = currentAddr != null,
            host = currentAddr?.hostAddress,
        )
    }

    fun start(context: Context) {
        val ctx = context.applicationContext
        init(ctx)
        WebServerSettings.setDesiredRunning(ctx, true)
        _state.value = _state.value.copy(starting = true, error = null)
        val intent = Intent(ctx, WebServerService::class.java).apply {
            action = WebServerService.ACTION_START
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(intent)
        } else {
            ctx.startService(intent)
        }
    }

    fun stop(context: Context) {
        val ctx = context.applicationContext
        WebServerSettings.setDesiredRunning(ctx, false)
        stopServerInternal()
        val intent = Intent(ctx, WebServerService::class.java).apply {
            action = WebServerService.ACTION_STOP
        }
        runCatching { ctx.startService(intent) }
    }

    fun restart(context: Context) {
        val ctx = context.applicationContext
        if (!WebServerSettings.desiredRunning.value && server == null) return
        stopServerInternal()
        startServerInternal(ctx)
    }

    fun disconnectAllClients() {
        server?.broadcastEvent("session_revoked")
        WebAuthManager.invalidateAll()
    }

    fun regeneratePin(context: Context): String {
        val next = WebServerSettings.regeneratePin(context)
        WebAuthManager.rotatePairingCode()
        updateUrls()
        return next
    }

    internal fun startServerInternal(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        WebServerSettings.init(ctx)
        val addr = WebNetworkMonitor.refreshNow(ctx)
        if (addr == null) {
            _state.value = _state.value.copy(
                running = false,
                starting = false,
                networkConnected = false,
                host = null,
                url = null,
                pairingUrl = null,
                error = "No Wi-Fi or local network IPv4 address detected",
            )
            updateServiceNotification(ctx)
            return
        }

        val host = addr.hostAddress ?: return
        val existing = server
        if (existing != null && existing.isAlive && existing.boundHost == host) {
            _state.value = _state.value.copy(running = true, starting = false, networkConnected = true, error = null)
            updateUrls()
            updateServiceNotification(ctx)
            return
        }

        stopServerInternal(invalidateSessions = false)

        val desiredPort = WebServerSettings.port.value
        val maxAttempts = if (WebServerSettings.autoFallbackPort.value) 10 else 1
        var started: CinovaHttpServer? = null
        var lastErr: Throwable? = null

        for (offset in 0 until maxAttempts) {
            val candidatePort = desiredPort + offset
            if (candidatePort > WebServerSettings.MAX_PORT) break
            val candidate = CinovaHttpServer(ctx, host, candidatePort)
            val ok = runCatching {
                candidate.start(30_000, false)
            }
            if (ok.isSuccess) {
                started = candidate
                break
            } else {
                lastErr = ok.exceptionOrNull()
                runCatching { candidate.stop() }
            }
        }

        if (started == null) {
            Log.e(TAG, "Failed to bind web server on $host:$desiredPort", lastErr)
            _state.value = _state.value.copy(
                running = false,
                starting = false,
                networkConnected = true,
                host = host,
                url = null,
                pairingUrl = null,
                error = lastErr?.message ?: "Port $desiredPort is unavailable",
            )
            updateServiceNotification(ctx)
            return
        }

        server = started
        val baseUrl = "http://$host:${started.boundPort}"
        val altUrls = WebNetworkMonitor.allLanAddresses.value
            .mapNotNull { it.hostAddress }
            .filter { it != host }
            .map { "http://$it:${started.boundPort}" }
        val pairCode = WebAuthManager.pairingCode.value
        _state.value = State(
            running = true,
            starting = false,
            host = host,
            port = started.boundPort,
            url = baseUrl,
            alternateUrls = altUrls,
            pairingUrl = "$baseUrl/?pair=$pairCode",
            pin = WebServerSettings.pin.value,
            requirePin = WebServerSettings.requirePin.value,
            activeSessions = WebAuthManager.activeSessions.value.size,
            networkConnected = true,
            error = null,
        )
        updateServiceNotification(ctx)
    }

    internal fun stopServerInternal(invalidateSessions: Boolean = true) {
        val current = server
        server = null
        if (current != null) {
            current.shutdownCleanly()
        }
        if (invalidateSessions) {
            WebAuthManager.invalidateAll()
            WebMediaProxy.clear()
        }
        val addr = WebNetworkMonitor.lanAddress.value
        _state.value = _state.value.copy(
            running = false,
            starting = false,
            url = null,
            pairingUrl = null,
            host = addr?.hostAddress,
            networkConnected = addr != null,
            activeSessions = WebAuthManager.activeSessions.value.size,
        )
    }

    private fun onNetworkChanged(context: Context, addr: InetAddress?) {
        val desired = WebServerSettings.desiredRunning.value
        val current = server
        if (addr == null) {
            if (current != null) {
                stopServerInternal(invalidateSessions = false)
            }
            _state.value = _state.value.copy(
                networkConnected = false,
                host = null,
                url = null,
                pairingUrl = null,
                error = if (desired) "Wi-Fi disconnected — waiting to reconnect" else null,
            )
            updateServiceNotification(context)
            return
        }

        val newHost = addr.hostAddress
        _state.value = _state.value.copy(networkConnected = true, host = newHost)
        if (desired) {
            if (current == null || !current.isAlive || current.boundHost != newHost) {
                startServerInternal(context)
            }
        }
    }

    private fun updateUrls() {
        val s = server ?: return
        val baseUrl = "http://${s.boundHost}:${s.boundPort}"
        val pairCode = WebAuthManager.pairingCode.value
        _state.value = _state.value.copy(
            url = baseUrl,
            pairingUrl = "$baseUrl/?pair=$pairCode",
        )
    }

    private fun updateServiceNotification(context: Context) {
        if (!WebServerSettings.desiredRunning.value && server == null) return
        val intent = Intent(context, WebServerService::class.java).apply {
            action = WebServerService.ACTION_REFRESH_NOTIFICATION
        }
        runCatching { context.startService(intent) }
    }
}
