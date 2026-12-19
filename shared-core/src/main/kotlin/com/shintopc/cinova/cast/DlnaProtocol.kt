package com.shintopc.cinova.cast

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM DLNA / UPnP SSDP discovery, XML device parsing, DIDL-Lite metadata, and AVTransport SOAP helpers.
 */
object DlnaProtocol {
    const val SSDP_ADDR = "239.255.255.250"
    const val SSDP_PORT = 1900
    const val AV_TRANSPORT_URN = "urn:schemas-upnp-org:service:AVTransport:1"
    const val MEDIA_RENDERER_URN = "urn:schemas-upnp-org:device:MediaRenderer:1"

    private val VIRTUAL_IFACE_HINTS = listOf(
        "wsl", "hyper-v", "vethernet", "vmware", "virtualbox", "vbox", "docker", "tailscale", "zerotier", "loopback",
    )

    data class Device(
        val id: String,
        val name: String,
        val manufacturer: String,
        val controlUrl: String,
        val serviceType: String = AV_TRANSPORT_URN,
    )

    fun buildMSearchPacket(searchTarget: String): ByteArray = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 2\r\n")
        append("ST: $searchTarget\r\n\r\n")
    }.toByteArray(Charsets.UTF_8)

    fun parseLocation(ssdpResponse: String): String? =
        ssdpResponse.lineSequence()
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.startsWith("http", ignoreCase = true) }

    fun parseDeviceXml(xml: String, locationUrl: String): Device? = runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        val root = doc.documentElement ?: return@runCatching null

        var friendlyName = ""
        var manufacturer = ""
        var udn = locationUrl
        var controlUrl = ""
        var serviceType = ""

        val deviceNodes = root.getElementsByTagNameNS("*", "device")
        val primaryDevice = if (deviceNodes.length > 0) deviceNodes.item(0) as? Element else root
        if (primaryDevice != null) {
            friendlyName = childText(primaryDevice, "friendlyName") ?: ""
            manufacturer = childText(primaryDevice, "manufacturer") ?: ""
            udn = childText(primaryDevice, "UDN") ?: locationUrl
        }

        val services = root.getElementsByTagNameNS("*", "service")
        for (i in 0 until services.length) {
            val svc = services.item(i) as? Element ?: continue
            val st = childText(svc, "serviceType").orEmpty()
            val cu = childText(svc, "controlURL").orEmpty()
            if (st.contains("AVTransport", ignoreCase = true) && cu.isNotBlank()) {
                serviceType = st
                controlUrl = cu
                break
            }
        }
        if (controlUrl.isBlank()) return@runCatching null

        val resolvedControl = URI(locationUrl).resolve(controlUrl).toString()
        Device(
            id = udn,
            name = friendlyName.ifBlank { "Smart TV" },
            manufacturer = manufacturer,
            controlUrl = resolvedControl,
            serviceType = serviceType.ifBlank { AV_TRANSPORT_URN },
        )
    }.getOrNull()

    private fun childText(parent: Element, localName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            val name = node.localName ?: node.tagName.substringAfter(':')
            if (name == localName) return node.textContent?.trim()
        }
        return null
    }

    fun selectLanIpv4Address(): InetAddress? = runCatching {
        val candidates = mutableListOf<Pair<Int, InetAddress>>()
        val ifaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
        while (ifaces.hasMoreElements()) {
            val iface = ifaces.nextElement()
            if (!iface.isUp || iface.isLoopback || iface.isPointToPoint) continue
            val nameLower = (iface.displayName + " " + iface.name).lowercase()
            val isVirtual = VIRTUAL_IFACE_HINTS.any { it in nameLower }
            val addrs = iface.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && addr.isSiteLocalAddress && !addr.isLoopbackAddress) {
                    val priority = when {
                        isVirtual -> 10
                        nameLower.contains("wi-fi") || nameLower.contains("wlan") || nameLower.contains("eth") -> 0
                        else -> 5
                    }
                    candidates += priority to addr
                }
            }
        }
        candidates.minByOrNull { it.first }?.second
    }.getOrNull()

    fun buildDidlMetadata(url: String, title: String, mimeType: String): String {
        val escapedTitle = xmlEscape(title)
        val escapedUrl = xmlEscape(url)
        val escapedMime = xmlEscape(mimeType)
        return """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="0" parentID="-1" restricted="1">
                <dc:title>$escapedTitle</dc:title>
                <upnp:class>object.item.videoItem.movie</upnp:class>
                <res protocolInfo="http-get:*:$escapedMime:*">$escapedUrl</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()
    }

    fun buildSetAvTransportUriSoap(serviceType: String, url: String, didlMetadata: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
          <s:Body>
            <u:SetAVTransportURI xmlns:u="${xmlEscape(serviceType)}">
              <InstanceID>0</InstanceID>
              <CurrentURI>${xmlEscape(url)}</CurrentURI>
              <CurrentURIMetaData>${xmlEscape(didlMetadata)}</CurrentURIMetaData>
            </u:SetAVTransportURI>
          </s:Body>
        </s:Envelope>
    """.trimIndent()

    fun buildPlaySoap(serviceType: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
          <s:Body>
            <u:Play xmlns:u="${xmlEscape(serviceType)}">
              <InstanceID>0</InstanceID>
              <Speed>1</Speed>
            </u:Play>
          </s:Body>
        </s:Envelope>
    """.trimIndent()

    fun buildStopSoap(serviceType: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
          <s:Body>
            <u:Stop xmlns:u="${xmlEscape(serviceType)}">
              <InstanceID>0</InstanceID>
            </u:Stop>
          </s:Body>
        </s:Envelope>
    """.trimIndent()

    fun xmlEscape(value: String): String = buildString(value.length + 16) {
        for (c in value) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }
}
