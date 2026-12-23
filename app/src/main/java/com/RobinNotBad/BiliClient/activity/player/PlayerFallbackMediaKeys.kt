package com.RobinNotBad.BiliClient.activity.player

import android.view.KeyEvent

/** 仅负责已经分发到播放页的媒体键。处理过的 DOWN 不应再交父类触发系统媒体会话。 */
internal class PlayerFallbackMediaKeys {
    // 记下接手的那一次按压：切 P 后即使在准备中，也不把重复 DOWN / 配对 UP 交给别的接收者。
    private val handled = mutableMapOf<Pair<Int, Int>, Long>()

    fun onDown(key: Int, device: Int, time: Long, repeat: Int, prepared: Boolean, perform: (Int) -> Boolean): Boolean {
        when (key) {
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Unit
            else -> return false
        }
        val slot = device to key
        if (repeat != 0 || handled[slot] == time) return handled[slot] == time
        handled.remove(slot)
        if (!prepared || !perform(key)) return false
        handled[slot] = time
        return true
    }

    fun onUp(key: Int, device: Int, time: Long): Boolean {
        if (handled.isEmpty()) return false
        val slot = device to key
        if (handled[slot] != time) return false
        handled.remove(slot)
        return true
    }
}
