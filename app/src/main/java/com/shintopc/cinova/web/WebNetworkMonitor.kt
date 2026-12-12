/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.web

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * Detects the device's local LAN IPv4 address (Wi-Fi, Ethernet, or hotspot) and observes
 * connectivity / IP changes so the embedded web server can rebind cleanly.
 */
object WebNetworkMonitor {
    private val _lanAddress = MutableStateFlow<InetAddress?>(null)
    val lanAddress: StateFlow<InetAddress?> = _lanAddress.asStateFlow()

    @Volatile private var callback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var cm: ConnectivityManager? = null

    fun start(context: Context) {
        val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return
        cm = manager
        refresh(manager)
        if (callback != null) return

        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                refresh(manager)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                refresh(manager)
            }

            override fun onLost(network: Network) {
                refresh(manager)
            }
        }
        callback = cb
        runCatching { manager.registerNetworkCallback(request, cb) }
    }

    fun stop() {
        val cb = callback ?: return
        callback = null
        runCatching { cm?.unregisterNetworkCallback(cb) }
    }

    fun refreshNow(context: Context? = null): InetAddress? {
        val manager = cm ?: (context?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
        return refresh(manager)
    }

    private fun refresh(manager: ConnectivityManager?): InetAddress? {
        val resolved = detectLanIpv4(manager)
        _lanAddress.value = resolved
        return resolved
    }

    /**
     * Resolves a site-local IPv4 address suitable for LAN access.
     * Prefers active Wi-Fi/Ethernet LinkProperties, then falls back to NetworkInterface enumeration
     * (covering Wi-Fi Direct / mobile hotspot interfaces like `ap0` / `wlan0`).
     */
    fun detectLanIpv4(manager: ConnectivityManager? = null): InetAddress? {
        if (manager != null) {
            runCatching {
                @Suppress("DEPRECATION")
                val networks = manager.allNetworks
                for (net in networks) {
                    val caps = manager.getNetworkCapabilities(net) ?: continue
                    val isLanTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                    if (!isLanTransport) continue
                    val lp = manager.getLinkProperties(net) ?: continue
                    val addr = lp.linkAddresses.asSequence()
                        .map { it.address }
                        .filterIsInstance<Inet4Address>()
                        .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    if (addr != null) return addr
                }
            }
        }

        val candidates = mutableListOf<Pair<Int, Inet4Address>>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isPointToPoint) continue
                val name = iface.name.lowercase()
                val priority = when {
                    name.startsWith("wlan") -> 0
                    name.startsWith("eth") -> 1
                    name.startsWith("ap") || name.startsWith("swlan") -> 2
                    name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") -> 99
                    else -> 10
                }
                if (priority >= 99) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress && a.isSiteLocalAddress) {
                        candidates += priority to a
                    }
                }
            }
        }
        return candidates.minByOrNull { it.first }?.second
    }
}
