package com.RobinNotBad.BiliClient.player

/**
 * 播放前「未连耳机外放提醒」（反馈 #501）的纯判据与选项映射。
 *
 * 不依赖任何 `android.*` 类型，以便在纯 JVM 单测里覆盖全部分支；
 * 设备类型常量采用 AOSP `AudioDeviceInfo` 的字面量定义。
 */
object SpeakerWarnPolicy {

    // AOSP AudioDeviceInfo.TYPE_* 常量（字面量定义，避免引入 android.media）
    const val TYPE_WIRED_HEADSET = 3
    const val TYPE_WIRED_HEADPHONES = 4
    const val TYPE_BLUETOOTH_SCO = 7
    const val TYPE_BLUETOOTH_A2DP = 8
    const val TYPE_USB_DEVICE = 11
    const val TYPE_USB_HEADSET = 22
    const val TYPE_HEARING_AID = 23
    const val TYPE_BLE_HEADSET = 26
    const val TYPE_BLE_SPEAKER = 27

    /** 弹窗选项枚举，与弹窗列表下标顺序一一对应。 */
    enum class Choice {
        MUTE_PLAY,
        CONTINUE,
        CANCEL
    }

    /** 判断单个输出设备类型是否属于耳机/外接个人听音设备。 */
    fun isHeadsetDeviceType(type: Int): Boolean = when (type) {
        TYPE_WIRED_HEADSET,
        TYPE_WIRED_HEADPHONES,
        TYPE_BLUETOOTH_SCO,
        TYPE_BLUETOOTH_A2DP,
        TYPE_USB_DEVICE,
        TYPE_USB_HEADSET,
        TYPE_HEARING_AID,
        TYPE_BLE_HEADSET,
        TYPE_BLE_SPEAKER -> true
        else -> false
    }

    /** 输出设备列表里是否包含至少一个耳机设备。 */
    fun hasHeadsetOutput(outputTypes: List<Int>): Boolean = outputTypes.any(::isHeadsetDeviceType)

    /**
     * 起播前是否需要弹出外放提醒。
     *
     * 仅在开关打开、本次进入尚未提醒、未连耳机、非静音起播、软件有效增益 > 0
     * 且系统媒体音量不为 0 时提醒。注意 `systemVolume < 0` 表示读取系统音量失败，
     * 此时不视为静音，宁可提醒也不漏报外放。
     */
    fun shouldWarn(
        enabled: Boolean,
        alreadyPrompted: Boolean,
        headsetConnected: Boolean,
        systemVolume: Int,
        effectiveGainPercent: Int,
        silentStart: Boolean
    ): Boolean {
        if (!enabled || alreadyPrompted || headsetConnected || silentStart) return false
        if (systemVolume == 0 || effectiveGainPercent <= 0) return false
        return true
    }

    /**
     * 把系统媒体音量换算为 0~100 的整数百分比；读不到（负数或 max <= 0）返回 null。
     */
    fun volumePercentOrNull(systemVolume: Int, systemVolumeMax: Int): Int? {
        if (systemVolume < 0 || systemVolumeMax <= 0) return null
        return ((systemVolume.toFloat() / systemVolumeMax) * 100f).toInt().coerceIn(0, 100)
    }

    /** 把弹窗点击下标映射为业务动作。 */
    fun choiceAt(index: Int): Choice = when (index) {
        0 -> Choice.MUTE_PLAY
        1 -> Choice.CONTINUE
        else -> Choice.CANCEL
    }
}
