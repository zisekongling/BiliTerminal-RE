package com.RobinNotBad.BiliClient.player

import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 滚动停顿后只预热当前条和下一条，按实际播放的网络档位和登录账号去重。 */
object DashPreloadTrigger {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun onSwipeStopped(items: List<ShortVideoItem>, index: Int) {
        cancel()
        if (!DashSettings.preloadEnabled() || index !in items.indices) return
        val targets = (index..minOf(index + 1, items.lastIndex)).map { items[it].aid to items[it].cid }
        val task = Runnable {
            pending = null
            if (!DashSettings.preloadEnabled()) return@Runnable
            val context = BiliTerminal.context ?: return@Runnable
            val qn = AccountStateStore.clampMediaQuality(NetworkPlaybackQuality.defaultQn(context))
            val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
            for ((aid, cid) in targets) {
                DashPreloadManager.prepare(DashRequest.current(VodRequest(aid, cid, mid, qn)), warmPrefixes = true)
            }
        }
        pending = task
        handler.postDelayed(task, DashSettings.preloadDelayMs().toLong())
    }

    fun cancel() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
    }
}
