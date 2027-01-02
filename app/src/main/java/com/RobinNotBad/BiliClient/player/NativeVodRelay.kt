package com.RobinNotBad.BiliClient.player

import okhttp3.HttpUrl
import java.io.Closeable
import java.io.IOException

/** 区分站内点播与直播、第三方片源、本地文件；是否启用视频解码不影响网络转发。 */
internal fun nativeVodEligible(online: Boolean, live: Boolean, shortMode: Boolean,
                               thirdParty: Boolean, resolving: Boolean, aid: Long, cid: Long): Boolean =
    online && !live && !shortMode && !thirdParty && !resolving && aid > 0 && cid > 0

/** 普通视频保留既有的一次直连回退；听视频不使用直接读取远端的旧路径。 */
// 只接受本次 durl 回包里、指向同一 MP4 文件的官方镜像。不把另一集、画质或独立音轨拼进来。
internal fun trustedMuxedEndpoint(raw: String): HttpUrl? {
    val u = HttpUrl.parse(raw) ?: return null
    val mediaHost = u.host().endsWith(".bilivideo.com") ||
        (u.host().endsWith(".akamaized.net") &&
            com.RobinNotBad.BiliClient.util.NetWorkUtil.isBilibiliHost(u.host()))
    return u.takeIf { mediaHost && it.username().isEmpty() && it.password().isEmpty() &&
        it.fragment() == null && it.port() == if (it.isHttps) 443 else 80 }
}

internal fun muxedPlaybackMirrors(selected: String, returned: List<String>): List<String> {
    val fallback = listOf(selected)
    if (returned.size < 2 || returned.first() != selected) return fallback
    val original = trustedMuxedEndpoint(selected)?.takeIf { it.encodedPath().endsWith(".mp4", true) } ?: return fallback
    val hosts = hashSetOf(original.host())
    val mirrors = arrayListOf(selected)
    for (i in 1 until minOf(returned.size, 24)) {
        val raw = returned[i]
        val u = trustedMuxedEndpoint(raw)?.takeIf { it.encodedPath().endsWith(".mp4", true) } ?: continue
        if (u.encodedPath() != original.encodedPath() || !hosts.add(u.host())) continue
        mirrors.add(raw)
        if (mirrors.size == 3) break
    }
    return mirrors
}

internal enum class MuxedRoute { DIRECT, RELAY_WITH_FALLBACK, RELAY_ONLY }
internal fun muxedRoute(nativeVod: Boolean, audioOnly: Boolean, bypass: Boolean): MuxedRoute = when {
    !nativeVod -> MuxedRoute.DIRECT
    audioOnly -> MuxedRoute.RELAY_ONLY
    bypass -> MuxedRoute.DIRECT
    else -> MuxedRoute.RELAY_WITH_FALLBACK
}

/** 新接入的两条路径只转发安全的上游地址。只改变协议，保留 CDN 签名和路径。 */
internal fun secureVodOrigin(url: String): String = when {
    url.startsWith("https://", true) -> url
    url.startsWith("http://", true) -> "https://" + url.substring(7)
    url.startsWith("//") -> "https:$url"
    else -> throw IOException("不支持的视频来源")
}

/** 直播回环只接官方 HTTPS FLV，不把 HLS 清单、第三方源或明文地址误当成连续 FLV。 */
internal fun canRelayLiveFlv(raw: String): Boolean = HttpUrl.parse(raw)?.let { url ->
    liveFlvHopAllowed(url) && url.encodedPath().endsWith(".flv", ignoreCase = true)
} == true

/** 重定向仍限定 HTTPS 官方直播 CDN，不扩大到通用 B 站域名或非标准端口。 */
internal fun liveFlvHopAllowed(url: HttpUrl): Boolean = url.isHttps && url.port() == 443 &&
    url.host().endsWith(".bilivideo.com") && url.username().isEmpty() && url.password().isEmpty()

/** 一条短视频持有一个转发器，预取地址不建连接；换清晰度、换条和回收使旧回调失效。仅在主线程使用。 */
internal class FeedMediaRelay(private val create: (List<String>, String?) -> DashPlaybackProxy = { urls, cookie ->
    DashPlaybackProxy(urls, emptyList(), 0, cookie, muxed = true)
}) : Closeable {
    private var relay: DashPlaybackProxy? = null
    var generation: Long = 0
        private set

    fun advance(): Long = ++generation

    fun open(url: String, cookie: String?): String = open(listOf(url), cookie)

    fun open(urls: List<String>, cookie: String?): String {
        relay?.close()
        relay = null
        if (urls.isEmpty()) throw IOException("没有可播放线路")
        val next = create(urls.map(::secureVodOrigin), cookie)
        relay = next
        return next.url()
    }

    override fun close() {
        advance()
        relay?.close()
        relay = null
    }
}
