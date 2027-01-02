package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.DashDemandHandoff
import com.RobinNotBad.BiliClient.player.DashDemandRecovery
import com.RobinNotBad.BiliClient.player.DashAudioFollower
import com.RobinNotBad.BiliClient.player.DashPlaybackProxy
import com.RobinNotBad.BiliClient.player.DashPreload
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.DashTracks
import com.RobinNotBad.BiliClient.player.VodRequest
import com.RobinNotBad.BiliClient.player.MuxedRecovery
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/** 用户请求的档位与合流实际提供的档位独立保存，回退时再切换显示值。 */
internal data class VodRouteQuality(val requested: Int, val servedMuxed: Int) {
    val muxedDisplay: Int get() = servedMuxed.takeIf { it > 0 } ?: requested
}

internal class DashRoute(
    val source: VodRequest,
    val original: String,
    val tracks: DashTracks,
    val compat: Boolean = DashPlaybackProxy.needsCompat(),
    var preload: DashPreload? = null
) {
    val demandRecovery = DashDemandRecovery()
}

/** 每个播放器独立持有一路点播。只在主线程更改，异步回调必须校验发起时的代次。 */
internal class VodRoutingState {
    @Volatile var quality = VodRouteQuality(0, 0)
    var route: DashRoute? = null
    var proxy: DashPlaybackProxy? = null
    var owner: IjkMediaPlayer? = null
    var pendingMuxedStart: DashPlaybackProxy? = null
    var audioFollower: DashAudioFollower? = null
    private var lastFallback: QualityFallback? = null

    /** 同一分 P 因重连、拖动或回前台反复准备时只提示一次。 */
    fun shouldNotifyFallback(aid: Long, cid: Long, actual: Int): Boolean {
        val next = if (actual > 0 && actual < quality.requested)
            QualityFallback(aid, cid, quality.requested, actual) else null
        val changed = lastFallback != next
        lastFallback = next
        // 即使关闭提示也记录当前档位；重连仍走原有去重，开关不改变实际播放状态。
        return changed && next != null &&
            SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_ACTUAL_QUALITY_NOTIFY_ENABLE, true)
    }

    private data class QualityFallback(val aid: Long, val cid: Long, val requested: Int, val actual: Int)
    // 同一视频、同一账号、同一请求档内才共享；不能跨分 P、原生播放器重绑误清或重复兜底。
    var muxedRescueAttempt: Pair<VodRequest, String>? = null
    val muxedRecovery = MuxedRecovery()
    val accountGeneration = NetWorkUtil.getAccountGeneration()
    var bypassRelayFor: String? = null
    var heldDemandEof = false
    // 直到当前替换实例准备完成。期间的暂停与最新用户定位不可被恢复开始时的旧快照覆盖。
    var demandHandoff: DashDemandHandoff? = null
    val demandHandoffPending get() = demandHandoff != null
    var pauseOnPrepared = false
    var resolvedUrl: String? = null
    var fetchingUrl: String? = null
    var preparing: IjkMediaPlayer? = null
    var heights: Map<Int, Int> = emptyMap()
    var fetchingTracks = false
    var switchToken = 0
    var prepareToken = 0
    var recoveryToken = 0
    @Volatile var navigationToken = 0

    fun detach() {
        heldDemandEof = false
        owner = null
        pendingMuxedStart = null
        audioFollower = null
        proxy?.close()
        proxy = null
    }

    fun invalidate() {
        demandHandoff = null
        prepareToken++
        switchToken++
        recoveryToken++
        fetchingUrl = null
        preparing = null
        fetchingTracks = false
    }

    fun reset() {
        navigationToken++
        invalidate()
        detach()
        muxedRescueAttempt = null
        muxedRecovery.clear()
        bypassRelayFor = null
        resolvedUrl = null
        heights = emptyMap()
        pauseOnPrepared = false
        route = null
    }
}

/** 只有确认的档位才能作为实际画质。DASH 与合流的档位列表可能不同。 */
internal fun PlayerActivity.actualVodQuality(): Int {
    if (!isOnlineVideo || isLiveMode || isAudioOnlyMode || !isPrepared) return 0
    val route = vodRouting.route
    return if (route != null && vodRouting.owner != null && vodRouting.owner === ijkPlayer) route.tracks.servedQn
        else vodRouting.quality.servedMuxed
}

internal fun includePlayingQuality(names: MutableList<String>, values: MutableList<Int>, actual: Int, height: Int) {
    if (actual <= 0 || actual in values) return
    names.add(0, DashRoutingPolicy.qnName(actual, height))
    values.add(0, actual)
}
