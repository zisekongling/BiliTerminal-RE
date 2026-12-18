package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BatteryLowPolicy] 的口径单测（26.12.08 低电量提醒）。
 *
 * 这些判据错一处都不会报错，只会变成「该提醒的不提醒」或「电量抖一下就刷屏」，所以逐个钉死。
 */
class BatteryLowAlertTest {

    @Test fun 主题静态档只认已知低电量且未接电() {
        for (level in listOf(0, 14, 15)) {
            assertTrue(BatteryLowPolicy.reduceThemeEffects(level, false))
            assertFalse(BatteryLowPolicy.reduceThemeEffects(level, true))
        }
        for (level in listOf(-1, 16, 100)) assertFalse(BatteryLowPolicy.reduceThemeEffects(level, false))
    }

    // ==================== parseThreshold ====================

    @Test
    fun 合法档位原样返回() {
        assertEquals(5, BatteryLowPolicy.parseThreshold("5"))
        assertEquals(10, BatteryLowPolicy.parseThreshold("10"))
        assertEquals(15, BatteryLowPolicy.parseThreshold("15"))
        assertEquals(20, BatteryLowPolicy.parseThreshold("20"))
        assertEquals(30, BatteryLowPolicy.parseThreshold("30"))
    }

    @Test
    fun 区间边界内的整数都接受() {
        // 只认 5..100，边界本身是合法的
        assertEquals(5, BatteryLowPolicy.parseThreshold("5"))
        assertEquals(100, BatteryLowPolicy.parseThreshold("100"))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("4"))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("101"))
    }

    @Test
    fun 非数字回落默认值() {
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("abc"))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("20%"))
    }

    @Test
    fun 空值与缺失都回落默认值() {
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold(null))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold(""))
    }

    @Test
    fun 越界回落默认值而不是当成零() {
        // 0 尤其危险：阈值为 0 等于永不提醒，所以必须回落 20 而不是接受
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("0"))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("150"))
        assertEquals(BatteryLowPolicy.DEFAULT_THRESHOLD, BatteryLowPolicy.parseThreshold("-5"))
    }

    // ==================== percentOf ====================

    @Test
    fun 百分比按满值换算() {
        assertEquals(15, BatteryLowPolicy.percentOf(15, 100))
        assertEquals(50, BatteryLowPolicy.percentOf(1, 2))
        assertEquals(66, BatteryLowPolicy.percentOf(33, 50))
        assertEquals(0, BatteryLowPolicy.percentOf(0, 100))
        assertEquals(100, BatteryLowPolicy.percentOf(100, 100))
    }

    @Test
    fun 取不到电量时返回负一() {
        assertEquals(-1, BatteryLowPolicy.percentOf(-1, 100))
        assertEquals(-1, BatteryLowPolicy.percentOf(50, 0))
        assertEquals(-1, BatteryLowPolicy.percentOf(50, -1))
    }

    // ==================== shouldAlert ====================

    @Test
    fun 低于阈值且没提醒过时触发() {
        assertTrue(BatteryLowPolicy.shouldAlert(19, false, 20, false))
        assertTrue(BatteryLowPolicy.shouldAlert(5, false, 20, false))
    }

    @Test
    fun 恰好等于阈值也算到点() {
        assertTrue(BatteryLowPolicy.shouldAlert(20, false, 20, false))
        assertFalse(BatteryLowPolicy.shouldAlert(21, false, 20, false))
    }

    @Test
    fun 已经提醒过就不再提醒() {
        assertFalse(BatteryLowPolicy.shouldAlert(15, false, 20, true))
    }

    @Test
    fun 充电中不提醒() {
        assertFalse(BatteryLowPolicy.shouldAlert(15, true, 20, false))
        assertFalse(BatteryLowPolicy.shouldAlert(15, true, 20, true))
    }

    // ==================== shouldReset ====================

    @Test
    fun 超出回差才解除() {
        // 阈值 20 + 回差 5 = 25，26 才解除
        assertTrue(BatteryLowPolicy.shouldReset(26, false, 20))
    }

    @Test
    fun 恰好等于阈值加回差仍不解除() {
        // 25 还在死区里；这里若写成 >=，电量在 25% 上下被动一下就会重开一轮提醒
        assertFalse(BatteryLowPolicy.shouldReset(25, false, 20))
        assertFalse(BatteryLowPolicy.shouldReset(21, false, 20))
        assertFalse(BatteryLowPolicy.shouldReset(5, false, 20))
    }

    @Test
    fun 插上电就解除() {
        assertTrue(BatteryLowPolicy.shouldReset(15, true, 20))
        assertTrue(BatteryLowPolicy.shouldReset(0, true, 20))
    }
}
