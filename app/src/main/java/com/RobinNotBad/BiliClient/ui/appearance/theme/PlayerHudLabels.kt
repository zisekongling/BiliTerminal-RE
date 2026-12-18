package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import com.RobinNotBad.BiliClient.R

internal object PlayerHudLabels {
    fun name(context: Context, raw: String): String = when (raw) {
        "@player/toggle" -> context.getString(R.string.player_theme_hud_toggle)
        "@player/back" -> context.getString(R.string.player_theme_hud_back)
        "@player/seek_back" -> context.getString(R.string.player_theme_hud_seek_back)
        "@player/seek_forward" -> context.getString(R.string.player_theme_hud_seek_forward)
        "@player/more" -> context.getString(R.string.player_theme_hud_more)
        "@player/lock" -> context.getString(R.string.player_theme_hud_lock)
        "@player/quality" -> context.getString(R.string.player_theme_hud_quality)
        "@player/danmaku" -> context.getString(R.string.player_theme_hud_danmaku)
        "@player/speed" -> context.getString(R.string.player_theme_hud_speed)
        "@player/volume_down" -> context.getString(R.string.player_theme_hud_volume_down)
        "@player/volume_up" -> context.getString(R.string.player_theme_hud_volume_up)
        "@player/loop" -> context.getString(R.string.player_theme_hud_loop)
        "@player/fullscreen" -> context.getString(R.string.player_theme_scene_fullscreen)
        "@player/time_display" -> context.getString(R.string.player_theme_scene_time)
        "@player/subtitles" -> context.getString(R.string.player_theme_scene_subtitle)
        "@player/rotate" -> context.getString(R.string.player_theme_scene_rotate)
        else -> raw
    }
}
