package com.RobinNotBad.BiliClient.player

import android.os.Build

/**
 * 音轨分离缓存（外挂 MediaPlayer 播放纯音频）的倍速能力判定。
 *
 * 主视频是 IJK 的纯视频流，外挂音轨是系统 MediaPlayer；要让倍速下音画同步，两路必须各自变速。
 * 系统 MediaPlayer 从 Android 6.0（API 23）起才有 PlaybackParams.setSpeed，旧系统只能继续锁 1 倍速。
 */
object PlayerExternalAudioSpeedPolicy {
    /** PlaybackParams#setSpeed 可用的最低 API。 */
    const val MIN_SDK_FOR_PLAYBACK_PARAMS = Build.VERSION_CODES.M

    /** 当前系统能否给外挂 MediaPlayer 下发倍速。 */
    fun supportsPlaybackParams(sdkInt: Int): Boolean = sdkInt >= MIN_SDK_FOR_PLAYBACK_PARAMS
}
