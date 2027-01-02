package com.RobinNotBad.BiliClient.util.dlna

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DLNA 协议纯函数测试：SSDP 报文、设备描述 XML、controlURL 解析、SOAP / DIDL 组装、局域网地址校验。
 */
class DlnaProtocolTest {

    @Test
    fun buildMSearch_followsUpnpFormat() {
        val text = DlnaProtocol.buildMSearch(DlnaProtocol.ST_MEDIA_RENDERER, 3)
        assertTrue(text.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(text.contains("HOST: 239.255.255.250:1900\r\n"))
        assertTrue(text.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(text.contains("MX: 3\r\n"))
        assertTrue(text.contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"))
        assertTrue(text.endsWith("\r\n\r\n"))
    }

    @Test
    fun parseSsdpResponse_caseInsensitiveHeaders() {
        val raw = "HTTP/1.1 200 OK\r\n" +
            "Cache-Control: max-age=1800\r\n" +
            "Location: http://192.168.1.20:49152/desc.xml\r\n" +
            "st: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
            "usn: uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        val parsed = DlnaProtocol.parseSsdpResponse(raw)
        assertNotNull(parsed)
        assertEquals("http://192.168.1.20:49152/desc.xml", parsed!!.location)
        assertEquals("uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1", parsed.usn)
        assertTrue(parsed.st.contains("MediaRenderer"))
    }

    @Test
    fun parseSsdpResponse_rejectsInvalid() {
        assertNull(DlnaProtocol.parseSsdpResponse(""))
        assertNull(DlnaProtocol.parseSsdpResponse("NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.2/a\r\n\r\n"))
        assertNull(DlnaProtocol.parseSsdpResponse("HTTP/1.1 404 Not Found\r\nLOCATION: http://192.168.1.2/a\r\n\r\n"))
        assertNull(DlnaProtocol.parseSsdpResponse("HTTP/1.1 200 OK\r\nST: x\r\n\r\n"))
        assertNull(DlnaProtocol.parseSsdpResponse("HTTP/1.1 200 OK\r\nLOCATION: ftp://192.168.1.2/a\r\n\r\n"))
    }

    private val description = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <specVersion><major>1</major><minor>0</minor></specVersion>
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>客厅电视</friendlyName>
            <UDN>uuid:tv-001</UDN>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>
                <controlURL>/upnp/control/RenderingControl1</controlURL>
              </service>
              <service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>
                <controlURL>/upnp/control/AVTransport1</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun parseDeviceDescription_findsAvTransportAndName() {
        val device = DlnaProtocol.parseDeviceDescription(description, "http://192.168.1.20:49152/desc.xml")
        assertNotNull(device)
        assertEquals("客厅电视", device!!.friendlyName)
        assertEquals("uuid:tv-001", device.udn)
        assertEquals("http://192.168.1.20:49152/upnp/control/AVTransport1", device.avTransportControlUrl)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1", device.avTransportServiceType)
    }

    @Test
    fun parseDeviceDescription_withoutAvTransport_returnsNull() {
        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
              <friendlyName>只有渲染控制</friendlyName>
              <serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                <controlURL>/rc</controlURL>
              </service></serviceList>
            </device></root>
        """.trimIndent()
        assertNull(DlnaProtocol.parseDeviceDescription(xml, "http://192.168.1.20:1/d.xml"))
    }

    @Test
    fun parseDeviceDescription_malformedXml_returnsNull() {
        assertNull(DlnaProtocol.parseDeviceDescription("<root><device>", "http://192.168.1.20:1/d.xml"))
    }

    @Test
    fun resolveControlUrl_relativeRootAndAbsolute() {
        val base = "http://192.168.1.20:49152/desc.xml"
        assertEquals("http://192.168.1.20:49152/upnp/control/AVTransport1", DlnaProtocol.resolveControlUrl(base, "/upnp/control/AVTransport1"))
        assertEquals("http://192.168.1.20:49152/upnp/control/A", DlnaProtocol.resolveControlUrl(base, "upnp/control/A"))
        assertEquals("http://192.168.1.30:8080/ctl", DlnaProtocol.resolveControlUrl(base, "http://192.168.1.30:8080/ctl"))
    }

    @Test
    fun resolveControlUrl_normalizesLegacyLeboControlUrl() {
        // 与 PiliPlus normalizeLegacyDlnaControlUrls 同一处理：不补 ./ 会被当成 URI scheme
        val legacy = "_urn:schemas-upnp-org:service:AVTransport:1"
        assertEquals("./$legacy", DlnaProtocol.normalizeLegacyControlUrl(legacy))
        assertEquals(
            "http://192.168.1.20:49152/_urn:schemas-upnp-org:service:AVTransport:1",
            DlnaProtocol.resolveControlUrl("http://192.168.1.20:49152/desc.xml", legacy)
        )
    }

    @Test
    fun soapBody_escapesXmlAndContainsMetadata() {
        val url = "https://example.bilivideo.com/a.mp4?x=1&y=2"
        val title = "标题 <A> & \"B\" 'C'"
        val soap = DlnaProtocol.buildSetUriSoap(url, title)
        assertTrue(soap.contains("<u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">"))
        assertTrue(soap.contains("<InstanceID>0</InstanceID>"))
        assertTrue(soap.contains("https://example.bilivideo.com/a.mp4?x=1&amp;y=2"))
        // DIDL 自身先转义一次，整段塞进 CurrentURIMetaData 时再转义一次（规范要求的两层编码）
        assertTrue(soap.contains("标题 &amp;lt;A&amp;gt; &amp;amp; &amp;quot;B&amp;quot; &amp;apos;C&amp;apos;"))
        assertTrue(soap.contains("&lt;DIDL-Lite"))
        assertFalse(soap.contains("标题 <A>"))
    }

    @Test
    fun playAndPauseSoap_haveExpectedActions() {
        val play = DlnaProtocol.buildPlaySoap()
        assertTrue(play.contains("<u:Play "))
        assertTrue(play.contains("<Speed>1</Speed>"))
        val pause = DlnaProtocol.buildPauseSoap()
        assertTrue(pause.contains("<u:Pause "))
        assertEquals(
            "\"urn:schemas-upnp-org:service:AVTransport:1#Play\"",
            DlnaProtocol.soapAction(DlnaProtocol.AV_TRANSPORT_SERVICE, "Play")
        )
    }

    @Test
    fun didl_hasVideoClassAndProtocolInfo() {
        val didl = DlnaProtocol.buildDidl("测试", "http://a/b.mp4")
        assertTrue(didl.startsWith("<DIDL-Lite"))
        assertTrue(didl.contains("<dc:title>测试</dc:title>"))
        assertTrue(didl.contains("object.item.videoItem"))
        assertTrue(didl.contains("protocolInfo=\"http-get:*:video/mp4:*\""))
        assertTrue(didl.contains(">http://a/b.mp4</res>"))
    }

    @Test
    fun isPrivateAddress_allowsOnlyPrivateLoopbackLinkLocal() {
        fun addr(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        assertTrue(DlnaProtocol.isPrivateAddress(addr(192, 168, 1, 10)))
        assertTrue(DlnaProtocol.isPrivateAddress(addr(10, 0, 0, 1)))
        assertTrue(DlnaProtocol.isPrivateAddress(addr(172, 16, 0, 1)))
        assertTrue(DlnaProtocol.isPrivateAddress(addr(172, 31, 255, 254)))
        assertTrue(DlnaProtocol.isPrivateAddress(addr(169, 254, 1, 1)))
        assertTrue(DlnaProtocol.isPrivateAddress(addr(127, 0, 0, 1)))
        assertFalse(DlnaProtocol.isPrivateAddress(addr(172, 32, 0, 1)))
        assertFalse(DlnaProtocol.isPrivateAddress(addr(172, 15, 0, 1)))
        assertFalse(DlnaProtocol.isPrivateAddress(addr(8, 8, 8, 8)))
        assertFalse(DlnaProtocol.isPrivateAddress(addr(192, 169, 1, 1)))
    }

    @Test
    fun isPrivateAddress_ipv6Ranges() {
        val ula = ByteArray(16).also { it[0] = 0xFC.toByte(); it[1] = 0x01 }
        assertTrue(DlnaProtocol.isPrivateAddress(ula))
        val linkLocal = ByteArray(16).also { it[0] = 0xFE.toByte(); it[1] = 0x80.toByte() }
        assertTrue(DlnaProtocol.isPrivateAddress(linkLocal))
        val loopback = ByteArray(16).also { it[15] = 1 }
        assertTrue(DlnaProtocol.isPrivateAddress(loopback))
        val mapped = ByteArray(16).also {
            it[10] = 0xFF.toByte(); it[11] = 0xFF.toByte()
            it[12] = 192.toByte(); it[13] = 168.toByte(); it[14] = 0; it[15] = 2
        }
        assertTrue(DlnaProtocol.isPrivateAddress(mapped))
        val public6 = ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[2] = 0x0D; it[3] = 0xB8.toByte() }
        assertFalse(DlnaProtocol.isPrivateAddress(public6))
    }

    @Test
    fun isPrivateIpv4Literal_recognizesOnlyLiterals() {
        assertEquals(true, DlnaProtocol.isPrivateIpv4Literal("192.168.1.1"))
        assertEquals(false, DlnaProtocol.isPrivateIpv4Literal("8.8.8.8"))
        assertNull(DlnaProtocol.isPrivateIpv4Literal("example.com"))
        assertNull(DlnaProtocol.isPrivateIpv4Literal("999.1.1.1"))
    }
}
