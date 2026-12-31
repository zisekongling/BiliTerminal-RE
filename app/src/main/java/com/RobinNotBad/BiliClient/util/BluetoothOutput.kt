package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * 当前有没有连着蓝牙音频输出（26.12.08，反馈 #460 的「仅蓝牙」档要用）。
 *
 * 判据只认**输出**设备：A2DP 音箱/耳机、BLE 耳机、BLE 音箱、SCO 耳麦。
 * 不读 BluetoothAdapter 的连接列表——那是「配对/连接」层面的状态，与声音到底从哪儿出是两件事
 * （耳机连着但媒体音频没路由过来时，用户听到的仍是手表外放）。
 *
 * API 23 起用 [AudioManager.getDevices]，19~22 退回已废弃的 [AudioManager.isBluetoothA2dpOn]
 * （那两档系统上手表基本只可能是 A2DP）。
 */
object BluetoothOutput {

    private fun audioManager(context: Context): AudioManager? = try {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    } catch (e: Exception) {
        Logu.w("BluetoothOutput", "取 AudioManager 失败：" + e.message)
        null
    }

    /** 现在是否有蓝牙设备在出声。取不到信息时按「没连」处理（宁可静音，也不误外放）。 */
    fun isBluetoothConnected(context: Context): Boolean {
        val manager = audioManager(context) ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Api23.hasBluetoothOutput(manager)
            } else {
                @Suppress("DEPRECATION")
                manager.isBluetoothA2dpOn
            }
        } catch (e: Exception) {
            Logu.w("BluetoothOutput", "读输出设备失败：" + e.message)
            false
        }
    }

    /** 项目自有句柄。旧系统的 EventBus 会反射 Activity 的所有方法，签名不能引用 API 23 类型。 */
    fun interface Registration { fun close() }

    fun watch(context: Context, onChanged: () -> Unit): Registration? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val manager = audioManager(context) ?: return null
        return try {
            Api23.watch(manager, onChanged)
        } catch (e: Exception) {
            Logu.w("BluetoothOutput", "注册输出设备回调失败：" + e.message)
            null
        }
    }

    /** API19–22 不加载本类。API23+ 仍在原 manager 注册、传递同一个回调、用它注销。 */
    @RequiresApi(23)
    private object Api23 {
        fun hasBluetoothOutput(manager: AudioManager): Boolean =
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                when (it.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> true
                    else -> false
                }
            }

        fun watch(manager: AudioManager, onChanged: () -> Unit): Registration {
            val callback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = onChanged()
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = onChanged()
            }
            manager.registerAudioDeviceCallback(callback, null)
            return Registration {
                try {
                    manager.unregisterAudioDeviceCallback(callback)
                } catch (e: Exception) {
                    Logu.w("BluetoothOutput", "注销输出设备回调失败：" + e.message)
                }
            }
        }
    }
}
