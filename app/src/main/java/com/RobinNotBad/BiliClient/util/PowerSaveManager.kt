package com.RobinNotBad.BiliClient.util

/**
 * 省电模式管理器。
 *
 * 与「高性能模式」（[PerformanceManager]）互斥：开启省电模式时会自动关闭高性能模式；
 * 反过来开启高性能模式时也会清除省电模式，避免两项同时打开产生语义冲突。
 */
object PowerSaveManager {

    @JvmStatic
    fun isEnabled(): Boolean =
        PowerSavePolicy.isPowerSaveEnabled(
            SharedPreferencesUtil.getBoolean(SettingsKeys.POWER_SAVE_MODE, false)
        )

    @JvmStatic
    fun setEnabled(enabled: Boolean) {
        SharedPreferencesUtil.putBoolean(SettingsKeys.POWER_SAVE_MODE, enabled)
        if (enabled && PerformanceManager.isEffectiveHighPerf()) {
            PerformanceManager.setHighPerformanceMode(false)
        }
        Logu.i("PowerSaveManager", "省电模式: $enabled")
    }

    /** 供 [PerformanceManager] 在开启高性能模式时单向复位，避免双向互相回调。 */
    @JvmStatic
    internal fun clearFromHighPerf() {
        if (SharedPreferencesUtil.getBoolean(SettingsKeys.POWER_SAVE_MODE, false)) {
            SharedPreferencesUtil.putBoolean(SettingsKeys.POWER_SAVE_MODE, false)
        }
    }
}
