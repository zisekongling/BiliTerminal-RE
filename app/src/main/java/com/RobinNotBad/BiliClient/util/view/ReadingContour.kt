package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 只在阅读页使用物理显示几何。旧校准数据不参与布局，也不写入任何偏好。 */
internal object ReadingContour {
    @Suppress("DEPRECATION")
    fun display(context: Context): ScreenProfile {
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        return ScreenProfile(metrics.widthPixels, metrics.heightPixels, display.rotation)
    }

    fun current(context: Context): ScreenProfile? {
        val enabled = if (SharedPreferencesUtil.contains(SettingsKeys.UI_ROUND)) {
            SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROUND, false)
        } else RoundScreenCompat.isRoundScreen(context)
        return if (enabled) ReadingBand.physicalContour(display(context)) else null
    }
}
