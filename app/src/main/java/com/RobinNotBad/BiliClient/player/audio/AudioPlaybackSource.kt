package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import java.io.Closeable
import java.io.IOException
import okhttp3.HttpUrl

/** 听歌服务的一次起播/换线拥有一个转发器。本地与已缓存文件不创建套接字。 */
internal class AudioPlaybackSource(
    private val create: (String, String?) -> DashPlaybackProxy = { url, cookies ->
        DashPlaybackProxy(emptyList(), listOf(url), 0L, cookies)
    }
) : Closeable {
    private var relay: DashPlaybackProxy? = null

    fun open(source: String, local: Boolean, cookies: () -> String?): String {
        close()
        if (local) return source
        val upstream = HttpUrl.parse(normalizeAudioCdnUrl(source))
            ?: throw IOException("没有可用的音频地址")
        val next = create(upstream.toString(), cookies())
        relay = next
        return next.audioUrl()
    }

    override fun close() {
        relay?.close()
        relay = null
    }
}
