package com.RobinNotBad.BiliClient.player.audio

import kotlin.math.abs
import kotlin.math.ln

/** 频段索引取决于硬件：只能编辑当前音频会话实际报告的频段布局。 */
data class AudioEqLayout(val lowMb: Int, val highMb: Int, val frequenciesHz: List<Int>) {
    fun usable() = lowMb in Short.MIN_VALUE.toInt()..0 && highMb in 0..Short.MAX_VALUE.toInt() &&
        lowMb < highMb && frequenciesHz.size in 1..MAX_BANDS &&
        frequenciesHz.all { it > 0 } && frequenciesHz.distinct().size == frequenciesHz.size

    fun clamp(mb: Int) = mb.coerceIn(lowMb, highMb)

    companion object { const val MAX_BANDS = 64 }
}

/** 按中心频率（Hz）持久化，不按索引。不同输出设备或固件的频段表可能不同。 */
class AudioEqCurve private constructor(private val points: Map<Int, Int>) {
    val isEmpty get() = points.isEmpty()

    fun levels(layout: AudioEqLayout): List<Int> = layout.frequenciesHz.map { hz ->
        val mb = points[hz] ?: points.minByOrNull {
            abs(ln(it.key.toDouble() / hz))
        }?.value ?: 0
        layout.clamp(mb)
    }

    fun encode() = points.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }

    companion object {
        val EMPTY = AudioEqCurve(emptyMap())

        fun from(layout: AudioEqLayout, levels: List<Int>): AudioEqCurve? {
            if (!layout.usable() || levels.size != layout.frequenciesHz.size) return null
            return AudioEqCurve(layout.frequenciesHz.zip(levels.map(layout::clamp)).toMap())
        }

        fun decode(raw: String?): AudioEqCurve {
            if (raw.isNullOrEmpty() || raw.length > 2048) return EMPTY
            val tokens = raw.split(',')
            if (tokens.size > AudioEqLayout.MAX_BANDS) return EMPTY
            val points = sortedMapOf<Int, Int>()
            for (token in tokens) {
                val pair = token.split(':', limit = 2)
                val hz = pair.firstOrNull()?.toIntOrNull() ?: return EMPTY
                val mb = pair.getOrNull(1)?.toIntOrNull() ?: return EMPTY
                if (hz <= 0 || mb !in Short.MIN_VALUE.toInt()..Short.MAX_VALUE.toInt() || points.put(hz, mb) != null) return EMPTY
            }
            return AudioEqCurve(points)
        }
    }
}

/** 对话框仅持有一次会话的草稿；取消或退出不改变实际声音。 */
data class AudioEqEditorState(
    val sessionId: Int, val layout: AudioEqLayout, val currentLevels: List<Int>,
    val savedCustom: AudioEqCurve, val playbackGeneration: Int = 0,
    val activePreset: AudioEqPreset = AudioEqPreset.ORIGINAL,
)

/** 草稿图与硬件共用一套计算，切换模板时看到的就是应用时的目标增益。 */
internal fun AudioEqPreset.levelsFor(layout: AudioEqLayout, custom: AudioEqCurve): List<Int> =
    if (this == AudioEqPreset.CUSTOM) custom.levels(layout) else layout.frequenciesHz.map {
        bandLevelForHz(it, layout.lowMb.toShort(), layout.highMb.toShort()).toInt()
    }
