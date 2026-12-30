package com.RobinNotBad.BiliClient.player

/** 与路由同寿命：只在下游确实缺字节时介入，不用媒体时长或暂停时长猜断流。 */
internal class DashDemandRecovery {
    enum class Action { NORMAL, HOLD, REOPEN, FALLBACK }
    data class Plan(val action: Action, val position: Long = 0)

    private var reopened = false
    fun plan(interrupted: Boolean, play: Boolean, explicit: Long?, observed: Long, duration: Int): Plan {
        if (!interrupted) return Plan(Action.NORMAL)
        if (!play && explicit == null) return Plan(Action.HOLD)
        // 0 是合法显式目标；只对隐式续播把恰好等于片尾的读数限制在最后一帧之前。
        val pos = explicit ?: if (duration > 0) observed.coerceAtMost(duration - 1L) else observed
        return Plan(if (reopened) Action.FALLBACK else Action.REOPEN, pos.coerceAtLeast(0)).also { reopened = true }
    }
}

/** 旧实例在释放或替换实例在准备时，保存手势的绝对目标。0 与「没有手势」不同。 */
internal class DashDemandHandoff {
    private var latestSeek: Long? = null
    private var windowRequestedAt: Long? = null

    fun userSeek(position: Long): Long = position.coerceAtLeast(0).also { latestSeek = it }
    fun openedWindowAt(position: Long?) { windowRequestedAt = position }

    /** MPD 可在就绪后直接 seek；只有已经按不同时间打开的 HLS 窗口才需要重新定位。 */
    fun changedWindowTarget(): Long? =
        if (windowRequestedAt == null) null else latestSeek?.takeIf { it != windowRequestedAt }
}
