package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import okhttp3.Response
import java.io.IOException

/** 单个 DownloadService 实例的下载客户端、Range 探测与 GET 组装。 */
internal class DownloadHttpSession {
    /** 下载专用 OkHttpClient 的缓存（每个 Service 实例一份，随批创建随批回收）。 */
    @Volatile
    private var downloadOkHttpClient: okhttp3.OkHttpClient? = null

    val traffic = DownloadTraffic()

    // 空间预检与实际传输在同一任务线程上，只复用一次成功的探测，任务退出即清空。
    private val planned = ThreadLocal<MutableMap<String, Pair<Long, Boolean>>>()

    fun clearProbes() = planned.remove()

    companion object {
        internal const val MAX_REDIRECT_HOPS = 8

        /**
         * 下载专用的重定向拦截器（解决 B 站 CDN 302 跳到未收录域名时原样返回 302 的问题）。
         *
         * 安全边界（对齐审计 S1）：
         * 1. 禁止 HTTPS → HTTP 降级；
         * 2. 跨非 B 站主域跳转时剥离 Cookie 与 Authorization（CDN 鉴权在 URL 查询参数中）；
         * 3. 限制最大跳数 [MAX_REDIRECT_HOPS] 防止重定向环；
         * 4. 每跳先关闭原响应防止连接泄漏；
         * 5. 保留 Range / Referer / User-Agent，确保分片和断点续传不被重置。
         */
        @JvmStatic
        @Throws(IOException::class)
        internal fun followDownloadRedirects(chain: okhttp3.Interceptor.Chain): Response {
            var request = chain.request()
            var hops = 0
            while (true) {
                val response = chain.proceed(request)
                val code = response.code()
                if (!response.isRedirect) return response
                val location = response.header("Location")?.trim()
                if (location.isNullOrEmpty()) return response
                val target = request.url().resolve(location) ?: return response
                if (request.isHttps && !target.isHttps) return response
                if (hops >= MAX_REDIRECT_HOPS) return response

                hops++
                response.close()
                val builder = request.newBuilder().url(target)
                if ((code == 303 && !request.method().equals("HEAD", ignoreCase = true)) ||
                    ((code == 301 || code == 302) &&
                        !request.method().equals("GET", ignoreCase = true) &&
                        !request.method().equals("HEAD", ignoreCase = true))
                ) {
                    builder.method("GET", null)
                        .removeHeader("Transfer-Encoding")
                        .removeHeader("Content-Length")
                        .removeHeader("Content-Type")
                }
                if (!NetWorkUtil.isBilibiliHost(target.host())) {
                    builder.removeHeader("Cookie").removeHeader("Authorization")
                }
                request = builder.build()
            }
        }
    }

    /**
     * 下载专用的 OkHttpClient：在 App 统一客户端（带 Cookie / 手动跟跳 / 登录态保存拦截器）基础上
     * 强制 HTTP/1.1，并在拦截器链首位插入 [followDownloadRedirects] 处理 CDN 302。
     *
     * 原因：分片下载是"多条并发请求"，而 h2 会把它们复用进同一条 TCP 连接、共享一个连接窗口，
     * 单条连接的吞吐成为上限。实测同一个 B 站 CDN 直链（51.97MB）：
     * 5 条 h1.1 连接聚合约 10.4MB/s，5 条 h2 流共用一条连接只有约 4.9MB/s，差一倍。
     * 下载只关心吞吐，不需要 h2 的多路复用；多个 TCP 连接也避免了"一条流卡住拖累整条连接"。
     */
    @Synchronized
    fun downloadClient(): okhttp3.OkHttpClient {
        downloadOkHttpClient?.let { return it }
        val builder = NetWorkUtil.getOkHttpInstance().newBuilder()
            .followRedirects(false)
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
        // 放在 NetWorkUtil.followRedirects 之前，避免 CDN 302 被白名单挡回直接暴露为 HTTP 302。
        builder.interceptors().add(0, okhttp3.Interceptor { chain -> followDownloadRedirects(chain) })
        builder.addInterceptor { chain ->
            chain.proceed(chain.request()).also {
                traffic.observe(it.code(), it.header("Retry-After"))
            }
        }
        val built = builder.build()
        downloadOkHttpClient = built
        return built
    }

    /**
     * 探测一条任务要下多少字节（视频流 + 音频流），作为整条进度条的分母。
     *
     * 探测只用于**显示**：失败返回 -1，进度退回按阶段权重摊派的老算法，不影响能不能下载。
     * DASH 要求两条流都探到才相加 —— 只探到一条会让分母偏小，进度条先冲到 100% 再卡住。
     */
    fun probeSectionBytes(videoUrls: List<String>, audioUrls: List<String>,
                                  useDash: Boolean, isAudioOnly: Boolean): Long {
        val videoUrl = videoUrls.firstOrNull().orEmpty()
        val audioUrl = audioUrls.firstOrNull().orEmpty()
        return when {
            isAudioOnly -> probeContentLength(audioUrl)
            useDash -> {
                val videoSize = probeContentLength(videoUrl)
                val audioSize = probeContentLength(audioUrl)
                if (videoSize > 0 && audioSize > 0) videoSize + audioSize else -1L
            }
            else -> probeContentLength(videoUrl)
        }
    }

