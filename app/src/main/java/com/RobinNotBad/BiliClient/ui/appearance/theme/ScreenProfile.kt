package com.RobinNotBad.BiliClient.ui.appearance.theme

import kotlin.math.min

/** 屏幕几何形态。 */
enum class ScreenShape {
    ROUND,
    SQUARE,
    RECT,
    UNKNOWN
}

/** 设备性能等级，用于自动决定玻璃/氛围光/动效等高开销视觉效果的静态回退。 */
enum class PerformanceTier {
    LOW,
    STANDARD,
    HIGH
}

/** 窗口四边安全区（像素）。 */
data class SafeInsetsPx(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0
)

/**
 * 不可变屏幕与设备能力配置快照。
 *
 * 严格约束：
 * - 逻辑密度只能来自系统 `densityDpi` 或用户显式 `customDensityDpi`；
 * - **严禁**根据硬件物理 PPI 推算 Android `densityDpi`。
 */
data class ScreenProfile(
    val shape: ScreenShape,
    val availableWidthPx: Int,
    val availableHeightPx: Int,
    val systemDensityDpi: Int,
    val customDensityDpi: Int? = null,
    val fontScale: Float = 1.0f,
    val safeInsetsPx: SafeInsetsPx = SafeInsetsPx(),
    val apiLevel: Int = 34,
    val performanceTier: PerformanceTier = PerformanceTier.STANDARD,
    val lowPowerMode: Boolean = false,
    val reducedMotion: Boolean = false,
    val roundAdaptEnabled: Boolean = (shape == ScreenShape.ROUND),
    val highContrast: Boolean = false,
    val touchExploration: Boolean = false,
    val lowBattery: Boolean = false
) {
    /** 最终生效的逻辑 DPI（优先使用合法的自定义 DPI，否则用系统 DPI）。 */
    val effectiveDensityDpi: Int
        get() = customDensityDpi?.takeIf { it >= 72 } ?: systemDensityDpi.coerceAtLeast(120)

    /** 逻辑密度比例因子（相对于 160dpi 基准）。 */
    val effectiveDensity: Float
        get() = effectiveDensityDpi / 160f

    /** 有效可用宽度（dp）。 */
    val availableWidthDp: Float
        get() = (availableWidthPx - safeInsetsPx.left - safeInsetsPx.right).coerceAtLeast(0) / effectiveDensity

    /** 有效可用高度（dp）。 */
    val availableHeightDp: Float
        get() = (availableHeightPx - safeInsetsPx.top - safeInsetsPx.bottom).coerceAtLeast(0) / effectiveDensity

    /** 最短可用边（dp）。 */
    val shortestSideDp: Float
        get() = min(availableWidthDp, availableHeightDp)

    /** 是否属于紧凑手表屏（最短边 < 200dp）。 */
    val isCompactWatch: Boolean
        get() = shortestSideDp < 200f

    /** 是否需要触发低功耗/低性能静态回退（关闭重效果与过渡动效）。 */
    val shouldDegradeEffects: Boolean
        get() = lowPowerMode || performanceTier == PerformanceTier.LOW || apiLevel < 21

    companion object {
        /** 典型圆屏手表默认配置（466×466 @ 320dpi）。 */
        fun defaultRoundWatch(): ScreenProfile = ScreenProfile(
            shape = ScreenShape.ROUND,
            availableWidthPx = 466,
            availableHeightPx = 466,
            systemDensityDpi = 320
        )

        /** 典型方屏手表默认配置（378×496 @ 320dpi）。 */
        fun defaultSquareWatch(): ScreenProfile = ScreenProfile(
            shape = ScreenShape.RECT,
            availableWidthPx = 378,
            availableHeightPx = 496,
            systemDensityDpi = 320
        )
    }
}
