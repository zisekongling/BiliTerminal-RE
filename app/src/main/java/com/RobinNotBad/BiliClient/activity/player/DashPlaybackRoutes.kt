package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.api.PlayerApi
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.player.DashPreload
import com.RobinNotBad.BiliClient.player.DashPreloadManager
import com.RobinNotBad.BiliClient.player.DashRoutingPolicy
import com.RobinNotBad.BiliClient.player.nativeVodEligible
import com.RobinNotBad.BiliClient.player.DashSettings
import com.RobinNotBad.BiliClient.util.Logu
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/**
 * 普通播放器的 DASH 自动选流、切档位与性能板相关的成员函数。
 * 与 PlayerActivity 同包，只读写其 internal 状态；拆分是为了让 PlayerActivity.kt 保持在 2,000 行预算内。
 */

/**
 * 能走 DASH 自动选流的在线点播（含番剧/影视）。
 * 26.12.17：番剧/电影的高清档位（1080P 及以上）现在也走 PGC DASH，不再被排除在外。
 */
internal fun PlayerActivity.dashVod() = nativeVod() && !isAudioOnlyMode

internal fun PlayerActivity.nativeVod() = nativeVodEligible(isOnlineVideo, isLiveMode, isShortVideoMode,
    thirdPartyDanmaku, waitingThirdPartySource, aid, cid)

/** 调试用：普通 UGC 在线点播（不含番剧，性能板/调试数据里的历史口径只统计投稿视频）。 */
internal fun PlayerActivity.debugVod() = dashVod() && !isPgcPlayback()

internal val PlayerActivity.usesDashWindow: Boolean
    get() = pairPlayer != null && pairPlayer === ijkPlayer && debugPair?.compat == true

internal val PlayerActivity.dashStartMs: Long
    get() = if (usesDashWindow) dashProxy?.timelineStartMs ?: 0L else 0L

/** 旧内核对分片清单直接 seek 会误报结束。沿用已选轨道，从目标分片重新打开。 */
internal fun PlayerActivity.restartDashWindow(targetMs: Long, play: Boolean = isPlaying): Boolean {
    if (!usesDashWindow || !isPrepared) return false
    val pair = debugPair ?: return false
    val target = targetMs.coerceIn(0L, (video_all - 1L).coerceAtLeast(0L))
    pendingInternalResumeMs = target
    debugPair = pair.copy(pauseAfterSeek = !play)
    pairPlayer = null
    dashRouteUrl = pair.original
    playUrlOnUi(pair.original, null, "DASH", target)
    return true
}

internal fun PlayerActivity.rendererName(mp: IjkMediaPlayer): String = when (mp.getReBiliRenderer()) {
    1 -> "Vulkan"; 2 -> "ES2"; 3 -> "ES3"; 4 -> "硬解直出"; 5 -> "原生窗口"; else -> "未知"
}

internal fun PlayerActivity.playPathName(mp: IjkMediaPlayer): String {
    if (mp === pairPlayer) return "DASH " + debugPair?.label.orEmpty()
    return if (debugVod()) "合流 Q$currentQuality" else "IJK"
}

internal fun PlayerActivity.switchRenderer(mp: IjkMediaPlayer, mode: Int) {
    if (ijkPlayer !== mp) return
    val ok = runCatching { mp.setReBiliRenderer(mode) }.isSuccess
    if (!ok) { noticeStats("切换渲染失败"); return }
    Logu.w("播放", "DASH>渲染切到 ${rendererName(mp)}（请求 mode=$mode）")
    expandedStats = true
    refreshStats()
    noticeStats("渲染：${when (mode) { 1 -> "Vulkan"; 3 -> "ES3"; 2 -> "ES2"; else -> mode.toString() }}（下一帧生效）")
}

/** MPD 失败时使用同一对高清轨道重试一次。兼容路径已试过才回退合流。 */
internal fun PlayerActivity.retryDashOrReturnToMuxed(reason: String) {
    val pair = debugPair ?: return
    if (pair.compat) {
        returnToMuxed(reason)
        return
    }
    Logu.w("播放", "DASH>MPD 未能播放，尝试双轨兼容清单 ${pair.label}")
    debugPair = pair.copy(compat = true)
    pairPlayer = null
    dashRouteUrl = pair.original
    if (isPrepared) pendingInternalResumeMs = video_now.toLong()
    playUrlOnUi(pair.original, null, "DASH", if (isPrepared) video_now.toLong() else progress_history)
}

