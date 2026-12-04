/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package dev.asfakul.yumeiro.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import dev.asfakul.yumeiro.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI

/**
 * Discovers DLNA/UPnP MediaRenderer TVs on the local Wi-Fi network via SSDP and casts media
 * directly using AVTransport SOAP actions (SetAVTransportURI + Play).
 */
object DlnaCaster {
    private const val TAG = "DlnaCaster"
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val AV_TRANSPORT_URN = "urn:schemas-upnp-org:service:AVTransport:1"

    data class Device(
        val id: String,
        val name: String,
        val manufacturer: String,
        val controlUrl: String,
        val serviceType: String = AV_TRANSPORT_URN,
    )

    suspend fun discover(ctx: Context, timeoutMs: Int = 2500): List<Device> = withContext(Dispatchers.IO) {
        val local = CastSubtitleServer.localAddress() ?: return@withContext emptyList()
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = runCatching {
            wifi?.createMulticastLock("cinova-dlna-cast")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        try {
            val locations = linkedSetOf<String>()
            val targets = listOf(
                "urn:schemas-upnp-org:device:MediaRenderer:1",
                AV_TRANSPORT_URN,
            )
            DatagramSocket(InetSocketAddress(local, 0)).use { sock ->
                sock.soTimeout = 400
                sock.broadcast = true
                val group = InetAddress.getByName(SSDP_ADDR)
                for (st in targets) {
                    val msg = buildString {
                        append("M-SEARCH * HTTP/1.1\r\n")
                        append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
                        append("MAN: \"ssdp:discover\"\r\n")
                        append("MX: 2\r\n")
                        append("ST: $st\r\n\r\n")
                    }.toByteArray(Charsets.UTF_8)
                    runCatching { sock.send(DatagramPacket(msg, msg.size, group, SSDP_PORT)) }
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        sock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        parseLocation(text)?.let { locations += it }
                    } catch (_: SocketTimeoutException) {
                        // Keep listening until deadline
                    } catch (e: Exception) {
                        Log.w(TAG, "ssdp recv: ${e.message}")
                        break
                    }
                }
            }

            val client = NetworkClient.get(ctx)
            locations.mapNotNull { loc ->
                runCatching {
                    val req = Request.Builder().url(loc).build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@runCatching null
                        val xml = resp.body.string()
                        parseDeviceXml(xml, loc)
                    }
                }.getOrNull()
            }.distinctBy { it.controlUrl }
        } finally {
            runCatching { lock?.release() }
        }
    }

    suspend fun play(
        ctx: Context,
        device: Device,
        url: String,
        title: String,
        mimeType: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val didl = buildDidlMetadata(url, title, mimeType)
            val setBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:SetAVTransportURI xmlns:u="${escapeXml(device.serviceType)}">
                      <InstanceID>0</InstanceID>
                      <CurrentURI>${escapeXml(url)}</CurrentURI>
                      <CurrentURIMetaData>${escapeXml(didl)}</CurrentURIMetaData>
                    </u:SetAVTransportURI>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()
            soapCall(ctx, device, "SetAVTransportURI", setBody)

            val playBody = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body>
                    <u:Play xmlns:u="${escapeXml(device.serviceType)}">
                      <InstanceID>0</InstanceID>
                      <Speed>1</Speed>
                    </u:Play>
                  </s:Body>
                </s:Envelope>
            """.trimIndent()
            soapCall(ctx, device, "Play", playBody)
        }
    }

    private fun soapCall(ctx: Context, device: Device, action: String, envelope: String) {
        val req = Request.Builder()
            .url(device.controlUrl)
            .header("SOAPACTION", "\"${device.serviceType}#$action\"")
            .post(envelope.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        NetworkClient.get(ctx).newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("DLNA $action failed (${resp.code})")
            }
        }
    }

    internal fun parseLocation(ssdpResponse: String): String? =
        ssdpResponse.lineSequence()
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.trim()
            ?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }

    internal fun parseDeviceXml(xml: String, locationUrl: String): Device? {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var friendlyName = ""
        var manufacturer = ""
        var inService = false
        var currentServiceType = ""
        var currentControlUrl = ""
        var foundServiceType: String? = null
        var foundControlUrl: String? = null
        var currentTag = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "service") {
                        inService = true
                        currentServiceType = ""
                        currentControlUrl = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        when (currentTag) {
                            "friendlyName" -> if (friendlyName.isEmpty()) friendlyName = text
                            "manufacturer" -> if (manufacturer.isEmpty()) manufacturer = text
                            "serviceType" -> if (inService) currentServiceType = text
                            "controlURL" -> if (inService) currentControlUrl = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "service" && inService) {
                        if (currentServiceType.contains("AVTransport", ignoreCase = true) && currentControlUrl.isNotBlank()) {
                            foundServiceType = currentServiceType
                            foundControlUrl = currentControlUrl
                        }
                        inService = false
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }

        val relControl = foundControlUrl ?: return null
        val resolvedControl = runCatching { URI(locationUrl).resolve(relControl).toString() }.getOrNull() ?: return null
        return Device(
            id = resolvedControl,
            name = friendlyName.ifBlank { "Smart TV" },
            manufacturer = manufacturer,
            controlUrl = resolvedControl,
            serviceType = foundServiceType ?: AV_TRANSPORT_URN,
        )
    }

    internal fun buildDidlMetadata(url: String, title: String, mimeType: String): String =
        """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>${escapeXml(title)}</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:${escapeXml(mimeType)}:*">${escapeXml(url)}</res></item></DIDL-Lite>"""

    private fun escapeXml(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
