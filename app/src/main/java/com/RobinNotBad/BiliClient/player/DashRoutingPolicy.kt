package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DashAudioStream
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream

/**
 * DASH 选流规则（纯函数，便于单测）。
 *
 * 口径（用户 26.12.16 定的）：
 * - 普通 1080P 及以下：完整同档合流优先，其次同档 DASH；
 * - 高帧率及更高档位用 DASH；显式禁用与用户设置的门槛仍优先。
 *
 * 另外这里收拢「用户选的清晰度这一条视频没有」时的就近回退：以前把不存在的 qn 原样丢给取流，
 * 服务端返回空地址，播放器就报 -10000。
 */
object DashRoutingPolicy {

    /** 走 DASH 的最低清晰度：80 = 1080P。 */
    const val DASH_MIN_QN = 80

    /** 允许向合流接口请求到普通 1080P；返回档位和完整性仍须核实。 */
    const val MUXED_MAX_QN = 80

    data class DecoderOptions(val frameDrop: Long, val mediaCodecSync: Long, val followVideo: Boolean = false)

    /** Z10 的同步硬解在 60 帧下会逐渐落后，32 位 AVC 尝试分线程送入和取出数据。 */
    fun decoderOptions(
        servedQn: Int, videoCodecId: Int, requestHardware: Boolean, is32Bit: Boolean
    ): DecoderOptions? {
        if (servedQn != QualityAccessPolicy.QN_1080P60) return null
        if (!requestHardware) return DecoderOptions(frameDrop = 1L, mediaCodecSync = 0L)
        if (is32Bit && videoCodecId == 7) {
            // 准备阶段配置音频主时钟下的追帧。ARMv7 另有送解前筛帧，
            // 启用后将解码输出端的连续早丢上限降至 1 帧。
            return DecoderOptions(frameDrop = 3L, mediaCodecSync = 0L, followVideo = true)
        }
        return DecoderOptions(frameDrop = 0L, mediaCodecSync = 1L)
    }

    @JvmStatic
    fun muxedRequestQn(requested: Int): Int = minOf(requested, MUXED_MAX_QN)

    /** 内部占位符：该点播没有可作为完整视频的 MP4，仅能解析经过授权的双轨清单。 */
    const val DASH_ONLY_SOURCE = "rebili:dash-only"

    @JvmStatic
    fun completeMuxed(format: String?, segmentCount: Int, url: String?): Boolean {
        if (segmentCount != 1 || url.isNullOrBlank()) return false
        val name = format.orEmpty().trim()
        return if (name.isNotEmpty()) name.startsWith("mp4", ignoreCase = true)
        else url.substringBefore('?').substringBefore('#').endsWith(".mp4", ignoreCase = true)
    }

    /** 手动设过的起用门槛、总开关与远端熔断优先；默认策略只在同档完整合流不可用时补 DASH。 */
    fun wantsDash(requested: Int, served: Int, usableMuxed: Boolean, enabled: Boolean, threshold: Int,
                  explicitThreshold: Boolean): Boolean {
        if (!enabled || requested <= 0) return false
        if (explicitThreshold) return requested >= threshold
        return requested > MUXED_MAX_QN || !usableMuxed || served != requested
    }

    /**
     * 播放器报完播时，位置是否仍明显停在片尾之前。
     *
     * 兼容 DASH 把定位换算成「从目标附近的分片起播」，旧内核会在刚打开清单或定位后
     * 提前回调完成；真实播完的位置接近总时长。判据只看播放器时钟，不依赖会被正常采样
     * 清除的待落地 seek 目标，留一秒容差吸收关键帧和时长取整误差。
     */
    fun endedPrematurely(positionMs: Long, durationMs: Int): Boolean =
        durationMs > 0 && positionMs >= 0 && positionMs + 1000L < durationMs.toLong()

    /** 某清晰度是否该走 DASH。 */
    fun useDash(qn: Int, enabled: Boolean, thresholdQn: Int = DASH_MIN_QN): Boolean =
        enabled && qn > 0 && qn >= thresholdQn

    /**
     * 在可用清晰度里挑离目标最近的一档。
     *
     * 差值小者优先；差值相同取较低的一档（省流量、兼容性也更好）。
     * 列表为空返回 null（调用方自己决定怎么兜底）。
     */
    fun nearestQn(target: Int, available: List<Int>): Int? {
        if (available.isEmpty()) return null
        return available.minWithOrNull(compareBy<Int> { kotlin.math.abs(it - target) }.thenBy { it })
    }

