package com.RobinNotBad.BiliClient.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.RobinNotBad.BiliClient.BiliTerminal

/**
 * 极轻的触感反馈（一次 30ms 的短震）。
 *
 * 26.12 反馈 #479 加的：缩放到上下限还在继续推时震一下，用户不用盯着画面也知道「到头了」。
 * 只在这里统一封装震动，业务代码别再自己 getSystemService(VIBRATOR_SERVICE)。
 * 设备没有震动器、系统把震动关掉、权限被裁掉——一律静默返回，震动失败绝不能影响播放。
 */
object Haptics {
    /** 单次震动时长（毫秒）。太长会像来电，30ms 只有一下轻微的「哒」。 */
    private const val DURATION_MS = 30L

    @SuppressLint("MissingPermission")
    @JvmStatic
    fun tick() {
        val context = BiliTerminal.context ?: return
        try {
            val vibrator = vibratorOf(context) ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(DURATION_MS, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(DURATION_MS)
            }
        } catch (e: Exception) {
            Logu.w("Haptics", "震动失败：" + e.message)
        }
    }

    /** API 31 起震动器挂在 VibratorManager 下面，更老的系统直接取 Vibrator。 */
    private fun vibratorOf(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
}
