package com.RobinNotBad.BiliClient.player

import kotlin.math.abs

/**
 * 进度条拖动的二次缓出阻尼（控制台反馈 #449；26.12.17 按用户口径调整方向）。
 *
 * 问题现场：进度条原来把手指的**绝对位置**直接映射成进度。一小时视频在圆屏上约
 * 13.6 秒/dp、方屏约 17.6 秒/dp——想调 3 秒，手指只能挪 0.2 dp，手表上根本没有这个精度。
 *
 * 这里的做法是**相对阻尼**：按住的那一刻把当前进度当锚点，之后只看位移，
 * 再按二次缓出曲线把位移换成进度增量。用户在 #449 复核时明确要求「开始快，后面慢」，
 * 所以曲线取 `e(a) = 1 - (1 - a)² = a(2 - a)`（a 为归一化位移的绝对值）：
 * 导数是 `2(1 - a)`，起手斜率最大，越往后越慢，到满程降为 0。
 * 选二次而不是开方，是因为它在 0 处斜率有限（不会把手抖放大成无穷增益），起手约为手指的
 * 两倍、平均一倍，方向翻转清楚但不过冲；位移 10% 得到 19%，50% 得到 75%，100% 得到 100%。
 *
 * 纯函数，播放页只负责取位移与画界面（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity]）。
 */
object PlayerSeekDamping {

    /**
     * 起手门槛（dp）。位移小于它一律不动进度：缓出曲线在起点增益最大，若没有门槛，
     * 刚按下时的手指抖动会被放大成明显的进度跳动；同时用它区分轻点跳转与按住拖动。
     */
    const val TAP_SLOP_DP = 3f

    /**
     * 把 [ratio]（位移 / 半条轨道，范围 -1..1）换算成进度增量。
     *
     * 二次缓出：先钳位并取绝对值，再算 `a(2 - a)`，最后保留符号（左退右进）。
     * ratio=0.1 → 0.19，ratio=0.5 → 0.75，ratio=1 → 1；起点斜率最大，之后单调递减。
     */
    @JvmStatic
    fun offset(ratio: Float): Float {
        val r = ratio.coerceIn(-1f, 1f)
        val distance = abs(r)
        val eased = distance * (2f - distance)
        return if (r < 0f) -eased else eased
    }

    /**
     * 锚点进度 + 阻尼增量，钳到 0..1。
     *
     * @param anchor 按下时的进度（0..1）
     * @param ratio 位移 / 半条轨道（-1..1），见 [offset]
     */
    @JvmStatic
    fun fraction(anchor: Float, ratio: Float): Float = (anchor.coerceIn(0f, 1f) + offset(ratio)).coerceIn(0f, 1f)
}
