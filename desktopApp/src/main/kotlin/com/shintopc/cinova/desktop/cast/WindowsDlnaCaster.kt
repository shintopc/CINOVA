package com.shintopc.cinova.desktop.cast

import com.shintopc.cinova.cast.DlnaProtocol
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.network.HttpClientProvider
import com.shintopc.cinova.network.HttpMethod
import com.shintopc.cinova.network.HttpRequest
import com.shintopc.cinova.network.NetworkResult
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Windows JVM DLNA/UPnP MediaRenderer discovery and AVTransport playback controller.
 */
class WindowsDlnaCaster(
    private val clientProvider: () -> HttpClientProvider = {
        DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider()
    },
) {
    suspend fun discover(timeoutMs: Int = 2500): List<DlnaProtocol.Device> = withContext(Dispatchers.IO) {
        val local = DlnaProtocol.selectLanIpv4Address() ?: return@withContext emptyList()
        val locations = linkedSetOf<String>()
        val targets = listOf(DlnaProtocol.MEDIA_RENDERER_URN, DlnaProtocol.AV_TRANSPORT_URN)

        DatagramSocket(InetSocketAddress(local, 0)).use { sock ->
            sock.soTimeout = 400
            sock.broadcast = true
            val group = InetAddress.getByName(DlnaProtocol.SSDP_ADDR)
            for (st in targets) {
                val msg = DlnaProtocol.buildMSearchPacket(st)
                runCatching { sock.send(DatagramPacket(msg, msg.size, group, DlnaProtocol.SSDP_PORT)) }
            }

            val deadline = System.currentTimeMillis() + timeoutMs
            val buf = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val pkt = DatagramPacket(buf, buf.size)
                try {
                    sock.receive(pkt)
                    val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                    DlnaProtocol.parseLocation(text)?.let { locations += it }
                } catch (_: SocketTimeoutException) {
                    // Keep listening until deadline.
                } catch (_: Exception) {
                    break
                }
            }
        }

        val client = clientProvider()
        locations.mapNotNull { loc ->
            when (val res = client.getText(loc)) {
                is NetworkResult.Success -> DlnaProtocol.parseDeviceXml(res.value, loc)
                is NetworkResult.Failure -> null
            }
        }.distinctBy { it.controlUrl }
    }

    suspend fun play(
        device: DlnaProtocol.Device,
        url: String,
        title: String,
        mimeType: String = "video/mp4",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val didl = DlnaProtocol.buildDidlMetadata(url, title, mimeType)
            postSoap(
                controlUrl = device.controlUrl,
                serviceType = device.serviceType,
                action = "SetAVTransportURI",
                body = DlnaProtocol.buildSetAvTransportUriSoap(device.serviceType, url, didl),
            )
            postSoap(
                controlUrl = device.controlUrl,
                serviceType = device.serviceType,
                action = "Play",
                body = DlnaProtocol.buildPlaySoap(device.serviceType),
            )
        }
    }

    suspend fun stop(device: DlnaProtocol.Device): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            postSoap(
                controlUrl = device.controlUrl,
                serviceType = device.serviceType,
                action = "Stop",
                body = DlnaProtocol.buildStopSoap(device.serviceType),
            )
        }
    }

    private suspend fun postSoap(controlUrl: String, serviceType: String, action: String, body: String) {
        val req = HttpRequest(
            url = controlUrl,
            method = HttpMethod.POST,
            headers = mapOf("SOAPACTION" to "\"$serviceType#$action\""),
            body = body.toByteArray(Charsets.UTF_8),
            contentType = "text/xml; charset=\"utf-8\"",
        )
        when (val res = clientProvider().execute(req)) {
            is NetworkResult.Success -> if (!res.value.isSuccessful) error("DLNA $action failed with HTTP ${res.value.code}")
            is NetworkResult.Failure -> error("DLNA $action failed: ${res.error}")
        }
    }
}
