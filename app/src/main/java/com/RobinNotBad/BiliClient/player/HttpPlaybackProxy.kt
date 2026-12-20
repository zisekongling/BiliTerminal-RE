package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

/**
 * 单条在线流（直播 FLV/HLS、合流 MP4 等）的回环 HTTP 代理。
 *
 * 和 [DashPlaybackProxy] 同一条思路：真实连接、TLS 校验、重定向和请求头全部由 App 的 OkHttp 负责，
 * IJK/FFmpeg 只连 127.0.0.1 的明文 http。这样旧版原生 TLS 栈不会再直接面对 CDN 的握手/证书要求。
 *
 * - 普通媒体（FLV/MP4 等）按字节流原样转发，保留 206 / Content-Range，直播无长度时按 HTTP/1.1
 *   `Connection: close` 持续输出，不把整段直播缓冲进内存。
 * - HLS 播放列表只在内存里改写 URI，嵌套列表、分片、密钥、init map 全部映射到同一个回环端点；
 *   上游的签名参数和 Cookie 不写进播放列表。
 * - Cookie 只发给 https 的 B 站自有域；重定向到其他主机时不会带着 Cookie 走。
 */
class HttpPlaybackProxy(
    sourceUrl: String,
    headers: Map<String, String> = emptyMap(),
    injectedClient: OkHttpClient? = null
) : Closeable {
    private val server: ServerSocket
    private val path = "/" + UUID.randomUUID() + "/"
    private val base: String
    private val root: HttpUrl
    private val rootName: String
    private val client: OkHttpClient = injectedClient ?: mediaClient()
    private val ownsClient = injectedClient == null
    private val workers: ExecutorService = Executors.newFixedThreadPool(12) { r ->
        Thread(r, "ijk-http").apply { isDaemon = true }
    }
    private val sockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap())
    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap())
    private val resources = ConcurrentHashMap<String, HttpUrl>()
    private val resourceSeq = AtomicInteger(0)
    private val closed = AtomicBoolean(false)

    private val callerReferer: String?
    private val callerUserAgent: String?
    private val cookies: String?

    init {
        root = HttpUrl.parse(sourceUrl)?.takeIf { it.scheme() == "http" || it.scheme() == "https" }
            ?: throw IllegalArgumentException("不支持的在线播放地址")
        rootName = rootName(root)
        val normalized = HashMap<String, String>()
        for ((key, value) in headers) normalized[key.lowercase()] = value
        callerReferer = normalized["referer"]?.takeIf { it.isNotBlank() }
        callerUserAgent = normalized["user-agent"]?.takeIf { it.isNotBlank() }
        cookies = normalized["cookie"]?.takeIf { it.isNotBlank() }
        server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:" + server.localPort + path
        val thread = Thread({ accept() }, "ijk-http-accept")
        thread.isDaemon = true
        thread.start()
        Logu.d("ijk-http", "回环代理启动 ${root.scheme()}://${root.host()} 类型=$rootName")
    }

    /** 交给 IJK 的本地地址；扩展名只用于让 FFmpeg 正确识别 HLS。 */
    fun url(): String = base + rootName

    private fun accept() {
        try {
            while (!closed.get()) {
                val socket = server.accept()
                if (sockets.size >= 32) {
                    runCatching { socket.close() }
                    continue
                }
                sockets.add(socket)
                if (closed.get()) {
                    runCatching { socket.close() }
                    break
                }
                workers.execute { serve(socket) }
            }
        } catch (e: Exception) {
            if (!closed.get()) Logu.w("ijk-http", "代理监听结束 ${e.javaClass.simpleName}")
        }
    }

    private fun serve(socket: Socket) {
        try {
            BufferedInputStream(socket.getInputStream()).use { input ->
                val out = socket.getOutputStream()
                val requestLine = readLine(input)
                val parts = requestLine.split(" ", limit = 3)
                if (parts.size < 2 || parts[0] != "GET") return
                val target = parts[1].substringBefore('?')
                if (!target.startsWith(path)) return
                val resource = target.substring(path.length)
                if (resource.isEmpty()) return
                var range: String? = null
                var lines = 0
                while (lines < 64) {
                    val line = readLine(input)
                    if (line.isEmpty()) break
                    if (line.regionMatches(0, "Range:", 0, 6, ignoreCase = true)) {
                        range = line.substring(6).trim()
                    }
                    lines++
                }
                val upstream = when {
                    resource == rootName -> root
                    else -> resources[resource]
                }
                if (upstream == null) {
                    write(out, "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    return
                }
                forward(upstream, range, out)
            }
        } catch (ignored: IOException) {
            // IJK 在 seek / release / 切页时会主动断开旧请求，属于正常关闭。
        } catch (e: Exception) {
            if (!closed.get()) Logu.w("ijk-http", "代理请求异常 ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            sockets.remove(socket)
            runCatching { socket.close() }
        }
    }

    private fun readLine(input: InputStream): String {
        val sb = StringBuilder()
        while (sb.length < 4096) {
            val c = input.read()
            if (c == -1) throw IOException("Incomplete HTTP header")
            if (c == '\n'.code) return sb.toString()
            if (c != '\r'.code) sb.append(c.toChar())
        }
        throw IOException("HTTP header too long")
    }

    private inner class Opened(val call: Call, val response: Response) : Closeable {
        override fun close() {
            runCatching { response.close() }
            activeCalls.remove(call)
        }
    }

    private fun buildRequest(url: HttpUrl, range: String?): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
        val referer = callerReferer ?: if (NetWorkUtil.isBilibiliHost(url.host())) "https://www.bilibili.com/" else null
        if (referer != null) builder.header("Referer", referer)
        builder.header("User-Agent", callerUserAgent ?: NetWorkUtil.USER_AGENT_WEB)
        // 凭证按“当前这一跳”的门控重新决定，不能把调用方给的 Cookie 盲跟到重定向目标。
        if (url.isHttps && NetWorkUtil.isBilibiliHost(url.host()) && !cookies.isNullOrBlank()) {
            builder.header("Cookie", cookies)
        }
        if (range != null && RANGE_RE.matches(range)) builder.header("Range", range)
        return builder.build()
    }

    /** 手动跟随最多 5 跳 http/https 重定向；每跳都重新应用请求头门控。 */
    private fun openUpstream(start: HttpUrl, range: String?): Opened? {
        var url = start
        var hops = 0
        while (true) {
            if (closed.get()) return null
            val call = client.newCall(buildRequest(url, range))
            activeCalls.add(call)
            val response = try {
                call.execute()
            } catch (e: IOException) {
                activeCalls.remove(call)
                if (!closed.get()) Logu.w("ijk-http", "上游 ${url.host()} ${e.javaClass.simpleName}")
                return null
            }
            if (closed.get()) {
                runCatching { response.close() }
                activeCalls.remove(call)
                return null
            }
            if (!response.isRedirect) return Opened(call, response)
            val location = response.header("Location")
            val next = if (location != null) url.resolve(location) else null
            runCatching { response.close() }
            activeCalls.remove(call)
            if (next == null || (next.scheme() != "http" && next.scheme() != "https") || hops >= 5) {
                Logu.w("ijk-http", "重定向无法继续 host=${url.host()} code=${response.code()}")
                return null
            }
            url = next
            hops++
        }
    }

    private fun forward(upstream: HttpUrl, range: String?, out: OutputStream) {
        val opened = openUpstream(upstream, range)
        if (opened == null) {
            write(out, "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            return
        }
        val response = opened.response
        try {
            val finalUrl = response.request().url()
            val contentType = response.header("Content-Type")
            if (looksLikePlaylist(finalUrl, contentType, response)) {
                val text = readPlaylistText(response)
                if (text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("#EXTM3U")) {
                    val rewritten = HlsPlaylistRewriter.rewrite(text, finalUrl, base) { target -> register(target) }
                    val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                    write(out, "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                            "Cache-Control: no-store\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                    out.write(bytes)
                    out.flush()
                    return
                }
                // 有些 CDN 用 .m3u8 地址返回错误页：按原始状态和正文交给播放器，别把错误页当播放列表。
                write(out, "HTTP/1.1 ${response.code()} ${reason(response)}\r\nContent-Type: ${safeHeader(contentType ?: "application/octet-stream")}\r\n" +
                        "Content-Length: ${bytesSize(text)}\r\nConnection: close\r\n\r\n")
                out.write(text.toByteArray(StandardCharsets.UTF_8))
                out.flush()
                return
            }

            val body = response.body()
            write(out, "HTTP/1.1 ${response.code()} ${reason(response)}\r\n")
            for (name in FORWARD_RESPONSE_HEADERS) {
                val value = response.header(name) ?: continue
                if (name == "Content-Length" && (body?.contentLength() ?: -1L) < 0) continue
                write(out, "$name: ${safeHeader(value)}\r\n")
            }
            if (body != null && body.contentLength() >= 0 && response.header("Content-Length") == null) {
                write(out, "Content-Length: ${body.contentLength()}\r\n")
            }
            write(out, "Connection: close\r\n\r\n")
            if (body != null) copyPlain(body.byteStream(), out)
            out.flush()
        } finally {
            opened.close()
        }
    }

    private fun looksLikePlaylist(url: HttpUrl, contentType: String?, response: Response): Boolean {
        if (url.encodedPath().endsWith(".m3u8", ignoreCase = true)) return true
        if (contentType != null && (contentType.contains("mpegurl", ignoreCase = true) ||
                    contentType.contains("m3u8", ignoreCase = true))) return true
        return try {
            response.peekBody(7).string().startsWith("#EXTM3U")
        } catch (e: IOException) {
            false
        }
    }

    private fun readPlaylistText(response: Response): String {
        val body = response.body() ?: return ""
        val encoding = response.header("Content-Encoding").orEmpty()
        val raw = body.byteStream()
        val stream = if (encoding.contains("gzip", ignoreCase = true)) GZIPInputStream(raw) else raw
        return stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_PLAYLIST_BYTES) throw IOException("HLS playlist too large")
                out.write(buf, 0, n)
            }
            out.toString(StandardCharsets.UTF_8.name())
        }
    }

    private fun register(target: HttpUrl): String {
        val id = resourceSeq.incrementAndGet()
        val name = "r$id" + extensionSuffix(target)
        resources[name] = target
        return name
    }

    private fun copyPlain(body: InputStream, out: OutputStream) {
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val n = try { body.read(buffer) } catch (e: IOException) { -1 }
            if (n <= 0) break
            out.write(buffer, 0, n)
        }
    }

    private fun write(out: OutputStream, value: String) {
        out.write(value.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun reason(response: Response): String {
        val message = response.message().orEmpty().replace("\r", " ").replace("\n", " ").trim()
        return message.ifEmpty { "OK" }
    }

    private fun safeHeader(value: String): String = value.replace("\r", " ").replace("\n", " ")

    private fun bytesSize(text: String): Int = text.toByteArray(StandardCharsets.UTF_8).size

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server.close() }
        for (socket in sockets) runCatching { socket.close() }
        for (call in activeCalls) runCatching { call.cancel() }
        if (ownsClient) {
            runCatching { client.dispatcher().cancelAll() }
            runCatching { client.dispatcher().executorService().shutdown() }
            runCatching { client.connectionPool().evictAll() }
        }
        workers.shutdownNow()
    }

    companion object {
        private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024
        private val RANGE_RE = Regex("bytes=\\d+-\\d*")
        private val FORWARD_RESPONSE_HEADERS = listOf(
            "Content-Type", "Content-Length", "Content-Range", "Accept-Ranges",
            "Content-Encoding", "ETag", "Last-Modified"
        )
        private val EXT_RE = Regex("[a-z0-9]{1,8}")

        private fun mediaClient(): OkHttpClient = NetWorkUtil.setOkHttpSsl(OkHttpClient.Builder())
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(NetWorkUtil.Inet4Selector())
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        private fun extensionOf(url: HttpUrl): String {
            val last = url.pathSegments().lastOrNull().orEmpty()
            val ext = last.substringAfterLast('.', "").lowercase()
            return if (EXT_RE.matches(ext)) ext else ""
        }

        private fun extensionSuffix(url: HttpUrl): String {
            val ext = extensionOf(url)
            return if (ext.isEmpty()) "" else ".$ext"
        }

        private fun rootName(url: HttpUrl): String {
            val ext = extensionOf(url)
            return when {
                ext == "m3u8" || url.queryParameter("format")?.contains("m3u8", ignoreCase = true) == true -> "index.m3u8"
                ext.isEmpty() -> "media"
                else -> "media.$ext"
            }
        }
    }
}
