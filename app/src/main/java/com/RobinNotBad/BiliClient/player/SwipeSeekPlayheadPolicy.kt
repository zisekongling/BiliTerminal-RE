package com.RobinNotBad.BiliClient.player

/**
 * 横划调进度浮层里那根「当前播放位置」竖线的水平位置（26.12.10）。
 *
 * 浮层中排的小进度条画的是**拖动目标**：手指往右推，填充条就往前涨。
 * 光看填充条分不出「我已经推到哪」和「视频现在播到哪」，所以条上再放一根
 * 高亮竖线表示**当前真实播放位置**，两道参照一眼可辨。
 *
 * 纯函数：播放页只负责把量到的宽度与位置喂进来
 * （[com.RobinNotBad.BiliClient.activity.player.PlayerActivity.updateSwipeSeekPlayhead]）。
 */
object SwipeSeekPlayheadPolicy {

    /**
     * 竖线左边缘相对轨道左端的偏移（px）；不该画时返回 null。
     *
     * - 时长未知（0 或负）时没有百分比可算，返回 null 让调用方把竖线收掉；
     * - 位置按 [positionMs] / [durationMs] 取比例并钳到 0..1，读数越界（片尾后
     *   播放器仍报大数、或 seek 未落地报旧位置）只表现为贴住隧道两端，不会画到条外；
     * - 竖线以**中心**对准播放位置，但要整体留在轨道内：0% 贴左端、100% 贴右端，
     *   否则半根线会跑到条外面。
     */
    @JvmStatic
    fun offsetX(positionMs: Long, durationMs: Long, trackWidthPx: Int, markerWidthPx: Int): Float? {
        if (trackWidthPx <= 0 || markerWidthPx <= 0 || durationMs <= 0L) return null
        val ratio = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val half = markerWidthPx / 2f
        val maxOffset = (trackWidthPx - markerWidthPx).coerceAtLeast(0).toFloat()
        return (trackWidthPx * ratio - half).coerceIn(0f, maxOffset)
    }
}
