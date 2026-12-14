package com.RobinNotBad.BiliClient.ui.widget

/**
 * 表冠缩放的**纯步进策略**：看图页与播放页各把「一格表冠」换算成一个新的相对倍率。
 *
 * 为什么单独拆出来：两页的缩放都要经 `scaleX/scaleY` 或 PhotoView 的矩阵落地，而**倍率本身**
 * 只是「乘/除一个倍数再夹进区间」——这层逻辑与 Android 无关，放在这里能进纯 JVM 单测，把
 * 「一步顶到上限」「NaN 当前值」这些边界先钉死。上下限与每格步长都由调用方传进来，本对象
 * 不持有任何常量。
 *
 * 表冠正方向 = 放大，反方向 = 缩小——方向由 [nextScale] 的 `axis` 决定，本对象不猜哪一格是正。
 */
object RotaryZoomPolicy {

    /** [nextScale] 的倍率下界不可用时的兜底：原比例（两页的下限都是它）。 */
    private const val FALLBACK_MIN_SCALE = 1f

    /**
     * 当前倍率 [current] 转**一格**表冠之后的新倍率。
     *
     * - `axis > 0` 乘 [step]（放大），否则除以 [step]（缩小）；
     * - 结果夹进 [minimum]..[maximum]：到顶/到底都只是停在端点，不会越过去（端点本身仍算「变了」，
     *   调用方据此决定这次事件要不要吃掉）；
     * - [current] 是 NaN / 无穷时返回 [minimum]：读不到当前倍率就不可能算出「下一格」，
     *   回原比例比把 NaN 写进 `scaleX` 安全；
     * - `maximum <= minimum`（含上限不可用）时返回 [minimum]：没有放大余地，与原比例兜底一致；
     * - [step] 自身 `<= 1` / NaN / 无穷时返回 [current]（不动）——**不能**让 `step < 1`
     *   反过来把方向倒转（那样「放大」会变成缩小）。
     *
     * @param current 当前相对倍率（图片页是 PhotoView 的 `scale` 或 BigImageView 的 `level`；
     *   播放页是 `layout_video.scaleX`）
     * @param axis 本次表冠的滚动量（`AXIS_SCROLL`，正为放大方向）
     * @param step 每一格的倍数，由调用方按页面给出（均需 > 1）
     * @param minimum 倍率下限
     * @param maximum 倍率上限
     */
    fun nextScale(
        current: Float,
        axis: Float,
        step: Float,
        minimum: Float,
        maximum: Float
    ): Float {
        // 上下限本身不可用时先归一：NaN 参与比较永远为 false，直接 coerceIn 会悄悄放行越界值。
        val low = sanitizeBound(minimum, FALLBACK_MIN_SCALE)
        val high = sanitizeBound(maximum, low)
        // 上限没写 / 上下限倒挂：没有放大余地，停在（有效）下限
        if (high <= low) return low
        if (current.isNaN() || current.isInfinite()) return low
        if (step.isNaN() || step.isInfinite() || step <= 1f) return current
        val scaled = if (axis > 0f) current * step else current / step
        return scaled.coerceIn(low, high)
    }

    /** 倍率边界兜底：NaN / 无穷 / 非正数回落到给定值。 */
    private fun sanitizeBound(value: Float, fallback: Float): Float =
        if (value.isNaN() || value.isInfinite() || value <= 0f) fallback else value
}
