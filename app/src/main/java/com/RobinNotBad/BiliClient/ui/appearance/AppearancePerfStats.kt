package com.RobinNotBad.BiliClient.ui.appearance

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 外观应用分段耗时与遍历统计探针（T04 基线与 P1/P5 性能对比采集点）。
 *
 * ## 零开销约定
 * 默认 [enabled] 为 `false`：热路径仅读取一次 `@Volatile` 布尔值，不分配任何对象、
 * 不调用 `System.nanoTime()`，对正式包和默认用户零额外开销。
 * 仅在调试展示页、仪器测试或显式性能采样时开启。
 */
object AppearancePerfStats {

    @Volatile
    var enabled: Boolean = false

    private val applyCalls = AtomicInteger(0)
    private val skippedDefaultCalls = AtomicInteger(0)
    private val resolveTotalNs = AtomicLong(0)
    private val traverseTotalNs = AtomicLong(0)
    private val visitedViews = AtomicLong(0)
    private val hookedGroups = AtomicLong(0)
    private val dynamicChildCallbacks = AtomicLong(0)
    private val textApplyCount = AtomicLong(0)
    private val radiusApplyCount = AtomicLong(0)
    private val strokeApplyCount = AtomicLong(0)
    private val switchPassCalls = AtomicInteger(0)
    private val switchCollectTotalNs = AtomicLong(0)
    private val switchReplaceTotalNs = AtomicLong(0)
    private val replacedSwitches = AtomicLong(0)

    /** 不可变统计快照，用于日志、展示页与 JSON 导出。 */
    data class Snapshot(
        val applyCalls: Int,
        val skippedDefaultCalls: Int,
        val resolveTotalNs: Long,
        val traverseTotalNs: Long,
        val visitedViews: Long,
        val hookedGroups: Long,
        val dynamicChildCallbacks: Long,
        val textApplyCount: Long,
        val radiusApplyCount: Long,
        val strokeApplyCount: Long,
        val switchPassCalls: Int,
        val switchCollectTotalNs: Long,
        val switchReplaceTotalNs: Long,
        val replacedSwitches: Long
    ) {
        val totalRuntimeNs: Long
            get() = resolveTotalNs + traverseTotalNs + switchCollectTotalNs + switchReplaceTotalNs
    }

    /** 清零所有计数器。 */
    fun reset() {
        applyCalls.set(0)
        skippedDefaultCalls.set(0)
        resolveTotalNs.set(0)
        traverseTotalNs.set(0)
        visitedViews.set(0)
        hookedGroups.set(0)
        dynamicChildCallbacks.set(0)
        textApplyCount.set(0)
        radiusApplyCount.set(0)
        strokeApplyCount.set(0)
        switchPassCalls.set(0)
        switchCollectTotalNs.set(0)
        switchReplaceTotalNs.set(0)
        replacedSwitches.set(0)
    }

    /** 读取当前累计统计快照。 */
    fun snapshot(): Snapshot = Snapshot(
        applyCalls = applyCalls.get(),
        skippedDefaultCalls = skippedDefaultCalls.get(),
        resolveTotalNs = resolveTotalNs.get(),
        traverseTotalNs = traverseTotalNs.get(),
        visitedViews = visitedViews.get(),
        hookedGroups = hookedGroups.get(),
        dynamicChildCallbacks = dynamicChildCallbacks.get(),
        textApplyCount = textApplyCount.get(),
        radiusApplyCount = radiusApplyCount.get(),
        strokeApplyCount = strokeApplyCount.get(),
        switchPassCalls = switchPassCalls.get(),
        switchCollectTotalNs = switchCollectTotalNs.get(),
        switchReplaceTotalNs = switchReplaceTotalNs.get(),
        replacedSwitches = replacedSwitches.get()
    )

    internal fun recordApplyStart(resolveNs: Long, skipped: Boolean) {
        if (!enabled) return
        applyCalls.incrementAndGet()
        resolveTotalNs.addAndGet(resolveNs.coerceAtLeast(0L))
        if (skipped) skippedDefaultCalls.incrementAndGet()
    }

    internal fun recordTraverse(traverseNs: Long) {
        if (!enabled) return
        traverseTotalNs.addAndGet(traverseNs.coerceAtLeast(0L))
    }

    internal fun recordViewVisited() {
        if (!enabled) return
        visitedViews.incrementAndGet()
    }

    internal fun recordGroupHooked() {
        if (!enabled) return
        hookedGroups.incrementAndGet()
    }

    internal fun recordDynamicChildCallback() {
        if (!enabled) return
        dynamicChildCallbacks.incrementAndGet()
    }

    internal fun recordTextApplied() {
        if (!enabled) return
        textApplyCount.incrementAndGet()
    }

    internal fun recordRadiusApplied() {
        if (!enabled) return
        radiusApplyCount.incrementAndGet()
    }

    internal fun recordStrokeApplied() {
        if (!enabled) return
        strokeApplyCount.incrementAndGet()
    }

    internal fun recordSwitchPass(collectNs: Long, replaceNs: Long, replacedCount: Int) {
        if (!enabled) return
        switchPassCalls.incrementAndGet()
        switchCollectTotalNs.addAndGet(collectNs.coerceAtLeast(0L))
        switchReplaceTotalNs.addAndGet(replaceNs.coerceAtLeast(0L))
        if (replacedCount > 0) replacedSwitches.addAndGet(replacedCount.toLong())
    }
}
