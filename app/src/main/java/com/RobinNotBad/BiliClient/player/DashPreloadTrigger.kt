package com.RobinNotBad.BiliClient.player

import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.model.ShortVideoItem

/**
 * 列表滚动停顿后的 DASH 预热调度（用户 26.12.16 要求）。
 *
 * 滚动停下 [DashSettings.preloadDelayMs]（默认 300ms）后，对当前条与下一条发起预热；
 * 停顿时长内又滑了就把上一次的待办取消。同一条重复触发由 [DashPreloadManager] 去重，
 * 预热目标清晰度取 [DashSettings.thresholdQn]（低于阈值不预热，与选流规则一致）。
 */
object DashPreloadTrigger {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    /** 主线程调用：滚动停在 [index]。 */
    fun onSwipeStopped(items: List<ShortVideoItem>, index: Int) {
        if (!DashSettings.preloadEnabled()) return
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        val targets = ArrayList<Triple<Long, Long, Long>>()
        for (i in index..minOf(index + 1, items.size - 1)) {
            val item = items.getOrNull(i) ?: continue
            if (item.aid > 0 && item.cid > 0) targets.add(Triple(item.aid, item.cid, item.authorMid))
        }
        if (targets.isEmpty()) return
        val qn = DashSettings.thresholdQn()
        val task = Runnable {
            pending = null
            for ((aid, cid, mid) in targets) DashPreloadManager.request(aid, cid, mid, qn)
        }
        pending = task
        handler.postDelayed(task, DashSettings.preloadDelayMs().toLong())
    }

    /** 页面销毁时调用：取消还没触发的预热。 */
    fun cancel() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
    }
}
