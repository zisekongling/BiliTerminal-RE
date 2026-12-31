package com.RobinNotBad.BiliClient.player

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import androidx.annotation.RequiresApi
import com.RobinNotBad.BiliClient.util.Logu
import tv.danmaku.ijk.media.player.IjkMediaPlayer

/** 1080P60 的选流只决定编码和尺寸，具体解码器等 IJK 准备媒体时在解码线程选择。 */
internal object DashCodecSelector {
    data class Candidate(val name: String, val supports60: Boolean, val measuredMin: Double?)

    /** 系统缺少性能表、候选能力相同或 IJK 选中的条目无法核对时，优先沿用默认选择。 */
    fun choose(original: String?, candidates: List<Candidate>): String? {
        val best = candidates.filter { it.supports60 }.maxByOrNull { it.measuredMin ?: 0.0 }
            ?: return original
        if (original == null) return best.name
        val current = candidates.firstOrNull { it.name == original } ?: return original
        if (!current.supports60) return best.name
        val offered = best.measuredMin ?: return original
        val existing = current.measuredMin ?: return original
        return if (offered >= 60.0 && offered > existing) best.name else original
    }

    fun install(player: IjkMediaPlayer, width: Int, height: Int) {
        if (Build.VERSION.SDK_INT < 29 || width <= 0 || height <= 0) return
        player.setOnMediaCodecSelectListener { mp, mime, profile, level ->
            val original = IjkMediaPlayer.DefaultMediaCodecSelector.sInstance
                .onMediaCodecSelect(mp, mime, profile, level)
            if (mime != "video/avc" && mime != "video/hevc") return@setOnMediaCodecSelectListener original
            val options = runCatching { candidates(mime, profile, level, width, height) }.getOrDefault(emptyList())
            val selected = choose(original, options)
            Logu.i("播放", "DASH>硬解器 $mime ${width}x$height 默认=$original 选择=$selected 能力=$options")
            selected
        }
    }

    @RequiresApi(29)
    private fun candidates(mime: String, profile: Int, level: Int, width: Int, height: Int): List<Candidate> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.mapNotNull { info ->
            runCatching {
                if (info.isEncoder || info.isAlias || !info.isHardwareAccelerated ||
                    info.isSoftwareOnly || mime !in info.supportedTypes) return@mapNotNull null
                val caps = info.getCapabilitiesForType(mime)
                if (caps.isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback) ||
                    caps.isFeatureRequired(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback)) return@mapNotNull null
                val video = caps.videoCapabilities ?: return@mapNotNull null
                val supported = video.areSizeAndRateSupported(width, height, 60.0) &&
                    !DashCodecFormatGuard.rulesOut(caps, mime, profile, level, width, height)
                val measured = if (supported) video.getAchievableFrameRatesFor(width, height)?.lower else null
                Candidate(info.name, supported, measured?.takeIf { it.isFinite() && it > 0.0 })
            }.getOrNull()
        }
}
