package com.RobinNotBad.BiliClient.util.dlna

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI

data class LocalHttpResponse(
    val statusCode: Int,
    val headers: Map<String, String>,
    val body: String
)

/**
 * 局域网设备专用的极简 HTTP/1.1 客户端（DLNA 的设备描述与控制都走 `http://<局域网 IP>/...`）。
 *
 * 为什么不用 OkHttp / HttpURLConnection：应用的 network_security_config 默认禁止明文，
 * 只放行 B 站系域名；而 Android 8+ 的明文拦截是在这两个 HTTP 库内部按 NetworkSecurityPolicy
 * 判的，DLNA 设备的 IP 无法加进域名白名单，用它们会直接被拦成 `Cleartext HTTP traffic not permitted`。
 * 这里用裸 Socket 只连**私有网段 / 回环 / 链路本地**地址，并在连接前逐个校验解析结果——
 * 既保住「公网只走 https」的安全边界，又能访问局域网电视。别把它扩展成通用 HTTP 客户端。
 */
object LocalHttpClient {

    private const val MAX_BODY_BYTES = 512 * 1024
    private const val USER_AGENT = "ReBiliClient-DLNA/1.0 UPnP/1.1"

    fun get(url: String, timeoutMs: Int = 4000): LocalHttpResponse =
        request("GET", url, emptyMap(), null, timeoutMs)

    fun postSoap(url: String, soapAction: String, body: String, timeoutMs: Int = 4000): LocalHttpResponse =
        request(
            "POST",
            url,
            mapOf(
                "Content-Type" to "text/xml; charset=\"utf-8\"",
                "SOAPAction" to soapAction
            ),
            body.toByteArray(Charsets.UTF_8),
            timeoutMs
        )

    private fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray?,
        timeoutMs: Int
    ): LocalHttpResponse {
        val uri = try {
            URI(url)
        } catch (e: Exception) {
            throw IOException("无效的设备地址", e)
        }
        if (!"http".equals(uri.scheme, ignoreCase = true)) {
            throw IOException("不支持的设备地址协议：${uri.scheme}")
        }
        val host = uri.host ?: throw IOException("设备地址缺少主机名")
        val port = if (uri.port > 0) uri.port else 80
        val addresses = try {
            InetAddress.getAllByName(host).toList()
        } catch (e: Exception) {
            throw IOException("无法解析设备地址：$host", e)
        }
        if (addresses.isEmpty() || addresses.any { !DlnaProtocol.isPrivateAddress(it.address) }) {
            throw IOException("拒绝访问非局域网地址：$host")
        }
        val address = addresses.first()

        val target = buildString {
            append(uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/")
            uri.rawQuery?.let { append('?').append(it) }
        }
        val hostHeader = if (port == 80) host else "$host:$port"
        val head = buildString {
            append(method).append(' ').append(target).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            append("User-Agent: ").append(USER_AGENT).append("\r\n")
            append("Accept: */*\r\n")
            append("Connection: close\r\n")
            for ((k, v) in headers) append(k).append(": ").append(v).append("\r\n")
            if (body != null) append("Content-Length: ").append(body.size).append("\r\n")
            append("\r\n")
        }

        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(address, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.UTF_8))
            if (body != null) out.write(body)
            out.flush()

            val input = socket.getInputStream()
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            while (buffer.size() < MAX_BODY_BYTES) {
                val n = try {
                    input.read(chunk)
                } catch (e: SocketTimeoutException) {
                    -1
                }
                if (n < 0) break
                if (n > 0) buffer.write(chunk, 0, n)
            }
            if (buffer.size() == 0) throw IOException("设备响应超时或无数据")
            val parsed = LocalHttpParser.parse(buffer.toByteArray())
                ?: throw IOException("设备响应格式错误")
            if (parsed.statusCode !in 200..299) {
                val detail = parsed.body.trim().take(120)
                throw IOException("HTTP ${parsed.statusCode}" + if (detail.isNotEmpty()) "：$detail" else "")
            }
            return parsed
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("连接设备失败：${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            runCatching { socket.close() }
        }
    }
}

/** 裸 HTTP 响应的纯解析（JVM 单测直接喂字节）。 */
object LocalHttpParser {

    fun parse(raw: ByteArray): LocalHttpResponse? {
        val split = findHeaderEnd(raw) ?: return null
        val headText = String(raw, 0, split.first, Charsets.ISO_8859_1)
        val lines = headText.split(Regex("\r?\n"))
        val statusLine = lines.firstOrNull() ?: return null
        val statusParts = statusLine.split(' ', limit = 3)
        if (statusParts.size < 2 || !statusParts[0].startsWith("HTTP/")) return null
        val status = statusParts[1].toIntOrNull() ?: return null

        val headers = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().uppercase()] = line.substring(idx + 1).trim()
        }

        val bodyBytes = raw.copyOfRange(split.second, raw.size)
        val transfer = headers["TRANSFER-ENCODING"].orEmpty().lowercase()
        val decoded = if (transfer.contains("chunked")) decodeChunked(bodyBytes) ?: return null else bodyBytes
        return LocalHttpResponse(
            statusCode = status,
            headers = headers,
            body = String(decoded, Charsets.UTF_8)
        )
    }

    /** 返回 (头文本结束下标, 正文字节起始下标)；找不到分隔符返回 null。 */
    private fun findHeaderEnd(raw: ByteArray): Pair<Int, Int>? {
        for (i in 0 until raw.size - 3) {
            if (raw[i] == 13.toByte() && raw[i + 1] == 10.toByte() &&
                raw[i + 2] == 13.toByte() && raw[i + 3] == 10.toByte()
            ) {
                return i to (i + 4)
            }
        }
        for (i in 0 until raw.size - 1) {
            if (raw[i] == 10.toByte() && raw[i + 1] == 10.toByte()) {
                return i to (i + 2)
            }
        }
        return null
    }

    /** 解码 `Transfer-Encoding: chunked` 正文；格式损坏返回 null。 */
    fun decodeChunked(bytes: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < bytes.size) {
            var lineEnd = pos
            while (lineEnd + 1 < bytes.size &&
                !(bytes[lineEnd] == 13.toByte() && bytes[lineEnd + 1] == 10.toByte())
            ) {
                lineEnd++
            }
            if (lineEnd + 1 >= bytes.size) return null
            val sizeLine = String(bytes, pos, lineEnd - pos, Charsets.ISO_8859_1)
                .substringBefore(';').trim()
            val size = sizeLine.toIntOrNull(16) ?: return null
            pos = lineEnd + 2
            if (size == 0) break
            if (size < 0 || pos + size > bytes.size) return null
            out.write(bytes, pos, size)
            pos += size
            if (pos + 1 < bytes.size && bytes[pos] == 13.toByte() && bytes[pos + 1] == 10.toByte()) {
                pos += 2
            }
        }
        return out.toByteArray()
    }
}
