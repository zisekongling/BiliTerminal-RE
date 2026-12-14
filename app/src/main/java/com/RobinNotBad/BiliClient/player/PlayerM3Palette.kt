package com.RobinNotBad.BiliClient.player

import android.content.Context
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs

/**
 * 视频上的中性色：从**主题属性**取，而不是直接读 `@color/player_m3_*`。
 *
 * 这样「界面风格 = 经典」时，`ThemeOverlay.ReBili.UiStyle.Classic` 把同一批属性换成 PR #48 之前的
 * 取值，播放器代码一行不用改。页面创建时取一次，逐帧绘制时直接读色值。
 */
internal class PlayerM3Palette(context: Context) {
    val onSurface = ThemeAttrs.color(context, R.attr.playerOnSurface)
    val onSurfaceVariant = ThemeAttrs.color(context, R.attr.playerOnSurfaceVariant)
    val container = ThemeAttrs.color(context, R.attr.playerSurfaceContainer)
    val containerHigh = ThemeAttrs.color(context, R.attr.playerSurfaceContainerHigh)
    val outline = ThemeAttrs.color(context, R.attr.playerOutlineVariant)
}
