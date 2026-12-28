package com.RobinNotBad.BiliClient.ui.appearance

import android.content.Context
import android.content.SharedPreferences
import com.RobinNotBad.BiliClient.util.RoundScreenCompat
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 圆屏列表是独立的外观偏好，不依赖省电模式或圆屏适配的当前值。 */
object RoundListPreferences {
    @Synchronized
    fun isEnabled(context: Context): Boolean =
        readOrInitialize(SharedPreferencesUtil.getSharedPreferences()) {
            RoundScreenCompat.isRoundModeEnabled(context)
        }

    /**
     * 26.12.26 的合并版忽略了旧列表键，但没有删除它：
     * 显式 true/false 都必须保留。仅当键不存在时，按合并版当前圆屏布局状态初始化一次，
     * 立即落盘；以后修改圆屏适配不会悄悄改变列表效果，即使重启也保持这个独立值。
     */
    internal fun readOrInitialize(prefs: SharedPreferences?, currentRoundMode: () -> Boolean): Boolean {
        if (prefs == null) return currentRoundMode()
        val key = SettingsKeys.UI_ROUND_LIST_EFFECT
        if (prefs.contains(key)) {
            // 与 SharedPreferencesUtil 的旧类型兜底一致，坏档不导致页面启动崩溃，也不覆盖它。
            return try {
                prefs.getBoolean(key, false)
            } catch (_: ClassCastException) {
                false
            }
        }
        return currentRoundMode().also { prefs.edit().putBoolean(key, it).apply() }
    }
}
