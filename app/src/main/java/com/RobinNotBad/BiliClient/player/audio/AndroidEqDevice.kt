package com.RobinNotBad.BiliClient.player.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer

/** 绑定单个播放器会话，不操作全局混音（会话 0）。 */
internal class AndroidEqDevice(session: Int) : EqDevice {
    private val effect = Equalizer(0, session)
    override val hasControl get() = effect.hasControl()
    override val enabled get() = effect.enabled
    override fun setEnabled(value: Boolean) = effect.setEnabled(value) == AudioEffect.SUCCESS

    override fun layout(): AudioEqLayout? {
        val n = effect.numberOfBands.toInt()
        val range = effect.bandLevelRange
        if (n !in 1..AudioEqLayout.MAX_BANDS || range == null || range.size < 2) return null
        return AudioEqLayout(range[0].toInt(), range[1].toInt(),
            List(n) { effect.getCenterFreq(it.toShort()) / 1000 }).takeIf { it.usable() }
    }

    override fun readBand(index: Int) = effect.getBandLevel(index.toShort()).toInt()
    override fun writeBand(index: Int, mb: Int) = effect.setBandLevel(index.toShort(), mb.toShort())
    override fun close() = effect.release()
}
