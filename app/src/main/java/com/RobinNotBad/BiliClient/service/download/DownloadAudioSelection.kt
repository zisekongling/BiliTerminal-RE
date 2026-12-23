package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import java.net.URI

/** 仅音频下载保存音轨身份而非 CDN 签名；执行时只取当前 playurl 的同一音轨。 */
object DownloadAudioSelection {
    private const val PREFIX = "dash-audio:"
    @JvmStatic
    fun reference(track: DashAudioStream?): String =
        if (track == null || track.id <= 0) "" else "$PREFIX${track.id}:${track.codecs.orEmpty()}"

    internal data class Selected(val urls: List<String>, val identity: String?)

    internal fun resolve(stored: String?, fresh: DashData?): Selected? {
        if (fresh == null) return null
        val tracks = fresh.audioStreams.orEmpty() + listOfNotNull(fresh.dolbyAudio, fresh.flacAudio)
        val track = when {
            stored.orEmpty().startsWith(PREFIX) -> tracks.firstOrNull { reference(it) == stored }
            stored.isNullOrBlank() -> fresh.bestAudioStream
            else -> {
                // 旧队列记录的是当时自动选中的最佳音轨地址。优先按同一媒体路径找回原轨；
                // CDN 换路径导致认不回时沿用旧入口的“自动最佳”语义，绝不重试旧签名。
                val path = mediaPath(stored)
                tracks.firstOrNull { t -> path != null && urls(t).any { mediaPath(it) == path } }
                    ?: fresh.bestAudioStream
            }
        } ?: return null
        val candidates = urls(track)
        if (candidates.isEmpty()) return null
        // 元数据没有足以区分重新转码的音轨身份时宁可重下，不拿旧前缀拼接。
        return Selected(candidates, reference(track).takeIf { it.isNotEmpty() })
    }

    private fun urls(track: DashAudioStream): List<String> = DownloadUrlCandidates.of(track.baseUrl, track.backupUrl)
    private fun mediaPath(url: String): String? = try {
        URI(url).takeIf { it.host != null }?.rawPath?.takeIf { it.length > 1 }
    } catch (_: Exception) { null }
}
