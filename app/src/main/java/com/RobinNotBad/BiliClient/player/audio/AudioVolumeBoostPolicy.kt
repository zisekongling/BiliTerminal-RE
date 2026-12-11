package com.RobinNotBad.BiliClient.player.audio

import kotlin.math.roundToInt

/**
 * 听歌「软件音量」超过 100 的放大档：纯计算，不碰 Android API（方便 JVM 单测）。
 *
 * ijk 的 `setVolume(left, right)` 只能 0.0~1.0，100% 就是不放大，所以 125% / 150% 这两档
 * 交给系统 [android.media.audiofx.LoudnessEnhancer] 把整个音频会话抬高：
 * 125% ≈ +1.75 dB，150% = +3.5 dB（[MAX_BOOST_MILLIBELS]）。
 *
 * 视频播放器不共用这套上限，仍是 0~100（见 [com.RobinNotBad.BiliClient.player.PlayerVolumePolicy]）。
 */
object AudioVolumeBoostPolicy {

    /** 不放大的上限：100%（与 PlayerVolumePolicy.MAX_PERCENT 一致）。 */
    const val BASE_PERCENT = 100

    /** 听歌软件音量的上限：150%。 */
    const val MAX_PERCENT = 150

    /** 150% 对应的放大：+3.5 dB（毫贝）。再往上小扬声器上削波失真会很明显。 */
    const val MAX_BOOST_MILLIBELS = 3500

    /** 把任意整数百分比钳到 0..[MAX_PERCENT]。 */
    fun clampPercent(percent: Int): Int = percent.coerceIn(0, MAX_PERCENT)

    /** 超过 100 的部分换算成响度增强的目标增益（毫贝）；100 及以下不放大，返回 0。 */
    fun boostMillibels(percent: Int): Int {
        val clamped = clampPercent(percent)
        if (clamped <= BASE_PERCENT) return 0
        val over = (clamped - BASE_PERCENT).toFloat() / (MAX_PERCENT - BASE_PERCENT)
        return (over * MAX_BOOST_MILLIBELS).roundToInt()
    }
}
