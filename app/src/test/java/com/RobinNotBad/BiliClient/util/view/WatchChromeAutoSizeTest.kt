package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchChromeAutoSizeTest {
    @Test
    fun `normal tight screen keeps the two-times-font floor`() {
        // 上限 30px；2 倍密度下按 2 倍字号取 4px 下限
        assertEquals(4..30, WatchChrome.autoSizeRangePx(30f, 2f))
    }

    @Test
    fun `huge font scale never produces an empty range`() {
        // 控制台 476：封顶后上限 20px，2 倍字号算出的下限也是 20px
        val range = WatchChrome.autoSizeRangePx(20.6875f, 10.34375f)
        assertEquals(19..20, range)
    }

    @Test
    fun `minimum stays below maximum at every boundary`() {
        for (target in listOf(1.01f, 1.99f, 2f, 2.99f, 5f, 20.6875f, 80f)) {
            for (scaledDensity in listOf(0.5f, 1f, 2f, 3.5f, 10.34f, 40f)) {
                val range = WatchChrome.autoSizeRangePx(target, scaledDensity) ?: continue
                assertTrue("min=${range.first} max=${range.last}", range.first >= 1)
                assertTrue("min=${range.first} max=${range.last}", range.first < range.last)
            }
        }
    }

    @Test
    fun `sub-two-pixel text skips auto sizing`() {
        // 平台要求最小 1px、且必须严格小于上限；封顶后不到 2px 时只能固定字号
        assertNull(WatchChrome.autoSizeRangePx(0.5f, 2f))
        assertNull(WatchChrome.autoSizeRangePx(1.99f, 2f))
        assertEquals(1..2, WatchChrome.autoSizeRangePx(2f, 50f))
    }
}
