package com.RobinNotBad.BiliClient.player

/**
 * 进度条拖动的平方阻尼（控制台反馈 #449）。
 *
 * 问题现场：进度条原来把手指的**绝对位置**直接映射成进度。一小时视频在圆屏上约
 * 13.6 秒/dp、方屏约 17.6 秒/dp——想调 3 秒，手指只能挪 0.2 dp，手表上根本没有这个精度。
 *
 * 这里的做法是**相对阻尼**：按住的那一刻把当前进度当锚点，之后只看位移，
 * 小位移按平方压下去（位移 10% 只走 1%），推得越远越接近手指原速。
 * 于是「按住、轻轻推」得到的是慢速微调，「按住、一路推」仍然能大跳。
 *
 * 纯函数，播放页只负责取位移与画界面（[com.RobinNotBad.BiliClient.activity.player.PlayerActivity]）。
 */
object PlayerSeekDamping {

    /**
     * 起手门槛（dp）。位移小于它一律不动进度：低于这个距离时平方阻尼把进度压到几乎为零，
     * 而手指的抖动会把这些微小变化变成进度条的「抖」。
     */
    const val TAP_SLOP_DP = 3f

    /**
     * 把 [ratio]（位移 / 半条轨道，范围 -1..1）换算成进度增量。
     *
     * 平方：符号保留（左退右进），绝对值取平方。ratio=0.1 → 0.01，ratio=0.5 → 0.25，
     * ratio=1 → 1（推满半个轨道就能走满整个进度条，手感不会比原来更「够不着」）。
     */
    @JvmStatic
    fun offset(ratio: Float): Float {
        val r = ratio.coerceIn(-1f, 1f)
        return if (r < 0f) -(r * r) else r * r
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
