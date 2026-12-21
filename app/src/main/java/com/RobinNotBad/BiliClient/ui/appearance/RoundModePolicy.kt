package com.RobinNotBad.BiliClient.ui.appearance

/**
 * 听歌页与短视频页的圆屏布局判定（反馈 #688）。
 *
 * 这两页此前只读设置项 `SettingsKeys.UI_ROUND`（默认 false）：圆屏手表没手动打开过「圆屏适配」，
 * 就会把方屏布局直接套进圆表，标题、视频区和进度条被表圈裁掉。
 * 显式设过就完全听用户的（方屏也能开圆屏布局，圆表也能强制回方屏）；
 * 从没设过才跟随设备是不是圆屏。读配置与存档由调用方负责，这里只做纯决策。
 */
object RoundModePolicy {

    /**
     * @param explicitPreference 用户显式设过的 `player_ui_round`；从没设过（存档里没有这个键）传 null。
     * @param deviceRound 当前设备是否为圆屏（API 23 以下拿不到该信息，调用方传 false）。
     */
    fun resolveRoundMode(explicitPreference: Boolean?, deviceRound: Boolean): Boolean =
        explicitPreference ?: deviceRound
}
