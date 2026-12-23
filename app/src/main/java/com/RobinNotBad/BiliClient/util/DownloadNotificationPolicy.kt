package com.RobinNotBad.BiliClient.util

/**
 * 「下载进度与完成通知」开关的纯决策（与 [AudioNotificationPolicy] 同源思路）。
 *
 * `DownloadService` 是前台服务：关掉下载进度与完成通知后，如果 Android 8+ 直接不调
 * `startForeground`，一方面可能撞上 `startForegroundService()` 的 5 秒崩溃义务，另一方面
 * 后台下载会很快被系统回收。因此 Android 8+ 上关通知时改走一条 `IMPORTANCE_NONE` 的静默渠道
 * 继续 `startForeground` 保活（系统不展示通知，下载照常），同时停掉每秒进度刷新、跳过单任务完成
 * 与批次结束通知，也不再弹出通知权限引导；Android 8 以下没有渠道级静默，且不走
 * `startForegroundService`，直接退成普通后台服务即可。
 *
 * 与「下载失败提示」（[SettingsKeys.DOWNLOAD_FAIL_NOTIFY_ENABLE]）各自独立：两项互不牵制。
 */
object DownloadNotificationPolicy {

    /** 落盘键，与通知设置及下载设置里的开关项同源。 */
    const val KEY: String = SettingsKeys.DOWNLOAD_PROGRESS_NOTIFY_ENABLE

    /** 开关默认值：保持"有下载进度与完成通知"的既有行为。 */
    const val DEFAULT_ENABLED: Boolean = true

    /** 正常可见的下载通知渠道（沿用老渠道 id，老用户已有的渠道设置不受影响）。 */
    const val CHANNEL_ID: String = "biliterminal_download"

    /** 关掉通知后用来占住前台服务通知位的静默渠道（IMPORTANCE_NONE，系统不展示）。 */
    const val SILENT_CHANNEL_ID: String = "biliterminal_download_silent"

    /** 前台状态通知该走哪条渠道。 */
    fun channelId(notificationEnabled: Boolean): String =
        if (notificationEnabled) CHANNEL_ID else SILENT_CHANNEL_ID

    /**
     * 是否要调 `startForeground`。Android 8+ 关通知时仍要（静默渠道保活）；
     * Android 8 以下关通知就不上前台，退成普通后台服务。
     */
    fun shouldEnterForeground(notificationEnabled: Boolean, sdkInt: Int): Boolean =
        notificationEnabled || sdkInt >= 26

    /** 是否需要定时刷新下载进度通知。 */
    fun shouldPostProgress(notificationEnabled: Boolean): Boolean = notificationEnabled

    /** 是否发送单任务完成通知和批次结束静音通知。 */
    fun shouldPostCompletion(notificationEnabled: Boolean): Boolean = notificationEnabled

    /** 触发下载时是否要请求通知权限 / 弹「通知权限未开启」引导。 */
    fun shouldRequestPermission(notificationEnabled: Boolean): Boolean = notificationEnabled
}
