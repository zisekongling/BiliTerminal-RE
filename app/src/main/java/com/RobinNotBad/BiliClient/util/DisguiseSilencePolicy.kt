package com.RobinNotBad.BiliClient.util

/**
 * 「伪装时静音并隐藏通知」的**纯判定逻辑**（26.12.13，需求：进入伪装页后静音设备并隐藏通知）。
 *
 * 抽成纯函数是因为这里每一处错判都不报错，只表现为「退出伪装后设备还是没声音」或
 * 「伪装时通知照旧弹出来」——两种都只能靠人撞见，锁不住。判定与 IO 分开，
 * 有 JVM 单测（[com.RobinNotBad.BiliClient.util.DisguiseSilencePolicyTest]）。
 *
 * 真正的音量读写与通知撤销在 [DisguiseSilencer]。
 */
internal object DisguiseSilencePolicy {

    /**
     * `Notification.FLAG_FOREGROUND_SERVICE` 的数值。
     *
     * 这里写字面量而不是引用 `android.app.Notification`：本文件要在纯 JVM 单测里跑，
     * 不引 Android 类。数值与平台常量同为 `0x40`，单测锁住「前台服务通知不撤」这条口径。
     */
    const val FOREGROUND_SERVICE_FLAG = 0x40

    /**
     * 该不该静音：只在**当前媒体音量大于 0** 时动手。
     *
     * 已经静音（用户自己调成了 0、或播放页的「系统音量置零」还在生效）时不再记原值、
     * 也不重复置零——否则退出伪装会把音量"还原"成 0，等于把别人的静音记录覆盖掉。
     */
    fun shouldMute(currentVolume: Int): Boolean = currentVolume > 0

    /**
     * 该不该还原音量：**只在音量仍停在 0 时**还原，且原值必须是正数。
     *
     * 伪装期间用户自己按了音量键（从 0 调上去）说明他接管了音量，这时再覆盖回旧值
     * 会让人觉得"音量键失灵"。`savedVolume < 0` 表示没记过原值；`savedVolume == 0`
     * 说明进来之前设备本来就是静音（正常路径下 [shouldMute] 不会记下这种值，只可能是旧记录），
     * 还原成 0 是白写一次，也不动。
     */
    fun shouldRestore(currentVolume: Int, savedVolume: Int): Boolean =
        savedVolume > 0 && currentVolume == 0

    /**
     * 这条已挂在通知栏的通知能不能撤。
     *
     * 前台服务通知（下载进度 / 后台播放）**不撤**：撤掉它等于让系统以为服务不再前台，
     * 有的 ROM 会顺手把服务杀掉（手表上尤其明显）。它们本来就只显示「正在下载 / 正在播放」，
     * 不会露出消息内容。其余本应用的通知（新消息、追番、低电量、下载完成、媒体控件）一律撤掉。
     */
    fun canHideNotification(flags: Int): Boolean = flags and FOREGROUND_SERVICE_FLAG == 0
}
