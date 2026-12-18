package com.RobinNotBad.BiliClient.player

/** 播放器时间与电量的独立设置。非法/旧存档不放大，也不会让信息消失。 */
internal object PlayerStatusPolicy {
    const val DEFAULT_SCALE = "100"
    val scaleValues = listOf("75", DEFAULT_SCALE, "125", "150")
    val scaleLabels = scaleValues.map { "$it%" }

    fun scale(value: String?): Float =
        (value?.takeIf { it in scaleValues } ?: DEFAULT_SCALE).toInt() / 100f

    fun pin(keep: Boolean, collapsed: Boolean, cardOpen: Boolean, anyEnabled: Boolean) =
        keep && collapsed && !cardOpen && anyEnabled
}
