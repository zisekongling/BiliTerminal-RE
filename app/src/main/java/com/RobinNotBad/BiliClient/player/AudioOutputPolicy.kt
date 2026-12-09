package com.RobinNotBad.BiliClient.player

import androidx.annotation.StringRes
import com.RobinNotBad.BiliClient.R

/**
 * 「声音输出」三档（26.12.08，反馈 #460）。
 *
 * 用户要的是「在手表上换一种出声方式」，而不是再要一个音量滑条，所以这一档只决定
 * **要不要出声**，不改用户已经调好的软件增益 [PlayerVolumePolicy]：
 *
 * - [MODE_NORMAL]：按系统媒体音量 × 软件增益出声（默认，与改造前完全一致）。
 * - [MODE_BT_ONLY]：只有连着蓝牙耳机/音箱（A2DP、BLE 耳机、BLE 音箱、SCO 耳麦）才出声，
 *   没连时和 [MODE_MUTE] 一样静音。这样在电梯里拔掉耳机不会突然外放。
 * - [MODE_MUTE]：彻底静音——画面照常播，声音与通知提示音都不出。
 *   不是把增益存成 0：切回 [MODE_NORMAL] 时用户原来的增益必须回来。
 *
 * 纯函数，不碰 android.*（蓝牙是否连着由 [com.RobinNotBad.BiliClient.util.BluetoothOutput] 判断）。
 */
object AudioOutputPolicy {

    const val MODE_NORMAL = "normal"
    const val MODE_BT_ONLY = "bt_only"
    const val MODE_MUTE = "mute"

    /** 三档的顺序即设置页里的显示顺序。 */
    val MODES: List<String> = listOf(MODE_NORMAL, MODE_BT_ONLY, MODE_MUTE)

    /**
     * 脏值一律回落 [MODE_NORMAL]：这一档决定「有没有声音」，
     * 读不懂的存档按正常出声处理，绝不能因为一个坏字符串把用户悄无声息地静音了。
     */
    fun normalize(raw: String?): String = when (raw) {
        MODE_NORMAL -> MODE_NORMAL
        MODE_BT_ONLY -> MODE_BT_ONLY
        MODE_MUTE -> MODE_MUTE
        else -> MODE_NORMAL
    }

    /**
     * 此刻真正该下发给播放器的增益百分比。
     *
     * [gainPercent] 是用户存档的增益，先按 [PlayerVolumePolicy.sanitize] 钳到 0~100 再参与判断；
     * 静音档 / 仅蓝牙未连接档直接返回 0（percentToGain(0) 就是采样乘 0，真静音）。
     */
    fun effectivePercent(mode: String, gainPercent: Int, bluetoothConnected: Boolean): Int {
        val gain = PlayerVolumePolicy.sanitize(gainPercent)
        return when (normalize(mode)) {
            MODE_MUTE -> PlayerVolumePolicy.MIN_PERCENT
            MODE_BT_ONLY -> if (bluetoothConnected) gain else PlayerVolumePolicy.MIN_PERCENT
            else -> gain
        }
    }

    /**
     * 是否要连通知提示音一起关掉。
     *
     * 只认 [MODE_MUTE]：「仅蓝牙」在没连蓝牙时播放静音，但用户还看着屏幕，
     * 追番更新的通知该不该响与「音频从哪出」无关，别顺手一起静音。
     */
    fun isSilenced(mode: String): Boolean = normalize(mode) == MODE_MUTE

    @StringRes
    fun labelRes(mode: String): Int = when (normalize(mode)) {
        MODE_BT_ONLY -> R.string.audio_output_mode_bt_only
        MODE_MUTE -> R.string.audio_output_mode_mute
        else -> R.string.audio_output_mode_normal
    }
}
