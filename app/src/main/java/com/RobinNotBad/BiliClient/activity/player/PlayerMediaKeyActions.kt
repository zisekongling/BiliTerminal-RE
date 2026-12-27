package com.RobinNotBad.BiliClient.activity.player

import android.view.KeyEvent

// API19 前台按键兜底和 API21+ 系统媒体会话共用同一组明确动作；只有组合键才翻转。
internal fun PlayerActivity.playFromMediaKey() {
    if (!isPlaying) playerResume(fromUser = true)
}

internal fun PlayerActivity.pauseFromMediaKey() {
    // 已经被后台策略暂停时，用户明确的暂停仍应阻止回到前台后自动续播。
    autoResumeVetoed = true
    if (isPlaying) playerPause()
}

internal fun PlayerActivity.skipFromMediaKey(forward: Boolean): Boolean {
    val skipped = if (forward) playNextFromQueue() else playPreviousFromQueue()
    if (skipped) return true
    val page = currentPageIndex + if (forward) 1 else -1
    if (!hasMultiplePages() || page !in pagenames!!.indices) return false
    switchToPage(page)
    return true
}

internal fun PlayerActivity.performFallbackMediaKey(key: Int): Boolean {
    when (key) {
        KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> controlVideo()
        KeyEvent.KEYCODE_MEDIA_PLAY -> playFromMediaKey()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> pauseFromMediaKey()
        KeyEvent.KEYCODE_MEDIA_NEXT -> return skipFromMediaKey(true)
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> return skipFromMediaKey(false)
        else -> return false
    }
    return true
}
