package com.RobinNotBad.BiliClient.util.dlna

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

/**
 * DLNA / UPnP AVTransport 的协议纯函数层（不碰 Socket、不依赖 Android，可直接 JVM 单测）。
 *
 * 参考公开项目 PiliPlus：它用 `dlna_dart` 搜索 SSDP 里的 MediaRenderer 设备、解析设备描述，
 * 再对 AVTransport 调 `SetAVTransportURI` + `Play` 把视频地址推给电视。这里的 M-SEARCH、
 * 描述 XML 解析、SOAP 信封都按 UPnP 公开规范实现，没有引入第三方库。
 */
data class SsdpResponse(
    val location: String,
    val st: String,
    val usn: String
)

data class DlnaDevice(
    val friendlyName: String,
    val udn: String,
    val location: String,
    val avTransportControlUrl: String,
    val avTransportServiceType: String
) {
    /** 列表去重键：优先 UDN，没有就用控制地址。 */
    val key: String get() = udn.ifBlank { avTransportControlUrl }
}

object DlnaProtocol {

    const val SSDP_HOST = "239.255.255.250"
    const val SSDP_PORT = 1900
    const val ST_MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"
    const val ST_ALL = "ssdp:all"
    const val AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1"

    /** 组装 SSDP M-SEARCH 请求（CRLF 行结束是规范要求，也是不少电视能识别的必要条件）。 */
    fun buildMSearch(st: String, mxSeconds: Int = 3): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: ").append(SSDP_HOST).append(":").append(SSDP_PORT).append("\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: ").append(mxSeconds.coerceAtLeast(1)).append("\r\n")
        append("ST: ").append(st).append("\r\n")
        append("\r\n")
    }

    /**
     * 解析一条 SSDP 响应；不是 200 响应或没有合法 LOCATION 时返回 null。
     * 头部键按大小写不敏感处理（不同设备大小写很随意）。
     */
    fun parseSsdpResponse(raw: String): SsdpResponse? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val lines = text.split(Regex("\r?\n"))
        val statusLine = lines.firstOrNull()?.trim() ?: return null
        if (!statusLine.uppercase().startsWith("HTTP/1.")) return null
        if (!statusLine.contains(" 200")) return null

        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank()) break
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
        }
        val location = headers["LOCATION"].orEmpty()
        if (!location.startsWith("http://") && !location.startsWith("https://")) return null
        return SsdpResponse(
            location = location,
            st = headers["ST"].orEmpty(),
            usn = headers["USN"].orEmpty()
        )
    }

    /**
     * 解析设备描述 XML，返回带 AVTransport 服务的设备；没有可用 AVTransport 时返回 null。
     *
     * @param xml      设备描述 XML 文本
     * @param location 该描述的 LOCATION（用于把相对 controlURL 解析成绝对地址）
     */
    fun parseDeviceDescription(xml: String, location: String): DlnaDevice? {
        val root = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                // 描述 XML 来自局域网里的未知设备：尽量关掉 DTD / 外部实体，防 XXE
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val builder = factory.newDocumentBuilder()
            builder.parse(xml.byteInputStream(Charsets.UTF_8))
        } catch (e: Exception) {
            return null
        }

        val rootDevice = firstChildElement(root.documentElement, "device") ?: root.documentElement
        val friendlyName = firstDescendantText(rootDevice, "friendlyName").orEmpty()
        val udn = firstDescendantText(rootDevice, "UDN").orEmpty()

        val services = root.getElementsByTagNameNS("*", "service")
        for (i in 0 until services.length) {
            val service = services.item(i) as? Element ?: continue
            val serviceType = childText(service, "serviceType").orEmpty()
            if (!serviceType.contains(":service:AVTransport:")) continue
            val rawControl = childText(service, "controlURL").orEmpty()
            if (rawControl.isBlank()) continue
            val controlUrl = resolveControlUrl(location, rawControl) ?: continue
            return DlnaDevice(
                friendlyName = friendlyName,
                udn = udn,
                location = location,
                avTransportControlUrl = controlUrl,
                avTransportServiceType = serviceType
            )
        }
        return null
    }

    /**
     * 兼容 Lebo 等老设备的畸形 controlURL：以 `_urn:schemas-upnp-org:service:` 开头时
     * `URI.resolve` 会把它当成 URI scheme，必须补 `./` 按相对路径解析。
     * 与 PiliPlus `normalizeLegacyDlnaControlUrls` 同一处理。
     */
    fun normalizeLegacyControlUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("_urn:schemas-upnp-org:service:")) "./$trimmed" else trimmed
    }

    /** 把 controlURL 解析为绝对地址；解析失败返回 null。 */
    fun resolveControlUrl(location: String, rawControlUrl: String): String? {
        val normalized = normalizeLegacyControlUrl(rawControlUrl)
        return try {
            val resolved = URI(location).resolve(normalized)
            if (resolved.scheme != "http" && resolved.scheme != "https") return null
            resolved.toString()
        } catch (e: Exception) {
            null
        }
    }

    /** SOAPAction 头的值（规范要求带双引号）。 */
    fun soapAction(serviceType: String, action: String): String = "\"$serviceType#$action\""

    fun buildSetUriSoap(url: String, title: String, serviceType: String = AV_TRANSPORT_SERVICE): String {
        val metadata = escapeXml(buildDidl(title, url))
        return soapEnvelope(serviceType, "SetAVTransportURI") {
            "<InstanceID>0</InstanceID>" +
                "<CurrentURI>${escapeXml(url)}</CurrentURI>" +
                "<CurrentURIMetaData>$metadata</CurrentURIMetaData>"
        }
    }

    fun buildPlaySoap(serviceType: String = AV_TRANSPORT_SERVICE): String =
        soapEnvelope(serviceType, "Play") { "<InstanceID>0</InstanceID><Speed>1</Speed>" }

    fun buildPauseSoap(serviceType: String = AV_TRANSPORT_SERVICE): String =
        soapEnvelope(serviceType, "Pause") { "<InstanceID>0</InstanceID>" }

    fun buildStopSoap(serviceType: String = AV_TRANSPORT_SERVICE): String =
        soapEnvelope(serviceType, "Stop") { "<InstanceID>0</InstanceID>" }

    /** 推给电视的 DIDL-Lite 元数据；标题与地址都要转义。 */
    fun buildDidl(title: String, url: String): String = buildString {
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
        append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
        append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
        append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
        append("<dc:title>").append(escapeXml(title)).append("</dc:title>")
        append("<upnp:class>object.item.videoItem</upnp:class>")
        append("<res protocolInfo=\"http-get:*:video/mp4:*\">").append(escapeXml(url)).append("</res>")
        append("</item></DIDL-Lite>")
    }

    private fun soapEnvelope(serviceType: String, action: String, inner: () -> String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">" +
            "<s:Body>" +
            "<u:$action xmlns:u=\"${escapeXml(serviceType)}\">${inner()}</u:$action>" +
            "</s:Body></s:Envelope>"

    fun escapeXml(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * 地址是否属于局域网 / 本机（DLNA 设备描述与控制都走局域网明文 HTTP）。
     * 只放行私有网段、回环和链路本地地址；公网地址一律拒绝。
     */
    fun isPrivateAddress(address: ByteArray): Boolean {
        if (address.size == 4) {
            val a = address[0].toInt() and 0xFF
            val b = address[1].toInt() and 0xFF
            return a == 10 ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 169 && b == 254) ||
                a == 127
        }
        if (address.size == 16) {
            // IPv4-mapped IPv6（::ffff:a.b.c.d）
            val mapped = address.sliceArray(0 until 10).all { it == 0.toByte() } &&
                address[10] == 0xFF.toByte() && address[11] == 0xFF.toByte()
            if (mapped) return isPrivateAddress(address.sliceArray(12 until 16))
            val first = address[0].toInt() and 0xFF
            val second = address[1].toInt() and 0xFF
            // fc00::/7（ULA）、fe80::/10（链路本地）、::1（回环）
            if (first and 0xFE == 0xFC) return true
            if (first == 0xFE && (second and 0xC0) == 0x80) return true
            val loopback = address.sliceArray(0 until 15).all { it == 0.toByte() } && address[15] == 1.toByte()
            return loopback
        }
        return false
    }

    /** 纯字符串判断 IPv4 字面量是否私有；不是 IPv4 字面量返回 null。 */
    fun isPrivateIpv4Literal(host: String): Boolean? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.length > 3 || part.any { !it.isDigit() }) return null
            val v = part.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            bytes[i] = v.toByte()
        }
        return isPrivateAddress(bytes)
    }

    private fun firstChildElement(parent: Element?, localName: String): Element? {
        if (parent == null) return null
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE && matches(node, localName)) {
                return node as Element
            }
        }
        return null
    }

    private fun firstDescendantText(parent: Element, localName: String): String? {
        val nodes = parent.getElementsByTagNameNS("*", localName)
        if (nodes.length == 0) return null
        return nodes.item(0)?.textContent?.trim()
    }

    private fun childText(parent: Element, localName: String): String? =
        firstChildElement(parent, localName)?.textContent?.trim()

    private fun matches(node: Node, localName: String): Boolean {
        val name = node.localName ?: node.nodeName.substringAfter(':')
        return name == localName
    }
}