    /**
     * 解析用户要的清晰度：在可用列表里就原样用，不在就回退到最近的一档。
     *
     * 可用列表为空（还没取到）时原样返回 target，不做猜测。
     */
    fun resolveQn(target: Int, available: List<Int>): Int {
        if (available.isEmpty()) return target
        if (target > 0 && available.contains(target)) return target
        return nearestQn(if (target > 0) target else available.maxOrNull()!!, available) ?: target
    }

    fun playableVideo(stream: DashVideoStream) =
        (stream.codecid == 7 || stream.codecid == 12) && candidates(stream.baseUrl, stream.backupUrl).isNotEmpty()

    /** 视频流候选：只留 https 的 AVC(7)/HEVC(12)，同清晰度里按编码偏好再按码率挑。 */
    fun pickVideo(dash: DashData, qn: Int, preferHevc: Boolean): DashVideoStream? {
        val all = dash.videoStreams.orEmpty().filter(::playableVideo)
        if (all.isEmpty()) return null
        val target = if (all.any { it.id == qn }) qn else nearestQn(qn, all.map { it.id }.distinct()) ?: return null
        return all.filter { it.id == target }.sortedWith(
            compareBy<DashVideoStream> { if (preferHevc) (if (it.codecid == 12) 0 else 1) else (if (it.codecid == 7) 0 else 1) }
                .thenByDescending { it.bandwidth }
        ).firstOrNull()
    }

    /**
     * 挑一条真正可以走 DASH 的视频流：先按请求档位选出实际能播的档位，再校验 DASH 门槛。
     *
     * 请求 1080P 不代表服务端真的给 1080P：稿件最高只有 720P、账号权限被下调、或者
     * DASH 列表里缺这一档时，[pickVideo] 会就近命中 64/32 等低档。按约定这类实际档位
     * 必须退回合流 MP4，不能把 720P 及以下的流当作达标档位送进 DASH 路径（用户反馈该档位报 -10000）。
     * 返回 null 表示没有可用的 DASH 视频流，调用方保持合流。
     */
    fun pickDashVideo(
        dash: DashData,
        qn: Int,
        preferHevc: Boolean,
        enabled: Boolean,
        thresholdQn: Int
    ): DashVideoStream? {
        // 请求档位本身就在门槛下（用户选了 720P 及以下）时，即使列表里只有更高的流也不去凑 DASH。
        if (!useDash(qn, enabled, thresholdQn)) return null
        val video = pickVideo(dash, qn, preferHevc) ?: return null
        return video.takeIf { useDash(it.id, enabled, thresholdQn) }
    }

    /** 音频流：优先最高码率的 mp4a（AAC）。 */
    fun pickAudio(dash: DashData): DashAudioStream? =
        dash.audioStreams.orEmpty()
            .filter { it.codecs.orEmpty().startsWith("mp4a") && candidates(it.baseUrl, it.backupUrl).isNotEmpty() }
            .maxByOrNull { it.bandwidth }

    /** 主地址 + backupUrl 去重后的候选列表（保持顺序：主地址在前）。 */
    fun candidates(primary: String?, backup: List<String>?): List<String> {
        val out = LinkedHashSet<String>()
        (listOfNotNull(primary) + backup.orEmpty()).forEach {
            if (it.startsWith("https://", ignoreCase = true)) out.add(it)
        }
        return out.toList()
    }

    /** DASH 的真实轨道清单不包含仅以合流交付的档位；只并入实际交付过的合流，不提升菜单声明为实测。 */
    fun confirmedQualities(dash: Collection<Int>, muxed: Int): List<Int> =
        if (dash.isEmpty()) emptyList() else (dash + muxed).filter { it > 0 }.distinct().sortedDescending()

    /** 清晰度显示名：B 站 qn 的口径。 */
    fun qnName(qn: Int, height: Int = 0): String = when (qn) {
        127 -> "8K"
        126 -> "杜比视界"
        125 -> "HDR"
        120 -> "4K"
        116 -> "1080P60"
        112 -> "1080P+"
        80 -> "1080P"
        64 -> "720P"
        32 -> "480P"
        16 -> "360P"
        else -> if (height > 0) "${height}P" else "Q$qn"
    }
}
