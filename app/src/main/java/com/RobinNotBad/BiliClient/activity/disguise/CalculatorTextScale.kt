package com.RobinNotBad.BiliClient.activity.disguise

/**
 * 计算器伪装页的字号自适应策略（反馈 #329「按钮过小且数字被遮挡」）。
 *
 * 布局是按 weight 死比例切的，而手表屏从 200dp 到 400dp 都有：小屏上每行只剩 ~33dp，19sp 的
 * 数字会顶出按键被裁掉一截。这里以「每行 [BASE_ROW_DP]」为设计基准算一个**只缩不放**的系数，
 * 键位按同一系数等比缩放——大屏上一个像素都不动，也不会破坏「数字键 19sp / 运算符 20sp /
 * 功能键 17sp」这三档的相对关系。
 *
 * 抽成独立 object 是为了能在纯 JVM 单测里跑：真机很难压到 225dp，而边界值恰恰只在极端屏上走到。
 */
internal object CalculatorTextScale {

    /** 设计基准行高：44dp 时布局给的 19sp 刚好放得下。 */
    const val BASE_ROW_DP = 44f

    /** 最多缩到 70%：再小就按不准，不如让「按钮小」这件事留在界面上。 */
    const val MIN_SCALE = 0.7f

    /**
     * @param rowHeightPx 键盘总高 / 行数，单位 px
     * @param pxPerSp 每 sp 折合多少 px：传 [android.util.DisplayMetrics.scaledDensity] 而不是
     *   density。字号是 sp，系统字体放大后会变 px，用 scaledDensity 才能把这层缩放算进系数；
     *   传 density 时大字号用户仍会裁字（伪装页不走 BaseActivity 的 fontScale 归零）。
     * @return 字号系数，落在 [MIN_SCALE, 1]；入参非法时返回 1（不缩放）
     */
    fun fit(rowHeightPx: Float, pxPerSp: Float): Float {
        if (rowHeightPx <= 0f || pxPerSp <= 0f) return 1f
        val rowDp = rowHeightPx / pxPerSp
        return (rowDp / BASE_ROW_DP).coerceIn(MIN_SCALE, 1f)
    }
}
