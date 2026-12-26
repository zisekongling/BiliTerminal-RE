package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.DashAudioFollower
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy

/** Muxed MP4 and DASH are separate playurl responses: never use one container's cap to gate the other. */
internal data class VodRouteQuality(val requested: Int, val servedMuxed: Int) {
    val muxedDisplay: Int get() = servedMuxed.takeIf { it > 0 } ?: requested
}

internal class VodRoutingState {
    var audioFollower: DashAudioFollower? = null
    @Volatile var quality = VodRouteQuality(0, 0)
    private var lastFallback: QualityFallback? = null

    /** 同一分 P 因重连、拖动或回前台反复准备时只提示一次。 */
    fun shouldNotifyFallback(aid: Long, cid: Long, actual: Int): Boolean {
        val next = if (actual > 0 && actual < quality.requested)
            QualityFallback(aid, cid, quality.requested, actual) else null
        val changed = lastFallback != next
        lastFallback = next
        return changed && next != null
    }

    private data class QualityFallback(val aid: Long, val cid: Long, val requested: Int, val actual: Int)
    var switchToken = 0
    var bypassRelayFor: String? = null
}

/** 只有确认的档位才能作为实际画质。DASH 与合流的档位列表可能不同。 */
internal fun PlayerActivity.actualVodQuality(): Int {
    if (!isOnlineVideo || isLiveMode || isAudioOnlyMode || !isPrepared) return 0
    return if (pairPlayer != null && pairPlayer === ijkPlayer) debugPair?.servedQn ?: 0
        else vodRouting.quality.servedMuxed
}

internal fun includePlayingQuality(names: MutableList<String>, values: MutableList<Int>, actual: Int, height: Int) {
    if (actual <= 0 || actual in values) return
    names.add(0, DashRoutingPolicy.qnName(actual, height))
    values.add(0, actual)
}
