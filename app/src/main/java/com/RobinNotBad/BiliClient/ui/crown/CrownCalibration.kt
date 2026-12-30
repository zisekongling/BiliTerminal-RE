package com.RobinNotBad.BiliClient.ui.crown

import kotlin.math.sqrt

/** 校准只接收已识别的旋转事件。慢转三次取中位数，快转允许驱动合并多个刻度。 */
internal class CrownCalibration {
    enum class Result { SLOWER, FASTER, WRONG_DIRECTION, CHANGED, RECEIVED, READY }

    private val slow = FloatArray(3)
    private var source: Long? = null
    private var slowTime = -1L
    private var fastTime = -1L
    private var fastAmount = 0.0
    var slowCount = 0
        private set
    var fastCount = 0
        private set
    val slowReady get() = slowCount == slow.size
    val ready get() = fastCount >= 3

    fun retryFast() {
        fastTime = -1L
        fastAmount = 0.0
        fastCount = 0
    }

    fun sample(axis: Float, time: Long, device: Long, fast: Boolean): Result {
        if (ready || (!fast && slowReady)) return Result.READY
        if (!axis.isFinite() || axis == 0f || time < 0L) return if (fast) Result.FASTER else Result.SLOWER
        if (source != null && source != device) return Result.CHANGED
        if (axis > 0f) {
            retryFast()
            return Result.WRONG_DIRECTION
        }
        if (!fast) {
            val crowded = slowTime >= 0 && time - slowTime <= 110L
            slowTime = time
            if (crowded) return Result.SLOWER
            source = device
            slow[slowCount++] = -axis
            if (!slowReady) return Result.RECEIVED
            slow.sort()
            return Result.READY
        }
        if (!slowReady) return Result.SLOWER
        if (fastTime >= 0 && time - fastTime !in 0L until 230L) retryFast()
        fastTime = time
        fastAmount -= axis
        fastCount = if (-axis >= 2 * slow[1]) 3 else fastCount + 1
        return if (ready) Result.READY else Result.FASTER
    }

    fun applyTo(plan: CrownPlan): CrownPlan {
        if (!ready) return plan
        val unit = sqrt(slow[1] * fastAmount / 3.0)
        return plan.copy(mode = CrownMode.CUSTOM,
            calibration = CrownPlan.safeFactor((1.0 / unit).coerceAtMost(8.0).toFloat()))
    }
}
