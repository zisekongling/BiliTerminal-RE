package com.RobinNotBad.BiliClient.player

/** 画面横滑的相对位移曲线。底部时间轴始终直接跟手，不经过这里。 */
object PlayerSeekDamping {
    /** 位移 / 画面宽度，左右对称；位移 10% → 1%，50% → 25%，一屏 → 100%。 */
    fun offset(ratio: Float): Float {
        val r = ratio.coerceIn(-1f, 1f)
        return r * kotlin.math.abs(r)
    }
}
