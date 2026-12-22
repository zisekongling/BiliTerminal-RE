package com.RobinNotBad.BiliClient.ui.appearance

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.RobinNotBad.BiliClient.BuildConfig
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 通过 `PackageManager` 切换指向 `SplashActivity` 的启动器 `<activity-alias>`。
 *
 * 与纯函数模块 [AppIcon] 拆开，确保档位与切换顺序能在 JVM 单测里直接覆盖。
 */
object AppIconSwitcher {
    private const val TAG = "AppIconSwitcher"

    /**
     * 读取当前系统里处于启用态的图标档位。
     *
     * 若启用态异常（0 个或多个同时启用，或读取抛异常）返回 `null`，
     * 便于设置页决定是否需要重新写入一次来纠偏。
     */
    fun currentEnabled(context: Context, isCoexist: Boolean = BuildConfig.COEXIST): String? {
        return try {
            val pm = context.packageManager
            val defaultIcon = AppIcon.defaultFor(isCoexist)
            val enabled = AppIcon.VALUES.filter { value ->
                val component = ComponentName(context.packageName, AppIcon.fullAliasName(value, isCoexist))
                when (pm.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> value == defaultIcon
                    else -> false
                }
            }
            if (enabled.size == 1) enabled[0] else null
        } catch (t: Throwable) {
            Logu.e(TAG, "读取当前启动器图标状态失败", t)
            null
        }
    }

    /**
     * 切换桌面图标到 [targetValue]。
     *
     * 严格按 [AppIcon.componentChanges] 顺序「先启新再禁旧」，并使用 `DONT_KILL_APP`。
     * 若中途抛出异常，尽量把已改动的组件恢复到原状态并返回 `false`。
     */
    fun apply(context: Context, targetValue: String, isCoexist: Boolean = BuildConfig.COEXIST): Boolean {
        val pm = context.packageManager
        val changes = AppIcon.componentChanges(targetValue, isCoexist)
        val applied = ArrayList<Pair<ComponentName, Int>>(changes.size)
        return try {
            for ((fullClassName, enable) in changes) {
                val component = ComponentName(context.packageName, fullClassName)
                val previousState = pm.getComponentEnabledSetting(component)
                val targetState = if (enable) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                }
                if (previousState != targetState) {
                    pm.setComponentEnabledSetting(component, targetState, PackageManager.DONT_KILL_APP)
                    applied.add(component to previousState)
                }
            }
            true
        } catch (t: Throwable) {
            Logu.e(TAG, "切换应用图标失败，目标=$targetValue", t)
            for ((component, previousState) in applied.asReversed()) {
                try {
                    pm.setComponentEnabledSetting(component, previousState, PackageManager.DONT_KILL_APP)
                } catch (rollbackError: Throwable) {
                    Logu.e(TAG, "回滚启动器图标状态失败: ${component.className}", rollbackError)
                }
            }
            false
        }
    }
}
