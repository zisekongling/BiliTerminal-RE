package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * 圆屏判断与圆屏布局开关。
 *
 * 通用布局优先使用用户选择；未设置时先看系统报告，再处理部分手表的圆屏漏报。
 */
object RoundScreenCompat {
    /** 与常见手表圆屏的宽高比下限；接近正方形才继续按型号判断。 */
    private const val MIN_ROUND_RATIO = 0.97f
    /** 手表圆屏短边通常不超过 360dp；大屏设备即使型号命中也不兜底。 */
    private const val MAX_SHORT_EDGE_DP = 360f

    /**
     * 仅在系统未上报圆屏时兜底的**确切圆屏型号**白名单。
     *
     * 不能按品牌泛化，也不能把「方形手表」直接当圆屏：小天才/步步高等儿童方屏表、
     * 方形 Wear 手表（反馈 #869 的 XTC 240×240 方屏）都会因此被套上圆屏布局。
     * 未知型号宁可先按方屏显示，由用户在设置里手动开启圆屏适配。
     */
    private val ROUND_WATCH_MODELS = arrayOf("oww251", "leo-bx9")

    /**
     * 纯几何与型号判断，方便单测；不访问 Context。
     *
     * 尺寸不接近正方形、超过手表尺寸上限、或型号不在确切白名单里一律返回 false。
     */
    internal fun isLikelyRoundWatch(
        widthPx: Int,
        heightPx: Int,
        density: Float,
        brandHints: String
    ): Boolean {
        if (widthPx <= 0 || heightPx <= 0 || density <= 0f) return false
        val shortSide = minOf(widthPx, heightPx).toFloat()
        val longSide = maxOf(widthPx, heightPx).toFloat()
        if (shortSide / longSide < MIN_ROUND_RATIO) return false
        if (shortSide / density > MAX_SHORT_EDGE_DP) return false
        val tokens = brandHints.lowercase(java.util.Locale.ROOT).split(Regex("[^a-z0-9-]+"))
        return tokens.any { it in ROUND_WATCH_MODELS }
    }

    /** 系统是否明确报告了圆屏；API 23 以下没有该字段。 */
    fun reportedRound(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return runCatching { context.resources.configuration.isScreenRound }.getOrDefault(false)
    }

    private fun deviceBrandHints(): String = listOf(
        Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE, Build.PRODUCT
    ).joinToString(" ").lowercase(java.util.Locale.ROOT)

    private fun displaySpecs(context: Context): Triple<Int, Int, Float> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        runCatching { wm?.defaultDisplay?.getRealMetrics(metrics) }
        val fallback = context.resources.displayMetrics
        // 应用内改界面密度时，部分 ROM 会把 resources 的宽高重算得比真实屏幕还大；
        // 物理值与资源值逐轴取小，真实屏与多窗口都能拿到稳定尺寸（RoundScreenCompat 兜底）。
        val width = smallerValidPx(metrics.widthPixels, fallback.widthPixels)
        val height = smallerValidPx(metrics.heightPixels, fallback.heightPixels)
        val density = when {
            metrics.density > 0f -> metrics.density
            else -> fallback.density
        }
        return Triple(width, height, density)
    }

    /** 两个来源的像素值逐轴取较小有效值；任一侧无效（<=0）就用另一侧。 */
    internal fun smallerValidPx(primary: Int, secondary: Int): Int = when {
        primary <= 0 && secondary <= 0 -> 0
        primary <= 0 -> secondary
        secondary <= 0 -> primary
        else -> minOf(primary, secondary)
    }

    /** 系统明确报告圆屏时无需进一步探测。只有漏报兜底依赖设备特征。 */
    fun roundModeDefault(context: Context): Boolean = runCatching {
        if (reportedRound(context)) {
            true
        } else if (!OptionalFeatures.inputRoundFallback()) {
            false
        } else {
            val (widthPx, heightPx, density) = displaySpecs(context)
            isLikelyRoundWatch(
                widthPx = widthPx,
                heightPx = heightPx,
                density = density,
                brandHints = deviceBrandHints()
            )
        }
    }.getOrDefault(false)

    /** 已并入通用的页面只看这一处，不再读取旧的播放器、媒体等分项存档。 */
    fun isRoundModeEnabled(context: Context): Boolean =
        resolveRoundOption(SettingsKeys.UI_ROUND) { roundModeDefault(context) }

    /** 兼容旧页面的调用名。不能再把系统报告与开关取或，否则手动关闭在圆表上无效。 */
    fun isRoundScreen(context: Context): Boolean = isRoundModeEnabled(context)

    /** 手动关掉同样是显式选择，不探测设备，也不把自动结果写入偏好。 */
    internal inline fun resolveMode(explicit: Boolean?, autoEnable: () -> Boolean): Boolean =
        explicit ?: autoEnable()

    /** 普通视频的内接圆缩放属于播放器画面偏好，不属于圆屏布局。 */
    fun isPlayerRoundVideoFitEnabled(): Boolean = runCatching {
        SharedPreferencesUtil.getBoolean(SettingsKeys.PLAYER_UI_ROUND_VIDEO_FIT, false)
    }.getOrDefault(false)

    /** 单独设置过的开、关都优先；仅读取时不把继承状态固化为用户选择。 */
    internal inline fun resolveRoundOption(key: String, fallback: () -> Boolean): Boolean =
        resolveMode(explicitBoolean(key), fallback)

    fun isTopbarRoundEnabled(context: Context): Boolean =
        resolveRoundOption(SettingsKeys.UI_ROUND_TOPBAR) { isRoundModeEnabled(context) }

    fun isReplyRoundEnabled(context: Context): Boolean =
        resolveRoundOption(SettingsKeys.UI_ROUND_REPLY) { isRoundModeEnabled(context) }

    fun isImageRoundEnabled(context: Context): Boolean =
        resolveRoundOption(SettingsKeys.UI_ROUND_IMAGE) { isRoundModeEnabled(context) }

    /** 批量只写本页五项与推荐边距，保留独立的播放器画面偏好。 */
    fun applyAllRoundAdaptations(enabled: Boolean) {
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND_LIST_EFFECT, enabled)
        applyRoundLayout(enabled)
    }

    /** 「布局与尺寸」的恢复默认只重置本机布局，保留可迁移的圆屏列表偏好。 */
    fun resetRoundLayout() = applyRoundLayout(false)

    private fun applyRoundLayout(enabled: Boolean) {
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND, enabled)
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND_TOPBAR, enabled)
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND_REPLY, enabled)
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROUND_IMAGE, enabled)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_H, if (enabled) 5 else 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_TOP, if (enabled) 3 else 0)
        SharedPreferencesUtil.putInt(SettingsKeys.PADDING_BOTTOM, 0)
    }

    private fun explicitBoolean(key: String): Boolean? =
        if (SharedPreferencesUtil.contains(key)) SharedPreferencesUtil.getBoolean(key, false) else null
}
