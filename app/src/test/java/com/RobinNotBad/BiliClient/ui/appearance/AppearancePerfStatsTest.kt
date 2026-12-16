package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/** [AppearancePerfStats] 纯 JVM 单测：验证关闭零记账与开启后分段计数准确性。 */
class AppearancePerfStatsTest {

    @Before
    fun setUp() {
        AppearancePerfStats.enabled = false
        AppearancePerfStats.reset()
    }

    @After
    fun tearDown() {
        AppearancePerfStats.enabled = false
        AppearancePerfStats.reset()
    }

    @Test
    fun disabledByDefault_ignoresAllRecords() {
        assertFalse(AppearancePerfStats.enabled)
        AppearancePerfStats.recordApplyStart(1200L, skipped = false)
        AppearancePerfStats.recordTraverse(3400L)
        AppearancePerfStats.recordViewVisited()
        AppearancePerfStats.recordGroupHooked()
        AppearancePerfStats.recordDynamicChildCallback()
        AppearancePerfStats.recordTextApplied()
        AppearancePerfStats.recordRadiusApplied()
        AppearancePerfStats.recordStrokeApplied()
        AppearancePerfStats.recordSwitchPass(500L, 800L, 2)

        val snap = AppearancePerfStats.snapshot()
        assertEquals(0, snap.applyCalls)
        assertEquals(0L, snap.totalRuntimeNs)
        assertEquals(0L, snap.visitedViews)
        assertEquals(0L, snap.replacedSwitches)
    }

    @Test
    fun enabled_accumulatesAllSegmentsAndResetsCleanly() {
        AppearancePerfStats.enabled = true
        AppearancePerfStats.recordApplyStart(100L, skipped = true)
        AppearancePerfStats.recordApplyStart(250L, skipped = false)
        AppearancePerfStats.recordTraverse(1000L)
        AppearancePerfStats.recordViewVisited()
        AppearancePerfStats.recordViewVisited()
        AppearancePerfStats.recordGroupHooked()
        AppearancePerfStats.recordDynamicChildCallback()
        AppearancePerfStats.recordTextApplied()
        AppearancePerfStats.recordRadiusApplied()
        AppearancePerfStats.recordStrokeApplied()
        AppearancePerfStats.recordSwitchPass(300L, 700L, 3)

        val snap = AppearancePerfStats.snapshot()
        assertEquals(2, snap.applyCalls)
        assertEquals(1, snap.skippedDefaultCalls)
        assertEquals(350L, snap.resolveTotalNs)
        assertEquals(1000L, snap.traverseTotalNs)
        assertEquals(2L, snap.visitedViews)
        assertEquals(1L, snap.hookedGroups)
        assertEquals(1L, snap.dynamicChildCallbacks)
        assertEquals(1L, snap.textApplyCount)
        assertEquals(1L, snap.radiusApplyCount)
        assertEquals(1L, snap.strokeApplyCount)
        assertEquals(1, snap.switchPassCalls)
        assertEquals(300L, snap.switchCollectTotalNs)
        assertEquals(700L, snap.switchReplaceTotalNs)
        assertEquals(3L, snap.replacedSwitches)
        assertEquals(2350L, snap.totalRuntimeNs)

        AppearancePerfStats.reset()
        val after = AppearancePerfStats.snapshot()
        assertEquals(0, after.applyCalls)
        assertEquals(0L, after.totalRuntimeNs)
    }
}