    /**
     * 探一条流的总长与「服务端认不认 Range」：返回 `Pair(总长, 支持 Range)`，探不到就是 `Pair(-1, false)`。
     *
     * **为什么不用 HEAD**：B 站 CDN 的两条线都不认 HEAD —— 主线路（akamai）回 **403**、
     * 备用线路（bilivideo）回 **567**，同一个 URL 换成带 Range 的 GET 立刻 206 正常出字节
     * （实测口径见 docs/architecture-map.md 的下载坑点一节）。HEAD 探不到就被当成「不知道长度、
     * 不支持 Range」，于是每条流都退化成单连接，分片从来没启用过。
     *
     * 这里改用 `Range: bytes=0-0`：只取 1 字节，206 + `Content-Range` 一次给出总长，同时证明 Range 可用。
     * 回 200 说明服务端忽略 Range（此时 `Content-Length` 就是总长，按不支持 Range 处理）。
     */
    fun probeRange(url: String): Pair<Long, Boolean> {
        if (url.isEmpty() || traffic.remainingMs() > 0) return Pair(-1L, false)
        planned.get()?.remove(url)?.let { return it }
        // 单独加 callTimeout：连上了却一直不给响应时，OkHttp 的 connect/read 超时管不住，
        // 而这一步挡在"开始下载"前面，挂住就是用户点了下载后一直没反应。
        val client = downloadClient().newBuilder()
            .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        try {
            client.newCall(buildGetRequest(url, NetWorkUtil.webHeaders, "bytes=0-0")).execute().use { res ->
                if (res.code() == 206) {
                    val total = contentRangeTotal(res)
                    // 206 的 Content-Length 只是探测块长度，绝不能拿它当整份文件大小。
                    return if (SegmentDownloadPolicy.matches(res.header("Content-Range"), 0, 0, total,
                            res.body()?.contentLength() ?: -1L)) Pair(total, true) else Pair(-1L, false)
                }
                if (res.isSuccessful) {
                    val len = res.header("Content-Length")?.toLongOrNull() ?: 0L
                    if (len > 0) return Pair(len, false)
                }
            }
        } catch (e: Exception) {
            Logu.d("DownloadService", "Range 探测失败：${e.message}")
        }
        return Pair(-1L, false)
    }

    /** 探单个文件的总字节数；探不到返回 -1（只用于进度条分母，失败不影响能不能下载）。 */
    private fun probeContentLength(url: String): Long {
        val result = probeRange(url)
        if (result.first > 0) {
            val cache = planned.get() ?: mutableMapOf<String, Pair<Long, Boolean>>().also { planned.set(it) }
            cache[url] = result
        }
        return result.first
    }

    /**
     * 发一次下载 GET，并**尽量总是带上 Range**（上界写死成文件末尾，见 [DownloadRangeSpec]）。
     *
     * 裸 GET（不带 Range）会被 B 站 CDN 拒成错误页：主线路 akamai 回 403、备用线路 bilivideo 回 567，
     * 而同一个 URL 只要带上「上界 ≤ 文件末尾」的 Range 就 206 正常出字节 —— 这正是
     * 「下载出错：服务器返回 HTTP 567」的成因。调用方负责关闭返回的响应。
     */
    @Throws(IOException::class)
    fun executeGet(
        url: String, client: okhttp3.OkHttpClient, headers: ArrayList<String>,
        rangeFrom: Long, totalSize: Long
    ): Response {
        val range = DownloadRangeSpec.headerFor(rangeFrom, totalSize)
        return client.newCall(buildGetRequest(url, headers, range)).execute()
    }

    /** 组一个带公共请求头（可选带 Range）的 GET；探测与正式下载共用同一套头。 */
    private fun buildGetRequest(url: String, headers: ArrayList<String>, range: String?): okhttp3.Request {
        val builder = okhttp3.Request.Builder().url(url).get()
        var i = 0
        while (i < headers.size) {
            builder.addHeader(headers[i], headers[i + 1])
            i += 2
        }
        if (range != null) builder.header("Range", range)
        return builder.build()
    }

    /** 从 `Content-Range: bytes 100-299/300` 里取整份文件的总长；取不到返回 -1。 */
    fun contentRangeTotal(response: Response): Long {
        val header = response.header("Content-Range") ?: return -1L
        val slash = header.lastIndexOf('/')
        if (slash < 0 || slash == header.length - 1) return -1L
        return header.substring(slash + 1).trim().toLongOrNull() ?: -1L
    }
}
