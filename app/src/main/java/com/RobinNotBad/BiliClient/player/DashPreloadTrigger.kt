package com.RobinNotBad.BiliClient.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.RobinNotBad.BiliClient.BiliTerminal
import com.RobinNotBad.BiliClient.model.ShortVideoItem
import com.RobinNotBad.BiliClient.util.AccountStateStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetworkPlaybackQuality
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.WeakNetworkMonitor
import com.RobinNotBad.BiliClient.util.WeakNetworkPolicy

/** 滚动停顿后只预热当前条和下一条，按实际播放的网络档位、弱网预算和登录账号去重。 */
object DashPreloadTrigger {
    // 惰性初始化避免纯 JVM 单测调用 resolvePreloadBudget 时触发 Looper.getMainLooper()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var pending: Runnable? = null

    /**
     * 计算 DASH 预热预算（纯函数，便于单测）。
     * 综合用户预热开关、默认首片大小、当前网络质量与是否蜂窝网络得出预热策略。
     */
    @JvmStatic
    internal fun resolvePreloadBudget(
        dashPreloadEnabled: Boolean,
        defaultChunkBytes: Int,
        quality: WeakNetworkPolicy.NetworkQuality,
        isCellular: Boolean
    ): WeakNetworkPolicy.PreloadBudget = WeakNetworkPolicy.preloadBudget(
        defaultShortVideoCount = 0,
        dashPreloadEnabled = dashPreloadEnabled,
        defaultDashChunkBytes = defaultChunkBytes,
        quality = quality,
        isCellular = isCellular
    )

    private fun currentPreloadBudget(
        context: Context? = BiliTerminal.context
    ): WeakNetworkPolicy.PreloadBudget = resolvePreloadBudget(
        dashPreloadEnabled = DashSettings.preloadEnabled(),
        defaultChunkBytes = DashSettings.preloadChunkBytes(),
        quality = WeakNetworkMonitor.currentQuality(context),
        isCellular = WeakNetworkMonitor.isCellular(context)
    )

    fun onSwipeStopped(items: List<ShortVideoItem>, index: Int) {
        cancel()
        if (index !in items.indices || !DashSettings.preloadEnabled()) return
        val initialBudget = currentPreloadBudget()
        if (!initialBudget.allowDashPreload) {
            Logu.d("dash-preload", "跳过 DASH 预热：当前处于弱网或离线")
            return
        }
        val targets = (index..minOf(index + 1, items.lastIndex)).map { items[it].aid to items[it].cid }
        val task = Runnable {
            pending = null
            if (!DashSettings.preloadEnabled()) return@Runnable
            val context = BiliTerminal.context ?: return@Runnable
            // 停顿期间网络状态可能发生变化，真正发请求前再次核验预算
            val budget = currentPreloadBudget(context)
            if (!budget.allowDashPreload) {
                Logu.d("dash-preload", "跳过 DASH 预热：停顿后网络转为弱网或离线")
                return@Runnable
            }
            val qn = AccountStateStore.clampMediaQuality(NetworkPlaybackQuality.defaultQn(context))
            val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
            for ((aid, cid) in targets) {
                DashPreloadManager.prepare(
                    DashRequest.current(VodRequest(aid, cid, mid, qn)),
                    warmPrefixes = true,
                    maxChunkBytes = budget.maxDashChunkBytes
                )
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
