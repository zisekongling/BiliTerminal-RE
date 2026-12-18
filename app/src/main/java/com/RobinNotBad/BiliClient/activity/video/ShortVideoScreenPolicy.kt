package com.RobinNotBad.BiliClient.activity.video

/** 手动切的是当前播放器，不根据视频尺寸、系统旋转开关或其他页面擅自切换。 */
internal object ShortVideoScreenPolicy {
    private fun isLandscape(width: Int, height: Int, systemLandscape: Boolean): Boolean =
        if (width <= 0 || height <= 0 || width == height) systemLandscape else width > height

    fun nextLandscape(request: Boolean?, width: Int, height: Int, systemLandscape: Boolean): Boolean =
        !(request ?: isLandscape(width, height, systemLandscape))

    fun turnViewport(request: Boolean?, software: Boolean, width: Int, height: Int, systemLandscape: Boolean): Boolean =
        software && request != null && width > 0 && height > 0 &&
            request != isLandscape(width, height, systemLandscape)

    /** 已请求系统转向但系统仍未切到目标方向时，需要改用软件旋屏兜底。 */
    fun needsSoftwareFallback(request: Boolean?, software: Boolean, systemLandscape: Boolean): Boolean =
        !software && request != null && request != systemLandscape
}
