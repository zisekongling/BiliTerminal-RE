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
    val queueId: String = AudioMultiQueueStore.DEFAULT_QUEUE_ID,
    val queueName: String = "",
    val queueCount: Int = 1,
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
    val abLoop: AudioAbLoopState = AudioAbLoopState(),
    val eqPreset: AudioEqPreset = AudioEqPreset.ORIGINAL,
    val lyricOffsetMs: Long = 0L,
    val isLiked: Boolean = false,
    val playingFromCache: Boolean = false,
    val statusText: String = "",
    val errorMessage: String? = null,
    val queueRevision: Int = 0
)

/**
 * 手表听歌页的圆屏 / 方屏几何与弧形进度换算纯函数（零 Android 依赖，可 JVM 单测）。
 *
 * 圆屏设计要点（严格对齐 v3 设计稿，零重叠）：
 * - 底部贴表圈弧形进度条起止角：214° → 326°（共 112°，对称覆盖正下方 270°）；
 * - 弧半径缩进 7.5dp，4 枚底部小圆按钮严格停在进度弧上方 ≥8dp 处，绝不交叠；
 * - 主控播放键置于圆屏赤道正中，将封面唱片融进主控大圆底图，避免小屏叠出 6 行导致溢出。
 */
object AudioUiSpec {

    /** 圆屏贴表圈弧形进度条起止角（数学角：0°正右、90°正上、180°正左、270°正下）。 */
    const val ARC_START_DEGREE = 214f   // 左下方
    const val ARC_SWEEP_DEGREE = 112f   // 逆时针经过正下方到 326°（右下方）

    /** 圆屏外圈安全缩进（dp）。 */
    const val ARC_INSET_DP = 7.5f
    const val ARC_TOUCH_BAND_DP = 24f

    /** 计算圆屏主控台主播放键（含唱片底图）直径（dp）。 */
    fun roundCoverSizeDp(widthDp: Float, heightDp: Float): Float {
        val minSide = min(widthDp, heightDp)
        return (minSide * 0.24f).coerceIn(48f, 64f)
    }

    /** 方屏底部 4 枚圆钮的边长上限（dp）：背景是 shape=oval，必须 1:1 才是正圆。 */
    const val SQUARE_BOTTOM_BTN_MAX_DP = 32f

    /** 方屏底部 4 枚圆钮之间的水平间距（dp，左右各一半）。 */
    const val SQUARE_BOTTOM_BTN_GAP_DP = 6f

    /** 方屏底部 5 枚圆钮之间的水平间距（dp，左右各一半）。 */
    const val SQUARE_BOTTOM_BTN_GAP_5_DP = 4f

    /**
     * 计算方屏底部圆钮边长（dp）。
     *
     * 背景 `bg_audio_circle_btn` 是 oval，宽高不等就会被拉成椭圆，所以宽高必须 1:1；
     * 边长取 `(可用宽度 - 全部按钮的左右间距) / 数量` 与 [SQUARE_BOTTOM_BTN_MAX_DP] 的较小值，
     * 窄屏（小方表）自动缩小而不是溢出。
     */
    fun squareBottomButtonSizeDp(
        rowWidthDp: Float,
        count: Int = 4,
        gapDp: Float = SQUARE_BOTTOM_BTN_GAP_DP
    ): Float {
        if (count <= 0) return 0f
        val gaps = gapDp * 2f * count
        return ((rowWidthDp - gaps) / count).coerceIn(0f, SQUARE_BOTTOM_BTN_MAX_DP)
    }

    /** 计算圆屏底部 5 枚沿弧排布圆钮的 1:1 边长（dp）：大表盘 28dp，小表盘自动收紧防碰底弧。 */
    fun roundBottomActionButtonSizeDp(minSideDp: Float): Float = when {
        minSideDp < 205f -> 24f
        minSideDp < 225f -> 26f
        else -> 28f
    }

    /** 圆屏顶栏左右安全内边距（dp）：避开圆屏顶部左右两侧切角，保证居中标题与按钮不被表圈裁切。 */
    fun roundTopHeaderHorizontalInsetDp(widthDp: Float): Float =
        (widthDp * 0.14f).coerceIn(22f, 44f)

    /**
     * 主控行 5 键（上一首 / 音量- / 播放 / 音量+ / 下一首）的自适应尺寸规格（dp）。
     *
     * 所有按钮均为 1:1 正圆；在 196dp 小表与 233dp+ 常规表上自动收紧间距与直径，确保不越界。
     */
    data class TransportRowSizesDp(
        val playDp: Float,
        val skipDp: Float,
        val volDp: Float,
        val gapDp: Float
    ) {
        fun totalWidthDp(): Float = playDp + skipDp * 2f + volDp * 2f + gapDp * 8f
    }

    fun transportRowSizesDp(availableWidthDp: Float): TransportRowSizesDp = when {
        availableWidthDp < 185f -> TransportRowSizesDp(playDp = 42f, skipDp = 24f, volDp = 22f, gapDp = 2f)
        availableWidthDp < 210f -> TransportRowSizesDp(playDp = 46f, skipDp = 27f, volDp = 24f, gapDp = 2.5f)
        else -> TransportRowSizesDp(playDp = 50f, skipDp = 30f, volDp = 26f, gapDp = 3.5f)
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

        val endDeg = ARC_START_DEGREE + ARC_SWEEP_DEGREE // 326°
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
