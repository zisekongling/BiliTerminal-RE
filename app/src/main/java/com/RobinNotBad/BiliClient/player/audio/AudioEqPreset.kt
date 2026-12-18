package com.RobinNotBad.BiliClient.player.audio

import kotlin.math.roundToInt

/**
 * 听歌模式音效均衡器预设（纯枚举与增益曲线，零 Android 依赖）。
 */
enum class AudioEqPreset(val storageValue: String) {
    /** 原声直出（关闭 EQ） */
    ORIGINAL("original"),
    /** 重低音（拉升低频，适合节奏感强的曲目） */
    BASS_BOOST("bass_boost"),
    /** 人声清澈（突出中频人声，适合翻唱/播客/说书） */
    VOCAL_CLEAR("vocal_clear"),
    /** 深夜助眠（衰减刺耳高频，柔和低频） */
    NIGHT_SOFT("night_soft"),
    /** 自定义频段由 [AudioEqCurve] 提供，不使用内置预设的固定曲线。 */
    CUSTOM("custom");

    /**
     * 按频段中心频率（Hz）给出归一化增益系数 `[-1.0f, +1.0f]`，
     * 再由 [AudioEqController] 映射到设备 Equalizer 支持的 `[minLevel, maxLevel]` 毫分贝范围。
     */
    fun normalizedGainForHz(centerHz: Int): Float = when (this) {
        ORIGINAL, CUSTOM -> 0f
        BASS_BOOST -> when {
            centerHz <= 120 -> 0.72f
            centerHz <= 350 -> 0.42f
            centerHz <= 1200 -> 0.0f
            centerHz <= 4000 -> 0.12f
            else -> 0.22f
        }
        VOCAL_CLEAR -> when {
            centerHz <= 120 -> -0.22f
            centerHz <= 350 -> -0.05f
            centerHz <= 1500 -> 0.48f
            centerHz <= 4500 -> 0.62f
            else -> 0.10f
        }
        NIGHT_SOFT -> when {
            centerHz <= 120 -> 0.25f
            centerHz <= 350 -> 0.15f
            centerHz <= 1500 -> -0.05f
            centerHz <= 4500 -> -0.35f
            else -> -0.58f
        }
    }

    /** 将归一化系数换算到设备支持的毫分贝档位并限幅。 */
    fun bandLevelForHz(centerHz: Int, minLevel: Short, maxLevel: Short): Short {
        val factor = normalizedGainForHz(centerHz)
        val raw = if (factor >= 0f) {
            (maxLevel.toInt() * factor).roundToInt()
        } else {
            (minLevel.toInt() * (-factor)).roundToInt()
        }
        return raw.coerceIn(minLevel.toInt(), maxLevel.toInt()).toShort()
    }

    companion object {
        fun fromStorage(raw: String?): AudioEqPreset =
            entries.firstOrNull { it.storageValue == raw } ?: ORIGINAL
    }
}
