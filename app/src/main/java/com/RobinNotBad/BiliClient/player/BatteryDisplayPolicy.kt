package com.RobinNotBad.BiliClient.player

/**
 * 顶栏电量「电池图标 / 百分比数字」的**纯逻辑**：文本与配色档位。
 *
 * 不读资源、不碰 Context（本仓库单测没有 Context），只回答两件事：读到电量后该显示什么文字、
 * 该用哪一档颜色。实际取色、挂闪电图标与显隐都在播放页里做。
 */
object BatteryDisplayPolicy {

    /** 低电阈值：与 `ui/widget/BatteryView` 里「≤20 变红」的口径保持一致。 */
    const val LOW_PERCENT = 20

    /** 百分比文字的配色档位。 */
    enum class Tone { NORMAL, LOW, CHARGING }

    /**
     * 配色档位。充电优先于低电：边充边低电时按充电态显示，否则用户会以为没插上电。
     */
    fun tone(percent: Int, charging: Boolean): Tone = when {
        charging -> Tone.CHARGING
        percent in 0..LOW_PERCENT -> Tone.LOW
        else -> Tone.NORMAL
    }

    /** 百分比文本；读不到电量（<0）时返回 null，调用方据此不显示。 */
    fun text(percent: Int): String? = if (percent < 0) null else "$percent%"
}
