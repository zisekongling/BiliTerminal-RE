package com.RobinNotBad.BiliClient.player.audio

import com.RobinNotBad.BiliClient.player.PlayQueueMode
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * 听歌服务的不可变状态快照（供 UI、灵动岛、通知栏、MediaSession 订阅）。
 */
data class AudioPlaybackSnapshot(
    val active: Boolean = false,
    val isPlaying: Boolean = false,
    val isPreparing: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPercent: Int = 0,
    val track: AudioTrack? = null,
    val sourceTitle: String = "",
    val layerTitle: String = "",
    val isInNestedLayer: Boolean = false,
    val currentIndex: Int = 0,
    val layerSize: Int = 0,
    val canNext: Boolean = false,
    val canPrevious: Boolean = false,
    val mode: PlayQueueMode = PlayQueueMode.SEQUENTIAL,
    val speed: Float = 1.0f,
    val volumePercent: Int = 100,
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val playingFromCache: Boolean = false,
    val statusText: String = "",
    val errorMessage: String? = null,
    val queueRevision: Int = 0
)

/**
 * 手表听歌页的圆屏 / 方屏几何与弧形进度换算纯函数（零 Android 依赖，可 JVM 单测）。
 *
 * 圆屏设计要点：
 * - 进度弧沿屏幕下半圆或外圈贴合表圈（起点 215° 逆时针扫到 325°，即经过 270° 正下方，
 *   共 110° 或外圈 220°），避免与顶部时钟/灵动岛及左右翻页手势冲突；
 * - 封面直径按 `min(widthDp, heightDp)` 动态缩放，确保任何 320px~480px 圆屏与 240px~360px 方屏
 *   都不会把标题、歌词或主控键挤出视口。
 */
object AudioUiSpec {

    /** 圆屏贴表圈弧形进度条起止角（数学角：0°正右、90°正上、180°正左、270°正下）。 */
    const val ARC_START_DEGREE = 215f   // 左下方
    const val ARC_SWEEP_DEGREE = 110f   // 逆时针经过正下方到 325°（右下方）

    /** 圆屏外圈安全缩进（dp）。 */
    const val ARC_INSET_DP = 5.5f
    const val ARC_TOUCH_BAND_DP = 24f

    /** 计算圆屏主控台唱片封面边长（dp）。 */
    fun roundCoverSizeDp(widthDp: Float, heightDp: Float): Float {
        val minSide = min(widthDp, heightDp)
        return (minSide * 0.30f).coerceIn(52f, 96f)
    }

    /** 计算方屏主控台封面边长（dp）。 */
    fun squareCoverSizeDp(widthDp: Float, heightDp: Float): Float {
        val minSide = min(widthDp, heightDp)
        return (minSide * 0.27f).coerceIn(48f, 84f)
    }

    /** 计算圆屏列表（队列 / 歌词）的上下圆弧安全留白（dp），保证首尾项不被圆弧切角。 */
    fun roundListVerticalPaddingDp(heightDp: Float): Float =
        (heightDp * 0.14f).coerceIn(22f, 48f)

    /** 计算圆屏列表左右安全留白（dp）。 */
    fun roundListHorizontalPaddingDp(widthDp: Float): Float =
        (widthDp * 0.08f).coerceIn(10f, 24f)

    /**
     * 将圆屏上的触点 `(x, y)` 换算成表圈进度弧的 `[0f, 1f]` 比例；不在弧形触控带内返回 null。
     *
     * 数学角映射：Canvas y 轴向下，所以数学角 `θ = atan2(cy - y, x - cx)` 归一到 `[0, 360)`。
     */
    fun arcFraction(
        x: Float,
        y: Float,
        cx: Float,
        cy: Float,
        radius: Float,
        touchBandPx: Float,
        dragging: Boolean
    ): Float? {
        if (radius <= 0f) return null
        val dist = hypot((x - cx).toDouble(), (y - cy).toDouble()).toFloat()
        val maxBand = if (dragging) touchBandPx * 2.2f else touchBandPx
        if (abs(dist - radius) > maxBand) return null

        var deg = Math.toDegrees(atan2((cy - y).toDouble(), (x - cx).toDouble())).toFloat()
        if (deg < 0f) deg += 360f

        val endDeg = ARC_START_DEGREE + ARC_SWEEP_DEGREE // 325°
        val tol = if (dragging) 25f else 10f
        if (deg < ARC_START_DEGREE - tol || deg > endDeg + tol) return null
        return ((deg - ARC_START_DEGREE) / ARC_SWEEP_DEGREE).coerceIn(0f, 1f)
    }

    /** 格式化毫秒时间为 `mm:ss` 或 `h:mm:ss`。 */
    fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }
}
