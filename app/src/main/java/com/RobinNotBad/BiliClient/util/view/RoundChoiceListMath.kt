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

    /** 边缘渐隐统一停靠点（7 点采样 smoothstep，消除旧版 0.58 折角与底边硬切）。 */
    val FADE_STOP_POSITIONS = floatArrayOf(0f, 0.16f, 0.34f, 0.52f, 0.70f, 0.86f, 1f)

    /** 顶部渐隐最大不透明度（约 92%，对齐设置项顶部护字与通透感）。 */
    const val TOP_FADE_MAX_ALPHA = 0xEB

    /** 底部渐隐最大不透明度（约 90%，告别底边仅淡到 36%/48% 的悬崖硬切）。 */
    const val BOTTOM_FADE_MAX_ALPHA = 0xE6

    /**
     * 按 smoothstep 曲线计算渐隐带归一化位置 [progress]（0 = 上/顶侧，1 = 下/底侧）处的遮罩 alpha。
     * @param fromEdge true 表示顶部（屏顶最实 → 内沿全透）；false 表示底部（内沿全透 → 屏底最实）。
     */
    fun smoothEdgeAlpha(progress: Float, maxAlpha: Int, fromEdge: Boolean): Int {
        val u = progress.coerceIn(0f, 1f)
        val eased = u * u * (3f - 2f * u)
        val weight = if (fromEdge) 1f - eased else eased
        return (weight * maxAlpha.coerceIn(0, 255) + 0.5f).toInt().coerceIn(0, 255)
    }

    /** 生成与 [FADE_STOP_POSITIONS] 一一对应的渐变色数组；[rgb] 的高 8 位会被替换。 */
    fun buildFadeColors(rgb: Int, maxAlpha: Int, fromEdge: Boolean): IntArray {
        val base = rgb and 0x00FFFFFF
        return IntArray(FADE_STOP_POSITIONS.size) { i ->
            val a = smoothEdgeAlpha(FADE_STOP_POSITIONS[i], maxAlpha, fromEdge)
            base or (a shl 24)
        }
    }

    /**
     * 按距顶/底剩余滚动距离平滑计算渐隐强度 [0f, 1f]，消灭滑离 1px 时遮罩瞬间弹出的生硬感。
     */
    fun scrollFadeFactor(distancePx: Int, rampPx: Int): Float {
        if (distancePx <= 0) return 0f
        if (rampPx <= 0) return 1f
        val u = (distancePx.toFloat() / rampPx.toFloat()).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /** 顶栏遮罩模式：纯色主题走主题底色渐变，壁纸/光晕/液态玻璃走 DST_OUT 透明渐隐。 */
    enum class ScrimMode {
        SOLID_THEME,
        TRANSPARENT_FADE
    }

    /** 顶栏与弧形滚动条的自适应外观结果。 */
    data class TopbarStyle(
        val scrimMode: ScrimMode,
        val isDarkTop: Boolean,
        val textColor: Int,
        val shadowColor: Int,
        val scrollbarTrackColor: Int,
        val scrollbarThumbColor: Int
    )

    private const val DARK_TOP_TEXT = 0xFFFFFFFF.toInt()
    private const val DARK_TOP_SHADOW = 0x80000000.toInt()
    private const val DARK_TOP_TRACK = 0x42FFFFFF
    private const val DARK_TOP_THUMB = 0xE6FFFFFF.toInt()

    private const val LIGHT_TOP_TEXT = 0xFF162030.toInt()
    private const val LIGHT_TOP_SHADOW = 0x73FFFFFF
    private const val LIGHT_TOP_TRACK = 0x33162030
    private const val LIGHT_TOP_THUMB = 0xCC162030.toInt()

    /** 将半透明前景色 [srcArgb] 按 SrcOver 叠加到不透明底色 [dstRgb] 上。 */
    fun compositeArgb(dstRgb: Int, srcArgb: Int): Int {
        val alpha = ((srcArgb ushr 24) and 0xFF) / 255f
        val inv = 1f - alpha
        val dr = (dstRgb shr 16) and 0xFF
        val dg = (dstRgb shr 8) and 0xFF
        val db = dstRgb and 0xFF
        val sr = (srcArgb shr 16) and 0xFF
        val sg = (srcArgb shr 8) and 0xFF
        val sb = srcArgb and 0xFF
        val r = (sr * alpha + dr * inv + 0.5f).toInt().coerceIn(0, 255)
        val g = (sg * alpha + dg * inv + 0.5f).toInt().coerceIn(0, 255)
        val b = (sb * alpha + db * inv + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 按 WCAG 2.1 sRGB 公式计算相对亮度（0.0 = 纯黑，1.0 = 纯白）。 */
    fun relativeLuminance(argb: Int): Double {
        fun channel(v: Int): Double {
            val s = (v and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = channel(argb shr 16)
        val g = channel(argb shr 8)
        val b = channel(argb)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /**
     * 根据背景类型与顶部实际合成色决定遮罩模式、顶栏文字色与滚动条配色。
     * 暗底/深色壁纸始终配白字，浅底/浅色壁纸始终配深字。
     */
    fun resolveTopbarStyle(
        themeBackground: Int,
        hasBackdrop: Boolean,
        sampledTopColor: Int?
    ): TopbarStyle {
        val scrimMode = if (hasBackdrop) ScrimMode.TRANSPARENT_FADE else ScrimMode.SOLID_THEME
        val effectiveTop = sampledTopColor ?: themeBackground
        val isDarkTop = relativeLuminance(effectiveTop) < 0.5
        return if (isDarkTop) {
            TopbarStyle(
                scrimMode = scrimMode,
                isDarkTop = true,
                textColor = DARK_TOP_TEXT,
                shadowColor = DARK_TOP_SHADOW,
                scrollbarTrackColor = DARK_TOP_TRACK,
                scrollbarThumbColor = DARK_TOP_THUMB
            )
        } else {
            TopbarStyle(
                scrimMode = scrimMode,
                isDarkTop = false,
                textColor = LIGHT_TOP_TEXT,
                shadowColor = LIGHT_TOP_SHADOW,
                scrollbarTrackColor = LIGHT_TOP_TRACK,
                scrollbarThumbColor = LIGHT_TOP_THUMB
            )
        }
    }
}