internal fun PlayerActivity.returnToMuxed(reason: String) {
    val pair = debugPair ?: return
    debugPair = null
    pairPlayer = null
    dashRouteUrl = pair.original // 本地址已尝试过 DASH；失败时不能再循环探测。
    currentQuality = vodRouting.quality.muxedDisplay
    if (isPrepared) pendingInternalResumeMs = video_now.toLong()
    streamInfo = reason
    if (reason.isNotBlank()) noticeStats(reason)
    playUrlOnUi(pair.original,null,"合流", if(isPrepared) video_now.toLong() else progress_history)
}

fun PlayerActivity.autoDashWanted(): Boolean =
    isOnlineVideo && dashVod() && DashSettings.enabled() &&
        DashRoutingPolicy.useDash(vodRouting.quality.requested, true, DashSettings.thresholdQn()) &&
        !isAudioOnlyMode && !isShortVideoMode

/**
 * 自动选流（1080P+ 走 DASH，用户 26.12.16 定的规则）。
 *
 * 后台线程取 DASH 音视频轨道 → 按当前清晰度挑一档（这条视频没有这一档就就近回退，
 * 实际档位写回 [PlayerActivity.currentQuality]，切清晰度面板据此显示）→ 主线程装进
 * [PlayerActivity.debugPair] 再开播。取不到就保持合流，不打断播放。预热命中时直接用
 * [DashPreloadManager] 的结果，不再发请求。
 */
fun PlayerActivity.startDashRoute(url: String) {
    dashFetchingUrl = url
    val owner = ijkPlayer
    val token = ++dashRouteToken
    val id = aid
    val page = cid
    val account = mid
    val qn = vodRouting.quality.requested
    val cached = DashPreloadManager.take(id, page)?.takeIf { it.qn == qn }
    Thread {
        var route: PlayerActivity.DebugPair? = null
        var preload: DashPreload? = null
        var supported: List<Int>? = null
        var heights: Map<Int, Int>? = null
        runCatching {
            if (cached != null) {
                if (DashRoutingPolicy.useDash(cached.servedQn, DashSettings.enabled(), DashSettings.thresholdQn())) {
                    route = PlayerActivity.DebugPair(id, page, url, cached.videos, cached.audios, cached.label,
                        cached.durationMs, cached.servedQn, cached.videoCodecId)
                    preload = cached
                    Logu.i("播放", "DASH>预热命中 ${cached.label}")
                } else {
                    Logu.i("播放", "DASH>预热带实际档位 ${DashRoutingPolicy.qnName(cached.servedQn)} 低于门槛，改用合流 MP4")
                }
                if (cached.supportedQn.isNotEmpty()) supported = cached.supportedQn
                if (cached.qnHeights.isNotEmpty()) heights = cached.qnHeights
            } else {
                val data = PlayerData()
                data.aid = id
                data.cid = page
                data.mid = account
                data.qn = qn
                if (isPgcPlayback()) {
                    data.type = PlayerData.TYPE_BANGUMI
                    data.epid = epid
                    data.seasonId = seasonId
                    data.seasonType = seasonType
                }
                PlayerApi.getVideoDash(data, false)
                val dash = data.dashData
                if (dash != null) {
                    val playable = dash.videoStreams.orEmpty().filter(DashRoutingPolicy::playableVideo)
                    supported = playable.map { it.id }.distinct().sortedDescending()
                    heights = playable.associate { it.id to it.height }
                    route = routeFromDash(data, url, qn)
                }
            }
        }.onFailure { Logu.w("播放", "DASH>自动选流失败 ${it.javaClass.simpleName}: ${it.message}") }
        runOnUiThread {
            if (destroyed || isFinishing || isAudioOnlyMode || ijkPlayer !== owner || token != dashRouteToken || aid != id || cid != page || video_url != url) return@runOnUiThread
            dashFetchingUrl = null
            dashRouteUrl = url
            if (supported != null) dashSupportedQn = supported
            if (heights != null) dashQnHeights = heights
            if (route != null) {
                debugPair = route
                dashPreload = preload
                if (route.servedQn > 0 && route.servedQn != currentQuality) {
                    Logu.i("播放", "DASH>清晰度回退到 ${route.label}（请求 $qn）")
                    currentQuality = route.servedQn
                }
                Logu.w("播放", "DASH>自动选流 ${route.label} 时长=${route.durationMs}ms 候选 V${route.videos.size} A${route.audios.size}")
            } else {
                currentQuality = vodRouting.quality.muxedDisplay
            }
            MPPrepare(url)
        }
    }.start()
}

