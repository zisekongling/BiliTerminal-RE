package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.media.AudioManager
import android.os.Build
import com.RobinNotBad.BiliClient.player.SpeakerWarnPolicy

/**
 * 探测当前音频输出状态（是否已连耳机、系统媒体音量档位），供「未连耳机外放提醒」使用。
 *
 * API 23 起使用 [AudioManager.getDevices] 枚举实际输出设备；
 * API 19–22 退回已废弃的 [AudioManager.isWiredHeadsetOn] / `isBluetoothA2dpOn` / `isBluetoothScoOn`。
 */
object AudioOutputDetector {

    /** 系统音频现场快照；读取失败时音量字段为 `-1`。 */
    data class AudioState(
        val headsetConnected: Boolean,
        val systemVolume: Int,
        val systemVolumeMax: Int
    )

    /** 探测当前音频输出设备与媒体音量；异常兜底不抛出。 */
    fun inspect(context: Context): AudioState {
        val manager = try {
            context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        } catch (e: Exception) {
            Logu.w("AudioOutputDetector", "取 AudioManager 失败：" + e.message)
            null
        } ?: return AudioState(headsetConnected = false, systemVolume = -1, systemVolumeMax = -1)

        val headsetConnected = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val types = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
                SpeakerWarnPolicy.hasHeadsetOutput(types)
            } else {
                @Suppress("DEPRECATION")
                (manager.isWiredHeadsetOn || manager.isBluetoothA2dpOn || manager.isBluetoothScoOn)
            }
        } catch (e: Exception) {
            Logu.w("AudioOutputDetector", "检测输出设备失败：" + e.message)
            false
        }

        val systemVolume = try {
            manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        } catch (e: Exception) {
            Logu.w("AudioOutputDetector", "读媒体音量失败：" + e.message)
            -1
        }

        val systemVolumeMax = try {
            manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        } catch (e: Exception) {
            Logu.w("AudioOutputDetector", "读媒体最大音量失败：" + e.message)
            -1
        }

        return AudioState(
            headsetConnected = headsetConnected,
            systemVolume = systemVolume,
            systemVolumeMax = systemVolumeMax
        )
    }
}
