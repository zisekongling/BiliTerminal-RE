package com.RobinNotBad.BiliClient.service.download

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「断线自动重连」开关的读取点（设置 → 缓存与下载，默认**开**）。
 *
 * 默认开是因为它只影响「失败后要不要再试一次」：关掉的人拿到的是旧行为（一次失败即返回），
 * 打开的人最多多等几秒，换来的是一整段视频不用从 0 重下。
 */
object DownloadReconnectSettings {

    /** 没有存过设置时的默认值。 */
    const val DEFAULT_ENABLED = true

    /** 对齐 Bili23-Downloader：任务级自动重试范围 1..20，默认 6。 */
    const val DEFAULT_MAX_RECONNECTS = DownloadReconnectBudget.MAX_RECONNECTS
    const val MIN_MAX_RECONNECTS = 1
    const val MAX_MAX_RECONNECTS = 20

    fun isEnabled(): Boolean = SharedPreferencesUtil.getBoolean(SettingsKeys.DOWNLOAD_AUTO_RECONNECT, DEFAULT_ENABLED)

    fun clampMaxReconnects(value: Int): Int = value.coerceIn(MIN_MAX_RECONNECTS, MAX_MAX_RECONNECTS)

    fun getMaxReconnects(): Int = clampMaxReconnects(
        SharedPreferencesUtil.getInt(SettingsKeys.DOWNLOAD_MAX_RECONNECTS, DEFAULT_MAX_RECONNECTS)
    )
}
