package com.RobinNotBad.BiliClient.ui.widget

/**
 * 表冠缩放的**纯步进策略**（26.12.08，语义对齐 cyq114514/Re-BiliTerminal）：看图页与播放页各把
 * 「一格表冠」换算成一个新的相对倍率。
 *
 * 为什么单独拆出来：两页的缩放都要经 `scaleX/scaleY` 或 PhotoView 的矩阵落地，而**倍率本身**
 * 只是「乘/除一个倍数再夹进区间」——这层逻辑与 Android 无关，放在这里能进纯 JVM 单测，把
 * 「一步顶到上限」「NaN 当前值」这些边界先钉死。两页的上下限不同（图片 1x~6.25x、视频 1x~5x），
 * 所以区间由调用方传进来，本对象不持有任何**倍率**常量，只持有**步长**常量。
 *
 * 取值口径：
 * - 灵敏度设置里填 0 表示「没填过」，回落到各页自己的默认步长（图片 [IMAGE_DEFAULT_STEP]、
 *   视频 [VIDEO_DEFAULT_STEP]）；填了其它值则收进 [MIN_STEP]..[MAX_STEP]；
 * - 表冠正方向 = 放大，反方向 = 缩小——方向由 [nextScale] 的 `axis` 决定，本对象不猜哪一格是正。
 */
object RotaryZoomPolicy {

    /** 看图页每一格的默认放大倍数（灵敏度填 0 时的回落值）。 */
    const val IMAGE_DEFAULT_STEP = 1.15f

    /**
     * 播放页每一格的默认放大倍数（灵敏度填 0 时的回落值）。
     *
     * 比图片小：播放器的画面是分辨率有限的视频，一格放太多会「转一下就从字幕清晰跳到只剩中间一块」。
     */
    const val VIDEO_DEFAULT_STEP = 1.08f

    /** 每格倍数的下界：低于它转几十格都看不出变化，功能等于没开。 */
    const val MIN_STEP = 1.01f

    /** 每格倍数的上界：再大一格就从 1x 直接冲到 3x 以上，手表屏上根本停不到想要的倍率。 */
    const val MAX_STEP = 3f

    /** [resolveStep] 的 fallback 自身不可用时的兜底：最小步长，幅度最保守。 */
    private const val FALLBACK_STEP = MIN_STEP

    /** [nextScale] 的倍率下界不可用时的兜底：原比例（两页的下限都是它）。 */
    private const val FALLBACK_MIN_SCALE = 1f

    /**
     * 把设置里读到的灵敏度收成可用的步进倍数。
     *
     * 0 / NaN / 负数 / 无穷一律视为「没填过」回落到 [fallback]（设置里 0 就是「用默认值」的语义），
     * 其余再夹进 [MIN_STEP]..[MAX_STEP]。**不返回 Infinity/NaN** 是硬要求：这个值会直接乘进
     * `scaleX`，NaN 落到 View 的 setter 上就是 `IllegalArgumentException`（见
     * [com.RobinNotBad.BiliClient.activity.player.PlayerZoomPolicy.clampScale] 的崩溃记录）。
     *
     * @param raw 设置里的原始值（灵敏度）
     * @param fallback 该页的默认步长（[IMAGE_DEFAULT_STEP] 或 [VIDEO_DEFAULT_STEP]）
     */
    fun resolveStep(raw: Float, fallback: Float): Float {
        // fallback 也可能被调用方传坏（NaN / 0 / 负数）：先把它自己收成可用的最小值，
        // 否则「回落」会落回一个 NaN，等于没兜底。
        val safeFallback =
            if (fallback.isNaN() || fallback.isInfinite() || fallback <= 0f) FALLBACK_STEP else fallback
        val base = if (raw.isNaN() || raw.isInfinite() || raw <= 0f) safeFallback else raw
        return base.coerceIn(MIN_STEP, MAX_STEP)
    }

    /**
     * 当前倍率 [current] 转**一格**表冠之后的新倍率。
     *
     * - `axis > 0` 乘 [step]（放大），否则除以 [step]（缩小）；
     * - 结果夹进 [minimum]..[maximum]：到顶/到底都只是停在端点，不会越过去（端点本身仍算「变了」，
     *   调用方据此决定这次事件要不要吃掉）；
     * - [current] 是 NaN / 无穷时返回 [minimum]：读不到当前倍率就不可能算出「下一格」，
     *   回原比例比把 NaN 写进 `scaleX` 安全（同一条崩溃记录）；
     * - `maximum <= minimum`（含上限不可用）时返回 [minimum]：没有放大余地，与原比例兜底一致；
     * - [step] 自身 `<= 1` / NaN 时按 [resolveStep] 兜底成 [MIN_STEP]——**不能**让 `step < 1`
     *   反过来把方向倒转（那样「放大」会变成缩小）。
     *
     * @param current 当前相对倍率（图片页是 PhotoView 的 `scale` 或 BigImageView 的 `level`；
     *   播放页是 `layout_video.scaleX`）
     * @param axis 本次表冠的滚动量（`AXIS_SCROLL`，正为放大方向）
     * @param step 每一格的倍数，来自 [resolveStep]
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
        val safeStep = resolveStep(step, FALLBACK_STEP)
        val scaled = if (axis > 0f) current * safeStep else current / safeStep
        return scaled.coerceIn(low, high)
    }

    /** 倍率边界兜底：NaN / 无穷 / 非正数回落到给定值。 */
    private fun sanitizeBound(value: Float, fallback: Float): Float =
        if (value.isNaN() || value.isInfinite() || value <= 0f) fallback else value
}
