package com.RobinNotBad.BiliClient.player.audio

import android.media.audiofx.Equalizer
import com.RobinNotBad.BiliClient.util.Logu

/**
 * 听歌模式系统级 Equalizer 包装器。
 *
 * 兼容 minSdk 19 与部分精简手表 ROM（部分手表系统删掉了 AudioEffect 服务，
 * 初始化 Equalizer 会抛 `RuntimeException` / `UnsupportedOperationException`）：
 * 所有系统调用均包在 try/catch 内，硬件不支持时静默降级为原声，绝不崩溃。
 */
class AudioEqController {
    companion object {
        private const val TAG = "AudioEqController"
    }

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = 0
    private var currentPreset: AudioEqPreset = AudioEqPreset.ORIGINAL

    /** 绑定到当前音频会话并立即应用当前预设。 */
    fun attach(audioSessionId: Int, preset: AudioEqPreset) {
        currentPreset = preset
        if (audioSessionId <= 0) {
            release()
            return
        }
        if (preset == AudioEqPreset.ORIGINAL) {
            // 原声时主动关闭并释放硬件音效，省电且避免底噪
            release()
            attachedSessionId = audioSessionId
            return
        }
        if (attachedSessionId != audioSessionId || equalizer == null) {
            release()
            attachedSessionId = audioSessionId
            equalizer = try {
                Equalizer(0, audioSessionId)
            } catch (t: Throwable) {
                Logu.d(TAG, "设备不支持硬件 Equalizer，已静默降级：${t.message}")
                null
            }
        }
        applyPresetInternal(preset)
    }

    /** 运行中切换预设（沿用已绑定的 audioSessionId）。 */
    fun applyPreset(preset: AudioEqPreset) {
        currentPreset = preset
        if (attachedSessionId > 0) {
            attach(attachedSessionId, preset)
        }
    }

    private fun applyPresetInternal(preset: AudioEqPreset) {
        val eq = equalizer ?: return
        try {
            if (preset == AudioEqPreset.ORIGINAL) {
                eq.enabled = false
                return
            }
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            if (bands <= 0 || range == null || range.size < 2) return
            val minLevel = range[0]
            val maxLevel = range[1]
            for (b in 0 until bands) {
                val bandShort = b.toShort()
                val centerHz = (eq.getCenterFreq(bandShort) / 1000).coerceAtLeast(30)
                val target = preset.bandLevelForHz(centerHz, minLevel, maxLevel)
                eq.setBandLevel(bandShort, target)
            }
            eq.enabled = true
        } catch (t: Throwable) {
            Logu.d(TAG, "应用 EQ 预设失败（忽略）：${t.message}")
        }
    }

    fun release() {
        val eq = equalizer
        equalizer = null
        if (eq != null) {
            try {
                eq.enabled = false
            } catch (_: Throwable) {
            }
            try {
                eq.release()
            } catch (_: Throwable) {
            }
        }
    }
}
