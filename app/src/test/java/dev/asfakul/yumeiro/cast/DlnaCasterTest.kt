package dev.asfakul.yumeiro.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DlnaCasterTest {
    @Test
    fun `parseLocation extracts http location header`() {
        val resp = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.42:9197/dmr
            ST: urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent()
        assertEquals("http://192.168.1.42:9197/dmr", DlnaCaster.parseLocation(resp))
    }

    @Test
    fun `parseDeviceXml extracts friendlyName and resolves AVTransport controlURL`() {
        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room TV</friendlyName>
                <manufacturer>Samsung</manufacturer>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/upnp/control/RenderingControl1</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()

        val dev = DlnaCaster.parseDeviceXml(xml, "http://192.168.1.42:9197/dmr")
        assertNotNull(dev)
        assertEquals("Living Room TV", dev!!.name)
        assertEquals("Samsung", dev.manufacturer)
        assertEquals("http://192.168.1.42:9197/upnp/control/AVTransport1", dev.controlUrl)
    }

    @Test
    fun `parseDeviceXml returns null when AVTransport service is missing`() {
        val xml = """
            <root><device><friendlyName>Speaker</friendlyName></device></root>
        """.trimIndent()
        assertNull(DlnaCaster.parseDeviceXml(xml, "http://192.168.1.42:9197/dmr"))
    }

    @Test
    fun `buildDidlMetadata escapes xml characters`() {
        val didl = DlnaCaster.buildDidlMetadata("https://cdn.example.com/v.mp4?a=1&b=2", "Tom & Jerry", "video/mp4")
        assertTrue(didl.contains("Tom &amp; Jerry"))
        assertTrue(didl.contains("https://cdn.example.com/v.mp4?a=1&amp;b=2"))
    }
}
