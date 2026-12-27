package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.DashData
import com.RobinNotBad.BiliClient.model.DashVideoStream
import com.RobinNotBad.BiliClient.model.PlayerData

/** 取流前固定分 P、登录账号和番剧参数，后台任务不再读取播放器正在切换的字段。 */
internal data class VodRequest(
    val aid: Long,
    val cid: Long,
    val mid: Long,
    val qn: Int,
    val epid: Long = 0,
    val seasonId: Long = 0,
    val seasonType: Int = 0,
    val pgc: Boolean = epid > 0
) {
    fun playerData() = PlayerData().also {
        it.aid = aid
        it.cid = cid
        it.mid = mid
        it.qn = qn
        if (pgc) {
            it.type = PlayerData.TYPE_BANGUMI
            it.epid = epid
            it.seasonId = seasonId
            it.seasonType = seasonType
        }
    }

    companion object {
        fun from(data: PlayerData) = VodRequest(
            data.aid, data.cid, data.mid, data.qn, data.epid, data.seasonId, data.seasonType,
            data.isBangumi || data.epid > 0
        )
    }
}

internal data class DashRequest(
    val source: VodRequest,
    val enabled: Boolean,
    val threshold: Int,
    val preferHevc: Boolean
) {
    val eligible get() = DashRoutingPolicy.useDash(source.qn, enabled, threshold)

    /** 点播只读取轨道信息，绝不把纯视频地址写回合流兜底数据。 */
    fun fetch(): DashCatalog = select(PlayerApi.getNativeVodDash(source.playerData()))

    fun select(data: DashData?): DashCatalog {
        if (data == null) return DashCatalog()
        val video = data.videoStreams.orEmpty().filter(DashRoutingPolicy::playableVideo)
        val heights = video.associate { it.id to it.height }
        val audio = DashRoutingPolicy.pickAudio(data) ?: return DashCatalog(heights)
        val audios = DashRoutingPolicy.candidates(audio.baseUrl, audio.backupUrl)
        fun pair(stream: DashVideoStream) = DashTracks(
            DashRoutingPolicy.candidates(stream.baseUrl, stream.backupUrl), audios,
            data.duration * 1000L, stream.id, stream.codecid, stream.height, stream.width
        )
        val selected = DashRoutingPolicy.pickDashVideo(data, source.qn, preferHevc, enabled, threshold)
        val options = video.asSequence().filter { it.id <= 120 }
            .sortedWith(compareByDescending<DashVideoStream> { it.id }.thenByDescending { it.bandwidth })
            .distinctBy { it.id to it.codecid }.map(::pair).toList()
        return DashCatalog(heights, selected?.let(::pair), options)
    }

    companion object {
        fun current(source: VodRequest) = DashRequest(
            source, DashSettings.enabled(), DashSettings.thresholdQn(), DashSettings.preferHevc()
        )
    }
}

internal class DashCatalog(
    val heights: Map<Int, Int> = emptyMap(),
    val selected: DashTracks? = null,
    val options: List<DashTracks> = emptyList()
)

/** 地址只属于本次轨道，日志仅展示清晰度和编码。 */
internal class DashTracks(
    val videos: List<String>,
    val audios: List<String>,
    val durationMs: Long,
    val servedQn: Int,
    val videoCodecId: Int,
    val height: Int,
    val width: Int
) {
    val label = DashRoutingPolicy.qnName(servedQn, height) + if (videoCodecId == 12) " HEVC" else " AVC"
}
