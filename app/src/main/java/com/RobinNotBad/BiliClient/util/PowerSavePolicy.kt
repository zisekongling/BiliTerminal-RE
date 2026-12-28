package com.RobinNotBad.BiliClient.util

/**
 * 省电模式联动策略（纯逻辑，不碰 Android API，供 JVM 单测直接覆盖）。
 *
 * 硬原则：未开启省电模式时，不破坏现有默认观感（跑马灯、灵动岛动效听从用户原开关）；
 * 开启省电模式后统一收敛高刷动效与高频重绘路径。
 */
object PowerSavePolicy {

    @JvmStatic
    fun isPowerSaveEnabled(stored: Boolean): Boolean = stored

    /** 跑马灯（列表标题 / 弹窗标题）是否允许滚动：用户开关开且未开省电模式。 */
    @JvmStatic
    fun allowMarquee(userEnabled: Boolean, powerSave: Boolean): Boolean = userEnabled && !powerSave

    /** 灵动岛动效（播放呼吸 / 充电闪烁）是否允许：省电模式下关闭持续重绘动效。 */
    @JvmStatic
    fun allowIslandRhythm(powerSave: Boolean): Boolean = !powerSave

    /** 保留旧调用签名兼容：圆屏列表现在是独立的外观偏好，不再受省电或圆屏适配开关影响。 */
    @JvmStatic
    @Deprecated("圆屏列表独立读取 RoundListPreferences")
    @Suppress("UNUSED_PARAMETER")
    fun allowRoundListEffect(userEnabled: Boolean, roundEnabled: Boolean, powerSave: Boolean): Boolean =
        userEnabled
}
