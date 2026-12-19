package com.shintopc.cinova.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaProtocolTest {

    @Test
    fun `parses ssdp location header case insensitively`() {
        val resp = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            location: http://192.168.1.50:1400/xml/device_description.xml
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent()
        assertEquals("http://192.168.1.50:1400/xml/device_description.xml", DlnaProtocol.parseLocation(resp))
        assertNull(DlnaProtocol.parseLocation("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n"))
    }

    @Test
    fun `parses upnp device xml and resolves relative controlUrl`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room TV</friendlyName>
                <manufacturer>LG Electronics</manufacturer>
                <UDN>uuid:1234-5678</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val device = DlnaProtocol.parseDeviceXml(xml, "http://192.168.1.50:1400/desc.xml")
        assertNotNull(device)
        assertEquals("Living Room TV", device!!.name)
        assertEquals("LG Electronics", device.manufacturer)
        assertEquals("uuid:1234-5678", device.id)
        assertEquals("http://192.168.1.50:1400/upnp/control/AVTransport1", device.controlUrl)
    }

    @Test
    fun `builds xml-escaped didl and soap envelopes`() {
        val didl = DlnaProtocol.buildDidlMetadata(
            url = "http://192.168.1.10:8080/stream?a=1&b=2",
            title = "Tom & Jerry <HD>",
            mimeType = "video/mp4",
        )
        assertTrue(didl.contains("Tom &amp; Jerry &lt;HD&gt;"))
        assertTrue(didl.contains("http://192.168.1.10:8080/stream?a=1&amp;b=2"))

        val soap = DlnaProtocol.buildSetAvTransportUriSoap(
            serviceType = DlnaProtocol.AV_TRANSPORT_URN,
            url = "http://192.168.1.10:8080/stream?a=1&b=2",
            didlMetadata = didl,
        )
        assertTrue(soap.contains("SetAVTransportURI"))
        assertTrue(soap.contains("<InstanceID>0</InstanceID>"))
    }
}
