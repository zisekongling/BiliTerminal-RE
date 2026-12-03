package com.RobinNotBad.BiliClient.player

import android.content.Context
import androidx.core.content.ContextCompat
import com.RobinNotBad.BiliClient.R

/** 视频上的中性色与 XML 控件共用资源，页面创建时取一次，逐帧绘制时直接读色值。 */
internal class PlayerM3Palette(context: Context) {
    val onSurface = ContextCompat.getColor(context, R.color.player_m3_on_surface)
    val onSurfaceVariant = ContextCompat.getColor(context, R.color.player_m3_on_surface_variant)
    val container = ContextCompat.getColor(context, R.color.player_m3_surface_container)
    val containerHigh = ContextCompat.getColor(context, R.color.player_m3_surface_container_high)
    val outline = ContextCompat.getColor(context, R.color.player_m3_outline_variant)
}