/**
 * 后台线程里按指定清晰度取一次 DASH 轨道（切清晰度用）。
 * 取不到返回 null，调用方保持合流。
 */
internal data class DashSelection(val pair: PlayerActivity.DebugPair?, val heights: Map<Int, Int>)

internal fun PlayerActivity.buildDashRoute(original: String, qn: Int): DashSelection {
    val data = PlayerData()
    data.aid = aid
    data.cid = cid
    data.mid = mid
    data.qn = qn
    if (isPgcPlayback()) {
        data.type = PlayerData.TYPE_BANGUMI
        data.epid = epid
        data.seasonId = seasonId
        data.seasonType = seasonType
    }
    PlayerApi.getVideoDash(data, false)
    val heights = data.dashData?.videoStreams.orEmpty().filter(DashRoutingPolicy::playableVideo).associate { it.id to it.height }
    return DashSelection(routeFromDash(data, original, qn), heights)
}

/**
 * 用已经取到的 [PlayerData.dashData] 组一条 DASH 路由（不重复请求）。
 * 番剧与投稿视频共用：记录真实可播档位 → 挑视频/音频 → 收集候选线路。
 * 返回 null 表示没有可用轨道（调用方保持合流）。
 */
internal fun PlayerActivity.routeFromDash(playerData: PlayerData, original: String, qn: Int): PlayerActivity.DebugPair? {
    val dash = playerData.dashData ?: return null
    val video = DashRoutingPolicy.pickDashVideo(
        dash, qn, DashSettings.preferHevc(), DashSettings.enabled(), DashSettings.thresholdQn()
    )
    if (video == null) {
        DashRoutingPolicy.pickVideo(dash, qn, DashSettings.preferHevc())?.let {
            Logu.i("播放", "DASH>实际档位 ${DashRoutingPolicy.qnName(it.id, it.height)} 低于门槛 " +
                "${DashRoutingPolicy.qnName(DashSettings.thresholdQn())}，改用合流 MP4")
        }
        return null
    }
    val audio = DashRoutingPolicy.pickAudio(dash) ?: return null
    val videos = DashRoutingPolicy.candidates(video.baseUrl, video.backupUrl)
    val audios = DashRoutingPolicy.candidates(audio.baseUrl, audio.backupUrl)
    if (videos.isEmpty() || audios.isEmpty()) return null
    val codec = if (video.codecid == 12) "HEVC" else "AVC"
    val label = DashRoutingPolicy.qnName(video.id, video.height) + " " + codec
    return PlayerActivity.DebugPair(playerData.aid, playerData.cid, original, videos, audios,
        label, dash.duration * 1000L, video.id, video.codecid)
}

/** 换 P / 换视频 / 互动跳转：上一份视频的 DASH 档位、候选与进行中的取流全部作废。 */
fun PlayerActivity.resetDashState() {
    dashRouteToken++
    vodRouting.switchToken++
    vodRouting.bypassRelayFor = null
    dashRouteUrl = null
    dashFetchingUrl = null
    dashSupportedQn = null
    dashQnHeights = emptyMap()
    debugPair = null
    dashPreload = null
    runCatching { dashProxy?.close() }
    dashProxy = null
}

/** 把用户选的清晰度落到这条视频真正支持的一档上（未知时原样返回）。 */
fun PlayerActivity.resolveSupportedQuality(target: Int): Int {
    val known = dashSupportedQn
    if (known != null && known.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, known)
    if (DashRoutingPolicy.useDash(target, DashSettings.enabled(), DashSettings.thresholdQn())) return target
    val values = qnValueList
    if (values != null && values.isNotEmpty()) return DashRoutingPolicy.resolveQn(target, values.toList())
    return target
}
