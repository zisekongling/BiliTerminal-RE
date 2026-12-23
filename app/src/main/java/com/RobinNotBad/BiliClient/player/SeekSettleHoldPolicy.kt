package com.RobinNotBad.BiliClient.player

import kotlin.math.abs

/**
 * 「这一帧的播放器读数要不要信」——一次有意跳转还在落地时，进度条应当钉在目标位置上（反馈 #383）。
 *
 * **为什么需要这个判定**：IJK 的 `seekTo` 是异步的。跳转发起后，[android.media.MediaPlayer]
 * 那边要等解码器重定位完才把 `currentPosition` 换到新位置，这中间 `progressChange`（250ms 一拍）
 * 读到的还是**旧位置**。原实现一读到就无条件写回 `video_now`，于是进度条先弹回拖动前、等落地
 * 再跳过去——用户看到的就是「拖完进度条乱跳」。在线流上落地通常几十毫秒，肉眼不易察觉；
 * 本地缓存（尤其 32GB 低端机慢速 eMMC 上的音频缓存）落地要慢得多，就露出来了（反馈 #383 的机型
 * 是 XTC msm8937 / 32GB）。
 *
 * 判据不看「过了多久」，而看**读数在哪一侧**：
 * - 读数已经贴住目标（偏差 ≤ 容差）→ 已落地，接受；
 * - 读数仍在起点那一侧（正向跳转时还没前进到目标、反向跳转时还没退到目标）→ 还没落地，钉住；
 * - 读数越过了目标 → 播放器确实到了别的地方，接受（该报警由调用方去报）。
 *
 * 只有 [holdUntilMs] 之前才可能钉住：seek 真失败时不能永远骗自己。
 */
object SeekSettleHoldPolicy {

    /** 「读数已贴住目标」的默认容差（毫秒），与播放页的回跳阈值同值。 */
    const val DEFAULT_TOLERANCE_MS = 3_000

    /** 默认最多钉多久（毫秒）。超时就认账，宁可让进度条跳一下也不让画面卡住。 */
    const val DEFAULT_MAX_HOLD_MS = 4_000L

    /**
     * 这一帧读数要不要被「钉在目标位置」挡住。
     *
     * @param rawMs 播放器这一帧报出来的位置（毫秒）
     * @param targetMs 最近一次有意跳转的目标；**负数表示当前没有待落地的跳转**，直接返回 false
     * @param fromMs 发起跳转时的位置（用于判断读数是否还在起点那一侧）
     * @param holdUntilMs 保持截止时刻（[android.os.SystemClock.elapsedRealtime] 口径）
     * @param nowMs 当前时刻（同上口径）
     * @param toleranceMs 「已贴住目标」的容差
     * @return true = 这一帧读数属于「还没落地的旧位置」，调用方应保留目标位置而不写回读数
     */
    fun shouldHold(
        rawMs: Int,
        targetMs: Int,
        fromMs: Int,
        holdUntilMs: Long,
        nowMs: Long,
        toleranceMs: Int = DEFAULT_TOLERANCE_MS
    ): Boolean {
        if (targetMs < 0) return false
        if (nowMs >= holdUntilMs) return false
        if (abs(rawMs - targetMs) <= toleranceMs) return false
        // 正向跳转：读数还在目标之前 = 没落地；反向跳转：读数还在目标之后 = 没落地。
        return if (targetMs >= fromMs) rawMs < targetMs else rawMs > targetMs
    }

    /**
     * 一次 seek 保留原本的方向/关键帧容差。前一次还未落地又 seek 时，IJK 的读数不带请求编号，
     * 可能是旧起点或某次中间落点，不能再把「越过最新目标」当作成功。只在这段有限窗口内：
     * 先等最新目标附近的读数，再只接纳从已确认位置按播放速度正常推进的读数。即使中间某次
     * 目标恰好等于最终目标，下一拍迟到的旧落点也不会把进度/字幕拉走。
     */
    class Window {
        private var target = -1
        private var from = -1
        private var until = 0L
        private var overlapping = false
        private var tolerance = DEFAULT_TOLERANCE_MS
        private var confirmed = -1
        private var confirmedAt = 0L

        fun begin(visibleMs: Int, targetMs: Int, nowMs: Long, toleranceMs: Int = DEFAULT_TOLERANCE_MS) {
            overlapping = target >= 0 && nowMs < until
            from = visibleMs
            target = targetMs
            until = nowMs + DEFAULT_MAX_HOLD_MS
            confirmed = -1
            // 不要把上一个 3 秒步长的旧目标也算作「贴住新目标」。
            val distance = abs(targetMs.toLong() - visibleMs)
            tolerance = if (overlapping && distance > 0)
                minOf(toleranceMs.toLong(), distance / 2).toInt() else toleranceMs
        }

        fun shouldHold(rawMs: Int, nowMs: Long, speed: Float): Boolean {
            if (target < 0 || nowMs >= until) {
                target = -1
                return false
            }
            if (!overlapping) {
                val hold = SeekSettleHoldPolicy.shouldHold(rawMs, target, from, until, nowMs, tolerance)
                if (!hold) target = -1
                return hold
            }
            if (confirmed < 0) {
                if (abs(rawMs.toLong() - target) > tolerance) return true
            } else {
                // 缓冲停在原地是合法的；允许一个采样周期的抖动，不允许无故跳到旧位置。
                val delta = rawMs.toLong() - confirmed
                if (delta < -SAMPLE_JITTER_MS ||
                    delta > (nowMs - confirmedAt) * speed.toDouble() + SAMPLE_JITTER_MS) return true
            }
            confirmed = rawMs
            confirmedAt = nowMs
            return false
        }

        private companion object {
            const val SAMPLE_JITTER_MS = 250L
        }
    }
}
