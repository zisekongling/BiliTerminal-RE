package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.DashDemandRecovery
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRequest
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.DashSelection
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.player.VodRequest
import com.RobinNotBad.BiliClient.player.nativeVodEligible
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.TerminalDialog
import tv.danmaku.ijk.media.player.IjkMediaPlayer

internal fun PlayerActivity.dashVod() = nativeVod() && !isAudioOnlyMode

internal fun PlayerActivity.nativeVod() = nativeVodEligible(isOnlineVideo, isLiveMode, isShortVideoMode,
    thirdPartyDanmaku, waitingThirdPartySource, aid, cid)

/** 调试用：普通 UGC 在线点播（不含番剧，性能板/调试数据里的历史口径只统计投稿视频）。 */
internal fun PlayerActivity.debugVod() = dashVod() && !isPgcPlayback()

internal fun PlayerActivity.vodRequest(qn: Int = vodRouting.quality.requested) =
    VodRequest(aid, cid, mid, qn, epid, seasonId, seasonType, isPgcPlayback())

internal val PlayerActivity.usesDashWindow: Boolean
    get() = !isAudioOnlyMode && vodRouting.owner != null && vodRouting.owner === ijkPlayer &&
        vodRouting.route?.compat == true

internal val PlayerActivity.dashStartMs: Long
    get() = if (usesDashWindow) vodRouting.proxy?.timelineStartMs ?: 0L else 0L

internal fun PlayerActivity.restartDashWindow(targetMs: Long, play: Boolean = isPlaying): Boolean {
    if (!usesDashWindow || !isPrepared) return false
    val route = vodRouting.route ?: return false
    val target = targetMs.coerceIn(0L, (video_all - 1L).coerceAtLeast(0L))
    playUrlOnUi(route.original, null, "DASH 定位", route, resume = target, pause = !play)
    return true
}

/** 完播、暂停后续播、显式跳转共用同一判据；在记录完播或 start 旧解码器之前调用。 */
internal fun PlayerActivity.handleDashDemandGap(play: Boolean, explicit: Long? = null): Boolean {
    val owner = ijkPlayer ?: return false
    val route = vodRouting.route ?: return false
    if (owner !== vodRouting.owner || isFinishing || destroyed) return false
    if (!vodRouting.heldDemandEof && vodRouting.proxy?.demandInterrupted() != true) return false
    // 旧 IJK 到 EOF 可能把 native 时钟归零。手动 seek 的落点（包含 0）优先于旧读数。
    val sampled = if (!isPlaying) video_now.toLong() else
        maxOf(video_now.toLong(), runCatching { owner.currentPosition + dashStartMs }.getOrDefault(0L))
    val landing = intendedSeekTargetMs.takeIf {
        it >= 0 && android.os.SystemClock.elapsedRealtime() <= seekSettleUntilMs
    }?.toLong()
    val plan = route.demandRecovery.plan(true, play, explicit, landing ?: sampled, video_all)
    when (plan.action) {
        DashDemandRecovery.Action.NORMAL -> return false
        DashDemandRecovery.Action.HOLD -> {
            // 即便并发补读随后到齐，旧内核已经交付 EOF；恢复时不可只 start 它。
            vodRouting.heldDemandEof = true
            return true
        }
        DashDemandRecovery.Action.REOPEN, DashDemandRecovery.Action.FALLBACK -> {
            val retry = plan.action == DashDemandRecovery.Action.REOPEN
            finishWatching = false
            playUrlOnUi(route.original, null, if (retry) "DASH 需求断流续播" else "DASH 需求断流回退合流",
                route = route.takeIf { retry }, resolved = true, resume = plan.position, pause = !play,
                awaitOldRelease = true)
            return true
        }
    }
}

internal fun PlayerActivity.rendererName(mp: IjkMediaPlayer): String = when (mp.getReBiliRenderer()) {
    1 -> "Vulkan"
    2 -> "ES2"
    3 -> "ES3"
    4 -> "硬解直出"
    5 -> "原生窗口"
    // 旧 IJK 没有渲染后端属性，显示实际绑定的视图类型。
    else -> when {
        textureView != null -> "TextureView"
        surfaceView != null -> "SurfaceView"
        else -> getString(R.string.player_perf_unknown)
    }
}

internal fun PlayerActivity.playPathName(mp: IjkMediaPlayer): String {
    if (mp === vodRouting.owner) return "DASH " + vodRouting.route?.tracks?.label.orEmpty()
    return if (debugVod()) "合流 Q$currentQuality" else "IJK"
}

internal fun PlayerActivity.switchRenderer(mp: IjkMediaPlayer, mode: Int) {
    if (ijkPlayer !== mp) return
    val ok = runCatching { mp.setReBiliRenderer(mode) }.isSuccess
    if (!ok) { noticeStats("切换渲染失败"); return }
    Logu.w("播放", "DASH>渲染切到 ${rendererName(mp)}（请求 mode=$mode）")
    board?.setExpanded(true)
    noticeStats("渲染：${when (mode) { 1 -> "Vulkan"; 3 -> "ES3"; 2 -> "ES2"; else -> mode.toString() }}（下一帧生效）")
}


