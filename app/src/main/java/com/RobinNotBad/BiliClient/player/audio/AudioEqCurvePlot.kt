package com.RobinNotBad.BiliClient.player.audio

import kotlin.math.ln

/** 音乐频率按对数轴排布。每个点是一个实际硬件频段，不表示实测频谱或滤波器响应。 */
internal class AudioEqCurvePlot(private val layout: AudioEqLayout) {
    data class Point(val hz: Int, val x: Float, val y: Float)

    private val order = layout.frequenciesHz.indices.sortedBy { layout.frequenciesHz[it] }
    private val x = if (layout.usable()) {
        val low = ln(layout.frequenciesHz[order.first()].toDouble())
        val width = ln(layout.frequenciesHz[order.last()].toDouble()) - low
        order.map { if (width == 0.0) 0.5f else ((ln(layout.frequenciesHz[it].toDouble()) - low) / width).toFloat() }
    } else emptyList()

    fun points(levels: List<Int>): List<Point> {
        if (x.isEmpty() || order.size != levels.size) return emptyList()
        return order.mapIndexed { i, band -> Point(layout.frequenciesHz[band], x[i], y(levels[band])) }
    }

    fun y(mb: Int): Float = (layout.highMb - layout.clamp(mb)).toFloat() / (layout.highMb - layout.lowMb)
}

/** 对话框草稿：切换预设只更新显示；手动改一个频段才切到自定义。 */
internal class AudioEqDraft(private val state: AudioEqEditorState) {
    var preset = state.activePreset
        private set
    private val bands = state.currentLevels.toMutableList()
    val levels: List<Int> get() = bands.toList()

    fun select(choice: AudioEqPreset): Boolean {
        if (choice == AudioEqPreset.CUSTOM && state.savedCustom.isEmpty) return false
        val next = choice.levelsFor(state.layout, state.savedCustom)
        next.forEachIndexed { i, mb -> bands[i] = mb }
        preset = choice
        return true
    }

    fun editBand(index: Int, mb: Int) {
        val value = state.layout.clamp(mb)
        if (bands[index] != value) {
            bands[index] = value
            preset = AudioEqPreset.CUSTOM
        }
    }

    fun flatten() {
        bands.indices.forEach { bands[it] = 0 }
        preset = AudioEqPreset.CUSTOM
    }
}
