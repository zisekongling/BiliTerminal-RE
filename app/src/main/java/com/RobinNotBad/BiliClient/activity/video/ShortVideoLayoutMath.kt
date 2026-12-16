package com.RobinNotBad.BiliClient.activity.video

/**
 * 短视频画面的尺寸计算（纯逻辑，无 Android 依赖，有 JVM 单测）。
 *
 * 抽成纯函数的原因和 `ui/appearance/RoundListEffectMath` 一样：这类「算出来多大」的
 * 缺陷在模拟器上经常复现不出（默认 B 站合一 MP4 的 moov 带分辨率，`videoWidth` 不会为 0），
 * 只有把边界条件钉在单测里，才不至于下次改播放器又被静默带回去。
 *
 * 调用方（`ShortVideoPlayerActivity.PageHolder.adjustVideoSize`）只负责：
 * 取可用区域 → 调这里算宽高 → 写 `TextureView.layoutParams` 并 `gravity = CENTER`。
 */
object ShortVideoLayoutMath {

    /** 拿不到视频尺寸时的退化比例：最常见的横向视频。 */
    const val DEFAULT_RATIO = 16f / 9f

    /**
     * 旋转 90/270 时容器给的宽高与画面实际宽高是反的。
     *
     * ijk 的 `videoWidth/videoHeight` 来自容器 `codecpar`（未旋转），而开了
     * `mediacodec-auto-rotate` 之后解码器输出的是旋转后的帧，所以消费方要交换。
     */
    fun swapsWidthHeight(rotationDegrees: Int): Boolean =
        rotationDegrees == 90 || rotationDegrees == 270

    /** 把比例规整成合法值（非正数 / 非有限数一律按 [DEFAULT_RATIO]）。 */
    fun sanitizeRatio(ratio: Float): Float =
        if (ratio > 0f && ratio.isFinite()) ratio else DEFAULT_RATIO

    // ==================== 用户手动旋转（反馈 #635）====================

    /** 「旋转画面」每点一次的步进角：顺时针 90°。 */
    const val MANUAL_ROTATION_STEP = 90

    /** 把角度规整到 `[0, 360)`。 */
    fun normalizeRotation(degrees: Int): Int {
        val m = degrees % 360
        return if (m < 0) m + 360 else m
    }

    /**
     * 点一次「旋转画面」后的角度：0° 时顺时针转 90°，已经是 90°（或其它非 0 角度）就还原成 0°。
     * 只在 0° 与 90° 之间切换，不再循环到 180/270（反馈 #635 用户拍板）。
     */
    fun toggledRotation(degrees: Int): Int =
        if (normalizeRotation(degrees) == 0) MANUAL_ROTATION_STEP else 0

    /**
     * 手动旋转到 90/270 时，View 自身的宽高轴与画面视觉宽高互换。
     *
     * 与 [swapsWidthHeight] 不是一回事：那个是容器元数据的自动旋转（决定解码后的帧方向），
     * 这个是用户点「旋转画面」叠加在 View 上的旋转。
     */
    fun isQuarterTurn(degrees: Int): Boolean = normalizeRotation(degrees) % 180 != 0

    /**
     * 叠加手动旋转后 TextureView 的布局宽高。
     *
     * [visualWidth] / [visualHeight] 是按「旋转后的视觉比例」适配出来的宽高；
     * 旋转 90/270 时 View 还没转，布局宽高与视觉宽高相反（View 转 90° 后占位 = 原高 × 原宽），
     * 这样 `View.rotation` 生效后的画面才正好落在适配出来的视觉矩形里。
     */
    fun rotatedLayoutSize(visualWidth: Int, visualHeight: Int, degrees: Int): IntArray =
        if (isQuarterTurn(degrees)) intArrayOf(visualHeight, visualWidth)
        else intArrayOf(visualWidth, visualHeight)

    /**
     * 非圆屏：按视频比例等比 fit 进可用区域（留黑边，不裁切、不拉伸）。
     *
     * @return `intArrayOf(width, height)`；区域非法时返回 null
     */
    fun fit(ratio: Float, areaWidth: Int, areaHeight: Int): IntArray? {
        if (areaWidth <= 0 || areaHeight <= 0) return null
        val safeRatio = sanitizeRatio(ratio)
        val areaRatio = areaWidth.toFloat() / areaHeight.toFloat()
        return if (safeRatio > areaRatio) {
            intArrayOf(areaWidth, (areaWidth / safeRatio).toInt())
        } else {
            intArrayOf((areaHeight * safeRatio).toInt(), areaHeight)
        }.takeIf { it[0] > 0 && it[1] > 0 }
    }

    /**
     * 圆屏：取视频在圆形屏幕里的内接矩形（公式与 `PlayerActivity.changeVideoSize` 一致），
     * 再等比夹进可用区域，避免极端长宽比下内接矩形超出内容区。
     *
     * @param diameter 圆屏直径（调用方传屏幕短边）
     * @return `intArrayOf(width, height)`；参数非法时返回 null
     */
    fun fitRound(ratio: Float, diameter: Int, areaWidth: Int, areaHeight: Int): IntArray? {
        if (diameter <= 0 || areaWidth <= 0 || areaHeight <= 0) return null
        val safeRatio = sanitizeRatio(ratio)
        val heightPerWidth = 1.0 / safeRatio.toDouble()
        val side = Math.sqrt(diameter.toDouble() * diameter / (heightPerWidth * heightPerWidth + 1))
        var width = (side + 0.5).toInt()
        var height = (side * heightPerWidth + 0.5).toInt()
        if (width > areaWidth) {
            height = (height.toLong() * areaWidth / width).toInt()
            width = areaWidth
        }
        if (height > areaHeight) {
            width = (width.toLong() * areaHeight / height).toInt()
            height = areaHeight
        }
        return intArrayOf(width, height).takeIf { it[0] > 0 && it[1] > 0 }
    }

    /**
     * 缩放后画面单边能平移的最大距离（px）。
     *
     * 画面按 [scale] 绕自身中心放大，比可视区 [areaSize] 多出来的那一半就是可拖动余量：
     * 拖到这个上限时画面边缘刚好贴住可视区边缘，再拖就会露底。画面还没盖满可视区时
     * （放大不够）返回 0，画面保持居中。`areaSize` 传整页尺寸而不是内接矩形——四周的
     * 留黑也是可视区的一部分（反馈「放大后被视频自己的黑边框住」）。
     */
    fun maxTranslate(scale: Float, contentSize: Float, areaSize: Float): Float {
        if (contentSize <= 0f || areaSize <= 0f) return 0f
        val extra = scale * contentSize - areaSize
        return if (extra > 0f) extra / 2f else 0f
    }

    /**
     * 把平移量夹进 [maxTranslate] 允许的对称范围。
     *
     * `coerceIn(-0f, 0f)` 与 `coerceIn(0f, 0f)` 都合法，所以 [scale] ≤ 1 时结果恒为 0，
     * 不会出现区间上下限反了抛 `IllegalArgumentException` 的情况。
     */
    fun clampTranslate(translate: Float, scale: Float, contentSize: Float, areaSize: Float): Float {
        val max = maxTranslate(scale, contentSize, areaSize)
        return translate.coerceIn(-max, max)
    }
}
