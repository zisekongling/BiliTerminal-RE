package com.RobinNotBad.BiliClient.util.view

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

object ScreenCalibration {
    val raw: String get() = SharedPreferencesUtil.getString(SettingsKeys.SCREEN_PROFILE, "").orEmpty()

    fun save(profile: ScreenProfile?) {
        require(profile == null || profile.valid())
        SharedPreferencesUtil.putString(SettingsKeys.SCREEN_PROFILE, profile?.encode().orEmpty())
    }

    @Suppress("DEPRECATION")
    fun screen(context: Context): ScreenProfile {
        val display = (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay
        val m = DisplayMetrics()
        display.getRealMetrics(m)
        return ScreenProfile(m.widthPixels, m.heightPixels, display.rotation)
    }

    fun current(context: Context): ScreenProfile? {
        val saved = ScreenProfile.decode(raw) ?: return null
        val size = screen(context)
        return saved.atRotation(size.rotation).takeIf {
            it.width == size.width && it.height == size.height
        }
    }
}
