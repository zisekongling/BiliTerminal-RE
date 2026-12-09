package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.BatteryLowPolicy

/**
 * 播放页「低电量提示一键切听视频」的纯判定逻辑（26.12.08）。
 *
 * 复用「设置 → 通知设置 → 低电量」里的总开关与阈值，避免增加重复配置项；
 * 同一次播放只在首次跌破阈值时给一条轻量条幅，并在插电或回充超过滞回回差后重新武装。
 */
object BatteryAudioSavePolicy {

    /** 提示条自动收起时间（毫秒）：不操作时不长久遮挡画面。 */
    const val BANNER_AUTO_HIDE_MS = 8000L

    /**
     * 判断当前是否应当弹出「低电量切听视频」提示。
     */
    @Suppress("LongParameterList")
    fun shouldPrompt(
        enabled: Boolean,
        isAudioOnlyMode: Boolean,
        isLocalAudioFile: Boolean,
        isLiveMode: Boolean,
        isPrepared: Boolean,
        isLocked: Boolean,
        batteryPercent: Int,
        charging: Boolean,
        threshold: Int,
        alreadyPrompted: Boolean
    ): Boolean {
        if (alreadyPrompted || !enabled || !isPrepared) return false
        if (isAudioOnlyMode || isLocalAudioFile || isLiveMode || isLocked) return false
        if (charging || batteryPercent < 0) return false
        return batteryPercent <= threshold
    }

    /**
     * 电量回充超过「阈值 + 滞回」或插上电时解除本轮「已提示」状态，复用 [BatteryLowPolicy.shouldReset]。
     */
    fun shouldRearm(batteryPercent: Int, charging: Boolean, threshold: Int): Boolean =
        BatteryLowPolicy.shouldReset(batteryPercent, charging, threshold)
}
