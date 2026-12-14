package com.RobinNotBad.BiliClient.player.audio

/** A-B 复读阶段。 */
enum class AbLoopStage {
    /** 关闭 */
    OFF,
    /** 已设定 A 点，等待设定 B 点 */
    POINT_A,
    /** A-B 区间复读中 */
    ACTIVE
}

/** A-B 复读不可变状态。 */
data class AudioAbLoopState(
    val stage: AbLoopStage = AbLoopStage.OFF,
    val pointAMs: Long = -1L,
    val pointBMs: Long = -1L
) {
    val isActive: Boolean get() = stage == AbLoopStage.ACTIVE && pointAMs >= 0L && pointBMs > pointAMs
}

/**
 * A-B 复读纯状态机（零 Android 依赖，可 JVM 单元测试）。
 *
 * 三段循环：关闭 → 设 A 点 → 设 B 点（进入循环）→ 关闭。
 * 切歌时必须由服务调用 [reset] 清零，避免把上一首歌的区间带到下一首。
 */
object AudioAbLoopPolicy {

    /** A、B 两点最小合法间隔（毫秒），防止误连点把区间设成 0ms 导致死循环寻址。 */
    const val MIN_SPAN_MS = 1_000L

    fun reset(): AudioAbLoopState = AudioAbLoopState()

    /**
     * 按一次「A-B 复读」按钮的状态跃迁：
     * - OFF → POINT_A（记录当前时间点）
     * - POINT_A → ACTIVE（若当前点比 A 点晚至少 [MIN_SPAN_MS]，设为 B 点；若当前点比 A 点早至少 [MIN_SPAN_MS]，自动互换 A/B；
     *   若与 A 点距离不足 [MIN_SPAN_MS]，自动把 B 点推到 `min(durationMs, A + 3000ms)` 或关闭）
     * - ACTIVE → OFF
     */
    fun cycle(current: AudioAbLoopState, positionMs: Long, durationMs: Long): AudioAbLoopState {
        val pos = positionMs.coerceAtLeast(0L)
        return when (current.stage) {
            AbLoopStage.OFF -> AudioAbLoopState(
                stage = AbLoopStage.POINT_A,
                pointAMs = pos,
                pointBMs = -1L
            )
            AbLoopStage.POINT_A -> {
                val a = current.pointAMs.coerceAtLeast(0L)
                when {
                    pos >= a + MIN_SPAN_MS -> AudioAbLoopState(AbLoopStage.ACTIVE, a, pos)
                    a >= pos + MIN_SPAN_MS -> AudioAbLoopState(AbLoopStage.ACTIVE, pos, a)
                    durationMs > a + MIN_SPAN_MS -> {
                        val autoB = (a + 3_000L).coerceAtMost(durationMs)
                        AudioAbLoopState(AbLoopStage.ACTIVE, a, autoB)
                    }
                    else -> reset()
                }
            }
            AbLoopStage.ACTIVE -> reset()
        }
    }

    /** 播放轮询时判定是否到达 B 点需要回跳至 A 点。 */
    fun shouldLoopBack(state: AudioAbLoopState, positionMs: Long): Boolean =
        state.isActive && positionMs >= state.pointBMs

    /** 计算 UI 进度条 / 表圈进度弧的高亮比例区间 `[startFrac, endFrac]`；未激活返回 null。 */
    fun fractionRange(state: AudioAbLoopState, durationMs: Long): Pair<Float, Float>? {
        if (durationMs <= 0L) return null
        return when (state.stage) {
            AbLoopStage.OFF -> null
            AbLoopStage.POINT_A -> {
                val a = (state.pointAMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                a to a
            }
            AbLoopStage.ACTIVE -> {
                val a = (state.pointAMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val b = (state.pointBMs.toFloat() / durationMs.toFloat()).coerceIn(a, 1f)
                a to b
            }
        }
    }
}
