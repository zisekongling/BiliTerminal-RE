package com.RobinNotBad.BiliClient.activity.base

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyRefreshDistanceTest {
    @Test
    fun 放大界面后可在内容区内完成下拉() {
        val distance = legacyRefreshDistance(180, 12, 96)
        assertTrue(distance > 0)
        assertTrue(distance < (108 - 12) / 2f)
    }

    @Test
    fun 空间充足时恢复默认距离() {
        assertEquals(64, legacyRefreshDistance(300, 8, 64))
        assertEquals(96, legacyRefreshDistance(360, 12, 96))
    }

    @Test
    fun 刚好等于阈值还不能触发且极小高度不能返回零() {
        assertEquals(55, legacyRefreshDistance(200, 8, 56))
        assertEquals(1, legacyRefreshDistance(15, 8, 64))
        assertEquals(64, legacyRefreshDistance(0, 8, 64))
    }
}
