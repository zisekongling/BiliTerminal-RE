package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.view.PaddingSettings

/**
 * P5 屏幕配置构建器：复用既有圆屏设置、三格边距（[PaddingSettings]）与自定义 DPI，
 * 输出不可变 [ScreenProfile]。
 *
 * 严格约束：只读取系统 `densityDpi` 与用户显式 `DENSITY` 设置，**绝不**从物理 PPI 推算逻辑密度。
 */
object ScreenProfileFactory {

    fun fromContext(context: Context): ScreenProfile {
        val res = context.resources
        val dm = res.displayMetrics
        val cfg = res.configuration
        val widthPx = dm.widthPixels.coerceAtLeast(1)
        val heightPx = dm.heightPixels.coerceAtLeast(1)
        val isRound = Build.VERSION.SDK_INT >= 23 && cfg.isScreenRound
        val shape = when {
            isRound -> ScreenShape.ROUND
            widthPx == heightPx -> ScreenShape.SQUARE
            else -> ScreenShape.RECT
        }
        val customDpi = SharedPreferencesUtil.getInt(SettingsKeys.DENSITY, -1).takeIf { it >= 72 }
        val roundAdapt = SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, isRound)

        val paddings = PaddingSettings.readPercents()
        val padH = (widthPx * paddings.h / 100f).toInt().coerceAtLeast(0)
        val padTop = (heightPx * paddings.top / 100f).toInt().coerceAtLeast(0)
        val padBottom = (heightPx * paddings.bottom / 100f).toInt().coerceAtLeast(0)

        val lowPower = if (Build.VERSION.SDK_INT >= 21) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        } else {
            false
        }
        val tier = when {
            Build.VERSION.SDK_INT < 23 -> PerformanceTier.LOW
            widthPx * heightPx <= 320 * 320 -> PerformanceTier.LOW
            else -> PerformanceTier.STANDARD
        }

        return ScreenProfile(
            shape = shape,
            availableWidthPx = widthPx,
            availableHeightPx = heightPx,
            systemDensityDpi = dm.densityDpi,
            customDensityDpi = customDpi,
            fontScale = cfg.fontScale,
            safeInsetsPx = SafeInsetsPx(left = padH, top = padTop, right = padH, bottom = padBottom),
            apiLevel = Build.VERSION.SDK_INT,
            performanceTier = tier,
            lowPowerMode = lowPower,
            roundAdaptEnabled = roundAdapt
        )
    }
}
