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
    val preferHevc: Boolean,
    val explicitThreshold: Boolean = true
) {
    val eligible get() = enabled && source.qn > 0 && (!explicitThreshold || source.qn >= threshold)
    fun wantsDash(served: Int, usableMuxed: Boolean) = DashRoutingPolicy.wantsDash(
        source.qn, served, usableMuxed, enabled, threshold, explicitThreshold)
    val speculative get() = wantsDash(source.qn, true)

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
        // 顶层 quality 或菜单 accept_quality 都不能证明实际 Representation。只选择真有音轨的同档。
        val selected = if (eligible) DashRoutingPolicy.pickVideo(data, source.qn, preferHevc)
            ?.takeIf { it.id == source.qn } else null
        val options = video.asSequence().filter { it.id <= 120 }
            .sortedWith(compareByDescending<DashVideoStream> { it.id }.thenByDescending { it.bandwidth })
            .distinctBy { it.id to it.codecid }.map(::pair).toList()
        return DashCatalog(heights, selected?.let(::pair), options)
    }

    companion object {
        fun current(source: VodRequest) = DashRequest(
            source, DashSettings.enabled(), DashSettings.thresholdQn(), DashSettings.preferHevc(),
            DashSettings.hasThresholdOverride()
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

/** 单次播放内的安全拒绝预算。仅主线程修改；后台只用不可变的拒绝快照。 */
internal data class MuxedRecoveryKey(val source: VodRequest, val accountGeneration: Long)

internal class MuxedRecovery {
    private val rejected = mutableMapOf<MuxedRecoveryKey, MutableSet<String>>()
    private val refreshed = mutableSetOf<MuxedRecoveryKey>()
    private val queriedDash = mutableSetOf<MuxedRecoveryKey>()

    fun reject(key: MuxedRecoveryKey, candidates: List<String>) {
        val paths = rejected.getOrPut(key) { mutableSetOf() }
        paths.addAll(candidates.mapNotNull(::originPath))
    }

    fun rejectedSnapshot(key: MuxedRecoveryKey): Set<String> = rejected.entries
        .asSequence().filter { it.key.accountGeneration == key.accountGeneration &&
            it.key.source.copy(qn = 0) == key.source.copy(qn = 0) }
        .flatMap { it.value.asSequence() }.toSet()
    fun hasRejection(key: MuxedRecoveryKey) = key in rejected

    fun beginRefresh(key: MuxedRecoveryKey): Boolean =
        key.source.qn in 1..DashRoutingPolicy.MUXED_MAX_QN && hasRejection(key) && refreshed.add(key)

    fun beginDash(key: MuxedRecoveryKey): Boolean = queriedDash.add(key)

    fun clear() {
        rejected.clear(); refreshed.clear(); queriedDash.clear()
    }

    companion object {
        /** 签名、有效期和追踪查询参数不代表新线路。明文升级后仍按同一地址去重。 */
        private fun originPath(raw: String): String? {
            val uri = runCatching { java.net.URI(if (raw.startsWith("//")) "https:$raw" else raw).normalize() }
                .getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT)
            if (scheme != "https" && scheme != "http" || uri.userInfo != null) return null
            val host = uri.host?.lowercase(java.util.Locale.ROOT) ?: return null
            val port = if (uri.port < 0 || (scheme == "http" && uri.port == 80)) 443 else uri.port
            return "${host.trimEnd('.')}:$port${uri.path?.ifEmpty { "/" } ?: "/"}"
        }

        fun allowed(raw: String, denied: Set<String>): Boolean =
            originPath(raw)?.let { it !in denied } == true

        /** 只接受实际同档完整合流，并剔除所有与此前拒绝等价的地址；不代表网络已验收。 */
        fun exactNewSources(key: MuxedRecoveryKey, served: Int, incomplete: Boolean,
                            candidates: List<String>, denied: Set<String>): List<String> =
            if (served != key.source.qn || incomplete || served !in 1..DashRoutingPolicy.MUXED_MAX_QN)
                emptyList()
            else candidates.filter { allowed(it, denied) }.distinctBy(::originPath)
    }
}
