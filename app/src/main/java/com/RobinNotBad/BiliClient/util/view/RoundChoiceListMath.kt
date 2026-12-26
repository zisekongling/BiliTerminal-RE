package com.RobinNotBad.BiliClient.util.view

import kotlin.math.abs

/**
 * Wear OS 风格圆屏选择列表的纯数学计算（无 Android 依赖，可直接 JVM 单测）。
 *
 * 与全局实验开关 `RoundListEffectMath`（下限 0.50 / 淡至 0.15）相互独立：
 * 这里的参数按 26.12.26 用户确认的预览效果定稿——
 * - 中部 ±22% 半径保持原大、完全不透明；
 * - 边缘平滑收敛至 72% 缩放、45% 透明度（文字始终清晰可读）；
 * - 行距按缩放缩短量从圆心向两侧闭合，避免边缘卡片拉开大缝。
 */
object RoundChoiceListMath {

    /** 中心原大平台占半径比例（±22% 半径内不缩不淡）。 */
    const val FLAT_ZONE = 0.22f

    /** 边缘最小缩放比例（72%）。 */
    const val MIN_SCALE = 0.72f

    /** 边缘最小透明度（45%）。 */
    const val MIN_ALPHA = 0.45f

    /** 右侧弧形滚动条起止角（Canvas 角度：0° 为正右 3 点方向，顺时针为正）。 */
    const val SCROLLBAR_START_DEG = -25f
    const val SCROLLBAR_END_DEG = 25f

    /** 弧形滚动条滑块角度下限 / 上限（度）。 */
    const val SCROLLBAR_MIN_THUMB_DEG = 14f
    const val SCROLLBAR_MAX_THUMB_DEG = 32f

    /** 单条目的缩放与透明度。 */
    data class Transform(val scale: Float, val alpha: Float)

    /** 弧形滚动条滑块的起始角与扫过角（度）。 */
    data class ArcThumb(val startDeg: Float, val sweepDeg: Float)

    /**
     * 按条目中心到圆心的归一化距离计算缩放与透明度。
     * 使用 smoothstep 过渡，避免中部与边缘之间出现生硬拐点。
     */
    fun transformFor(rowCenterY: Float, centerY: Float, radius: Float): Transform {
        if (radius <= 0f) return Transform(1f, 1f)
        val u = (abs(rowCenterY - centerY) / radius).coerceIn(0f, 1f)
        if (u <= FLAT_ZONE) return Transform(1f, 1f)
        val p = ((u - FLAT_ZONE) / (1f - FLAT_ZONE)).coerceIn(0f, 1f)
        val eased = p * p * (3f - 2f * p)
        return Transform(
            scale = 1f - (1f - MIN_SCALE) * eased,
            alpha = 1f - (1f - MIN_ALPHA) * eased
        )
    }

    /**
     * 按条目离圆心「最近的一边」计算缩放与透明度（适合公告摘要、反馈卡等偏高卡片）。
     * 跨过圆心或高度接近整屏的条目保持 1.0/1.0，不出现「半屏卡片被整张缩糊」。
     */
    fun transformForNearest(rowTop: Float, rowHeight: Int, centerY: Float, radius: Float): Transform {
        if (radius <= 0f || rowHeight <= 0) return Transform(1f, 1f)
        if (rowHeight >= radius * 2f) return Transform(1f, 1f)
        val rowBottom = rowTop + rowHeight
        val nearestDist = when {
            centerY < rowTop -> rowTop - centerY
            centerY > rowBottom -> centerY - rowBottom
            else -> 0f
        }
        return transformFor(centerY + nearestDist, centerY, radius)
    }

    /**
     * 行距闭合累加器：从最靠近圆心的条目向两侧推进，
     * 消除缩放后相邻卡片之间多出的空白。
     */
    class RowSpacing {
        private var saved = 0f

        fun reset() {
            saved = 0f
        }

        fun offset(height: Int, scale: Float): Float {
            if (height <= 0) return saved
            val loss = height * (1f - scale.coerceIn(0f, 1f))
            val shift = saved + loss * 0.5f
            saved += loss
            return shift
        }
    }

    /** 判断列表内容是否足以产生滚动（用于自动隐藏弧形滚动条）。 */
    fun hasScrollableRange(extent: Int, range: Int): Boolean =
        extent > 0 && range > extent

    /**
     * 计算右侧弧形滚动条滑块的起止角度；无需滚动时返回 null。
     */
    fun arcThumb(
        offset: Int,
        extent: Int,
        range: Int,
        startDeg: Float = SCROLLBAR_START_DEG,
        endDeg: Float = SCROLLBAR_END_DEG
    ): ArcThumb? {
        if (!hasScrollableRange(extent, range)) return null
        val totalSpan = endDeg - startDeg
        if (totalSpan <= 0f) return null
        val ratio = (extent.toFloat() / range.toFloat()).coerceIn(0f, 1f)
        val thumbSpan = (totalSpan * ratio)
            .coerceIn(SCROLLBAR_MIN_THUMB_DEG, minOf(SCROLLBAR_MAX_THUMB_DEG, totalSpan))
        val maxOffset = (range - extent).coerceAtLeast(1)
        val fraction = (offset.toFloat() / maxOffset.toFloat()).coerceIn(0f, 1f)
        val thumbStart = startDeg + fraction * (totalSpan - thumbSpan)
        return ArcThumb(thumbStart, thumbSpan)
    }
}
