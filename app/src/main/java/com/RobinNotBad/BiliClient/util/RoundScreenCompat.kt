package com.RobinNotBad.BiliClient.util

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * 圆屏判断与圆屏布局开关。
 *
 * 部分圆屏手表不会在 Configuration 里报告 isScreenRound。这里只补“系统漏报”的情况：
 * 系统已经报告圆屏时仍沿用原来的手动开关行为，不改变已有设备上的布局。
 */
object RoundScreenCompat {
    /** 与常见手表圆屏的宽高比下限；接近正方形才继续按品牌/尺寸判断。 */
    private const val MIN_ROUND_RATIO = 0.97f
    /** 手表圆屏短边通常不超过 360dp；大屏设备即使品牌命中也不兜底。 */
    private const val MAX_SHORT_EDGE_DP = 360f

    private val BRAND_HINTS = arrayOf(
        "oppo", "oplus", "realme", "oneplus", "huawei", "honor",
        "xiaomi", "redmi", "imoo", "xtc", "bbk", "小天才"
    )

    /**
     * 纯几何与设备类型判断，方便单测；不访问 Context。
     */
    internal fun isLikelyRoundWatch(
        widthPx: Int,
        heightPx: Int,
        density: Float,
        watchUi: Boolean,
        brandHints: String
    ): Boolean {
        if (widthPx <= 0 || heightPx <= 0 || density <= 0f) return false
        val shortSide = minOf(widthPx, heightPx).toFloat()
        val longSide = maxOf(widthPx, heightPx).toFloat()
        if (shortSide / longSide < MIN_ROUND_RATIO) return false
        if (shortSide / density > MAX_SHORT_EDGE_DP) return false
        val normalized = brandHints.lowercase()
        return watchUi || BRAND_HINTS.any { normalized.contains(it) }
    }

    /** 系统是否明确报告了圆屏；API 23 以下没有该字段。 */
    fun reportedRound(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return runCatching { context.resources.configuration.isScreenRound }.getOrDefault(false)
    }

    private fun isWatchUi(context: Context): Boolean {
        val hasWatchFeature = runCatching {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
        }.getOrDefault(false)
        if (hasWatchFeature) return true
        return runCatching {
            val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            uiMode?.currentModeType == Configuration.UI_MODE_TYPE_WATCH
        }.getOrDefault(false)
    }

    private fun deviceBrandHints(): String = listOf(
        Build.MANUFACTURER, Build.BRAND, Build.MODEL, Build.DEVICE, Build.PRODUCT
    ).joinToString(" ").lowercase()

    private fun displaySpecs(context: Context): Triple<Int, Int, Float> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        runCatching { wm?.defaultDisplay?.getRealMetrics(metrics) }
        val fallback = context.resources.displayMetrics
        val width = if (metrics.widthPixels > 0) metrics.widthPixels else fallback.widthPixels
        val height = if (metrics.heightPixels > 0) metrics.heightPixels else fallback.heightPixels
        val density = when {
            metrics.density > 0f -> metrics.density
            else -> fallback.density
        }
        return Triple(width, height, density)
    }

    /** 系统漏报、屏幕特征像手表圆屏，且用户没有关掉兜底开关。 */
    fun shouldAutoEnable(context: Context): Boolean = runCatching {
        if (reportedRound(context) || !OptionalFeatures.inputRoundFallback()) {
            false
        } else {
            val (widthPx, heightPx, density) = displaySpecs(context)
            isLikelyRoundWatch(
                widthPx = widthPx,
                heightPx = heightPx,
                density = density,
                watchUi = isWatchUi(context),
                brandHints = deviceBrandHints()
            )
        }
    }.getOrDefault(false)

    /** 设置页未写值时的默认状态。 */
    fun roundModeDefault(context: Context): Boolean = shouldAutoEnable(context)

    /**
     * 当前是否使用圆屏布局。用户显式设置过（开或关）始终优先；没设置过才走自动兜底。
     */
    fun isRoundModeEnabled(context: Context): Boolean = runCatching {
        val explicit = if (SharedPreferencesUtil.contains(SettingsKeys.UI_ROUND)) {
            SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)
        } else {
            null
        }
        resolveMode(explicit) { shouldAutoEnable(context) }
    }.getOrDefault(false)

    /** 手动关掉同样是显式选择，不探测设备，也不把自动结果写入偏好。 */
    internal inline fun resolveMode(explicit: Boolean?, autoEnable: () -> Boolean): Boolean =
        explicit ?: autoEnable()

    /**
     * 菜单等处的圆屏间距判断：保留系统明确报告圆屏时原有行为，并合并圆屏布局开关。
     */
    fun isRoundScreen(context: Context): Boolean =
        reportedRound(context) || isRoundModeEnabled(context)
}
