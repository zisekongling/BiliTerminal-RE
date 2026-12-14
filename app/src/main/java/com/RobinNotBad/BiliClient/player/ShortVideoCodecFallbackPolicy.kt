package com.RobinNotBad.BiliClient.player

/**
 * 短视频解码方式的纯策略（反馈 #454）：起播时要不要要求硬解、硬解起播失败后要不要回落一次软解。
 *
 * 为什么单独抽出来：这两处判据过去散在短视频页里（而且选项表把 mediacodec 写死 1，判据根本不存在）。
 * 「什么时候该回退」写错的代价很直接——回退多了会把本来能硬解的设备拖成软解（卡、发热），
 * 回退少了用户就永远停在黑屏上，所以判据必须能被单测钉住。
 */
object ShortVideoCodecFallbackPolicy {

    /**
     * 起播时是否要求 MediaCodec 硬解。
     *
     * @param userPrefersHardware 用户在「渲染与解码 → 解码方式」里的选择（默认硬解）
     * @param fallbackTried       本条视频是否已经回退过一次软解
     */
    @JvmStatic
    fun useHardware(userPrefersHardware: Boolean, fallbackTried: Boolean): Boolean =
        userPrefersHardware && !fallbackTried

    /**
     * 这次报错要不要换成软解重来一次。三件全真才回退：没回退过、用户确实选了硬解、
     * 错误是 IJK 的通用「未知媒体错误」壳（what = 1，与 MediaPlayer.MEDIA_ERROR_UNKNOWN 同值；
     * 真正的失败原因在 extra 里）。
     */
    @JvmStatic
    fun shouldFallback(fallbackTried: Boolean, userPrefersHardware: Boolean, what: Int): Boolean =
        !fallbackTried && userPrefersHardware && what == PlayerErrorPolicy.WHAT_UNKNOWN
}
