package com.RobinNotBad.BiliClient.player.audio

import android.media.audiofx.LoudnessEnhancer
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 听歌模式「软件音量超过 100」的放大器：系统级 LoudnessEnhancer 包装。
 *
 * 兼容 minSdk 19 与部分精简手表 ROM（部分手表系统删掉了 AudioEffect 服务，初始化会抛
 * `RuntimeException` / `UnsupportedOperationException`）：所有系统调用都包在 try/catch 内，
 * 硬件不支持时静默降级并返回 false，由调用方按 100% 处理并提示用户，绝不崩溃。
 *
 * 超过 100 的档位是有损的：系统只做整体抬升，不做限幅，音源本身已接近满刻度时会削波。
 */
class AudioGainController {
    companion object {
        private const val TAG = "AudioGainController"
    }

    private var enhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = 0

    /**
     * 绑定到当前音频会话并应用放大。
     *
     * @param boostMillibels 目标增益（毫贝）；小于等于 0 表示不放大，直接关闭并释放。
     * @return 是否真的生效。不需要放大时恒为 true；需要放大但设备不支持时为 false。
     */
    fun attach(audioSessionId: Int, boostMillibels: Int): Boolean {
        if (boostMillibels <= 0 || audioSessionId <= 0) {
            release()
            if (audioSessionId > 0) attachedSessionId = audioSessionId
            return boostMillibels <= 0
        }
        if (attachedSessionId != audioSessionId || enhancer == null) {
            release()
            attachedSessionId = audioSessionId
            enhancer = try {
                LoudnessEnhancer(audioSessionId)
            } catch (t: Throwable) {
                Logu.d(TAG, "设备不支持 LoudnessEnhancer，已降级：${t.message}")
                null
            }
            if (enhancer == null) return false
        }
        return apply(boostMillibels)
    }

    /** 在已绑定的会话上改放大值；小于等于 0 时关闭并释放。返回是否生效。 */
    fun apply(boostMillibels: Int): Boolean {
        val target = enhancer ?: return false
        if (boostMillibels <= 0) {
            release()
            return true
        }
        return try {
            target.setTargetGain(boostMillibels)
            target.enabled = true
            true
        } catch (t: Throwable) {
            Logu.d(TAG, "设置音量放大失败（忽略）：${t.message}")
            release()
            false
        }
    }

    fun release() {
        val target = enhancer
        enhancer = null
        attachedSessionId = 0
        if (target != null) {
            try {
                target.enabled = false
            } catch (_: Throwable) {
            }
            try {
                target.release()
            } catch (_: Throwable) {
            }
        }
    }
}
