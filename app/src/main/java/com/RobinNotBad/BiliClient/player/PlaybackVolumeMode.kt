package com.RobinNotBad.BiliClient.player

import android.content.Context
import com.RobinNotBad.BiliClient.util.BluetoothOutput
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/**
 * 「声音输出」这一档的读写与落地（26.12.08，反馈 #460）。
 *
 * [AudioOutputPolicy] 是纯策略，[BluetoothOutput] 管蓝牙判定，这里是两者与存档之间的那层胶水：
 * 播放页/短视频页只问「这一刻该下发多少增益」，不必各自去拼存档、拼蓝牙。
 */
object PlaybackVolumeMode {

    /** 上一次打过的日志行，避免拖动滑条时每 1% 刷一行。 */
    @Volatile
    private var lastLogged: String = ""

    fun current(context: Context): String = AudioOutputPolicy.normalize(
        SharedPreferencesUtil.getString(SettingsKeys.AUDIO_OUTPUT, AudioOutputPolicy.MODE_NORMAL)
    )

    fun setMode(context: Context, mode: String) {
        SharedPreferencesUtil.putStringSync(SettingsKeys.AUDIO_OUTPUT, AudioOutputPolicy.normalize(mode))
    }

    /**
     * 存档增益 → 此刻该下发的增益。
     *
     * 非「正常」档时打一条 audio-output 日志（同一组合只打一次），
     * 这是 L1 验收要看的那行「输出模式=mute 蓝牙=未连接 存档=60% 下发=0%」。
     */
    fun effectivePercent(context: Context, storedPercent: Int): Int {
        val mode = current(context)
        val bluetooth = mode == AudioOutputPolicy.MODE_BT_ONLY && BluetoothOutput.isBluetoothConnected(context)
        val effective = AudioOutputPolicy.effectivePercent(mode, storedPercent, bluetooth)
        if (mode != AudioOutputPolicy.MODE_NORMAL) {
            val line = "输出模式=" + mode + " 蓝牙=" + (if (bluetooth) "已连接" else "未连接") +
                " 存档=" + PlayerVolumePolicy.sanitize(storedPercent) + "% 下发=" + effective + "%"
            if (line != lastLogged) {
                lastLogged = line
                Logu.d("audio-output", line)
            }
        }
        return effective
    }

    /** 静音档要不要连通知提示音一起关掉（见 [AudioOutputPolicy.isSilenced]）。 */
    fun isSilenced(context: Context): Boolean = AudioOutputPolicy.isSilenced(current(context))
}