internal fun PlayerActivity.retryDashOrReturnToMuxed(reason: String) {
    val route = vodRouting.route ?: return
    if (route.compat || isAudioOnlyMode) {
        returnToMuxed(reason)
        return
    }
    Logu.w("播放", "DASH>尝试双轨兼容清单 ${route.tracks.label}")
    val compat = DashRoute(route.source, route.original, route.tracks, compat = true)
    playUrlOnUi(route.original, null, "DASH 兼容", compat)
}

internal fun PlayerActivity.returnToMuxed(reason: String) {
    val route = vodRouting.route ?: return
    streamInfo = reason
    if (reason.isNotBlank()) noticeStats(reason)
    playUrlOnUi(route.original, null, "合流", resolved = true)
}

/** 清单请求只接收发起时固定的参数，完成后由主线程决定是否接入。 */
internal fun resolveDash(request: DashRequest): DashSelection? {
    if (!request.eligible) return null
    return try {
        DashPreloadManager.resolve(request)
    } catch (e: Exception) {
        Logu.w("播放", "DASH>取流失败 ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}")
        null
    }
}

internal fun PlayerActivity.selectDash(
    request: DashRequest, url: String, selection: DashSelection?
): DashRoute? {
    val catalog = selection?.catalog ?: return null
    if (catalog.heights.isNotEmpty()) vodRouting.heights = catalog.heights
    val tracks = catalog.selected ?: return null
    if (request != DashRequest.current(request.source)) return null
    return DashRoute(request.source, url, tracks, preload = selection.preload)
}

/** 同一播放器重绑显示面时不重复探测，旧实例、旧分 P 和过期回调都不能接管新实例。 */
internal fun PlayerActivity.awaitDash(url: String): Boolean {
    val player = ijkPlayer ?: return false
    if (!nativeVod() || vodRouting.resolvedUrl == url) return false
    if (vodRouting.fetchingUrl == url && vodRouting.preparing === player) return true
    val request = DashRequest.current(vodRequest())
    if (!request.eligible) return false
    val token = ++vodRouting.prepareToken
    vodRouting.fetchingUrl = url
    vodRouting.preparing = player
    CenterThreadPool.run {
        val selection = resolveDash(request)
        runOnUiThread {
            if (destroyed || isFinishing || token != vodRouting.prepareToken) return@runOnUiThread
            vodRouting.fetchingUrl = null
            vodRouting.preparing = null
            if (ijkPlayer !== player || video_url != url || request.source != vodRequest()) return@runOnUiThread
            val route = selectDash(request, url, selection)
            vodRouting.route = route
            vodRouting.resolvedUrl = url
            currentQuality = route?.tracks?.servedQn ?: vodRouting.quality.muxedDisplay
            MPPrepare(url)
        }
    }
    return true
}

internal fun PlayerActivity.fetchPairs(original: String, before: IjkMediaPlayer) {
    val request = DashRequest.current(vodRequest(120))
    val token = ++vodRouting.switchToken
    fun valid() = !destroyed && !isFinishing && debugVod() && before === ijkPlayer &&
        original == video_url && request.source == vodRequest(120) && token == vodRouting.switchToken
    vodRouting.fetchingTracks = true
    board?.refresh()
    CenterThreadPool.run {
        val catalog = runCatching { request.fetch() }.getOrNull()
        runOnUiThread {
            if (token != vodRouting.switchToken) return@runOnUiThread
            vodRouting.fetchingTracks = false
            if (!valid()) return@runOnUiThread
            board?.refresh()
            if (catalog == null || catalog.options.isEmpty()) {
                noticeStats(getString(R.string.player_dash_empty))
                return@runOnUiThread
            }
            val options = catalog.options
            TerminalDialog.menu(this, title = getString(R.string.player_dash_choose),
                items = options.map { it.label }) { n ->
                if (!valid()) return@menu
                streamInfo = ""
                vodRouting.heights = catalog.heights
                val tracks = options[n]
                val route = DashRoute(request.source.copy(qn = tracks.servedQn), original, tracks)
                playUrlOnUi(original, null, "手动切流", route)
            }.show()
        }
    }
}

internal fun PlayerActivity.resetDashState() = vodRouting.reset()

internal fun PlayerActivity.resolveSupportedQuality(target: Int): Int {
    val known = vodRouting.heights.keys
    if (known.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, known.toList())
    if (DashRoutingPolicy.useDash(target, DashSettings.enabled(), DashSettings.thresholdQn())) return target
    return DashRoutingPolicy.resolveQn(target, qnValueList?.toList().orEmpty())
}
