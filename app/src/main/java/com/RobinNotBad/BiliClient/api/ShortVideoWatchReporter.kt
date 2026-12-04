package com.RobinNotBad.BiliClient.api

import android.os.SystemClock
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.OptionalFeatures

/**
 * 短视频的观看行为上报：把「看了哪条、看了多久」报给服务端。
 *
 * 为什么需要它：官方 App 每划走一条短视频都会 POST `/x/v2/history/report`
 * （8.91.1 实测：一次会话数十次，每次一条），这是服务端
 * 「你看过什么」的主要入口之一，也是推荐画像的输入。而本应用此前整条短视频链路
 * 一次都没有上报（全仓库里 `reportHistory` 的调用点只有播放页与视频详情页），
 * 所以在短视频页刷一小时，服务端看到的画像依然是空的——推荐只能一直吃默认池，
 * 表现就是「越刷越怪、刷不出你喜欢的」。
 *
 * 语义：一条短视频从「滑到它」到「滑走 / 页面退出」累计的播放时长，按**秒**上报
 * （与 [HistoryApi.reportHistory] 的其它调用方一致）。进度 ≤ 0 一律丢弃：0 进度会
 * 把服务端的观看记录覆盖成 0，续播位置因此失效。隐私模式开关由
 * [HistoryApi.reportHistory] 内部判断，这里不重复。
 */
object ShortVideoWatchReporter {

    private const val TAG = "ShortVideoApi"

    private var aid = 0L
    private var cid = 0L
    private var accumulatedMs = 0L
    private var enteredAt = 0L
    private var active = false

    /**
     * 滑到一条新视频：先把上一条的时长结算掉，再开始计这一条。
     *
     * @param item 当前这条；null（比如列表还没回来）等同于 [leave]
     */
    @Synchronized
    fun enter(item: ShortVideoItem?) {
        if (item == null || item.aid <= 0) {
            flush()
            return
        }
        if (item.aid == aid && item.cid == cid) {
            // 同一条重复回调（翻页回调可能连续触发）：只维持计时状态，不重复结算
            if (!active) {
                active = true
                enteredAt = SystemClock.elapsedRealtime()
            }
            return
        }
        flush()
        aid = item.aid
        cid = item.cid
        accumulatedMs = 0L
        active = true
        enteredAt = SystemClock.elapsedRealtime()
    }

    /** 暂停计时（页面退到后台、横向翻到详情页）。不结算，回来还能接着累加。 */
    @Synchronized
    fun pause() {
        if (!active) return
        accumulatedMs += elapsedSinceEnter()
        active = false
        enteredAt = 0L
    }

    /** 恢复计时。 */
    @Synchronized
    fun resume() {
        if (aid <= 0 || active) return
        active = true
        enteredAt = SystemClock.elapsedRealtime()
    }

    /** 离开当前这条（页面销毁、换数据源）：结算并上报。 */
    @Synchronized
    fun leave() {
        flush()
    }

    private fun flush() {
        val reportAid = aid
        val reportCid = cid
        val totalMs = accumulatedMs + if (active) elapsedSinceEnter() else 0L
        aid = 0L
        cid = 0L
        accumulatedMs = 0L
        active = false
        enteredAt = 0L
        if (reportAid <= 0) return

        val progressSec = totalMs / 1000
        if (progressSec <= 0) return
        CenterThreadPool.run {
            try {
                HistoryApi.reportHistory(reportAid, reportCid, progressSec)
            } catch (e: Exception) {
                Logu.d(TAG, "短视频观看上报失败：${e.message}")
            }
            // 历史记录只记「看了哪一条」，短视频还额外靠心跳把「看了多久」报上去。
            // 只有私有构建有这条通道；公开构建里 OptionalFeatures 什么都不做。
            OptionalFeatures.reportStoryWatchHeartbeat(reportAid, reportCid, progressSec)
        }
    }

    private fun elapsedSinceEnter(): Long =
        if (enteredAt <= 0L) 0L else SystemClock.elapsedRealtime() - enteredAt
}
