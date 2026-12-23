package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [PlayerSideStripPolicy] 纯 JVM 单测：验证左右两侧「更多」展开条宽度上限停在屏宽一半。
 */
class PlayerSideStripPolicyTest {

    @Test
    fun regularWatch_subtractsEdgeAndColumnWidth() {
        // 240px 宽屏：一半 120px，减去外边距 8px 和列宽 56px，展开条最多 56px
        assertEquals(56, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 240, occupiedPx = 64))
    }

    @Test
    fun oddScreenWidth_roundsDownToAvoidCrossingCenter() {
        // 213px 宽屏：一半向下取整为 106px，边缘不越过中线
        assertEquals(70, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 213, occupiedPx = 36))
    }

    @Test
    fun roundScreen_accountsForExtraPaddingAndStrictColumn() {
        // 466px 圆表：一半 233px；外边距 8 + 圆屏留边 14 + 严格列宽 88 = 110px → 123px
        assertEquals(123, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 466, occupiedPx = 110))
    }

    @Test
    fun occupiedExceedsHalf_clampsToZero() {
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 120, occupiedPx = 150))
    }

    @Test
    fun invalidOrNegativeInputs_areHandledSafely() {
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 0, occupiedPx = 40))
        assertEquals(0, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = -100, occupiedPx = 40))
        assertEquals(100, PlayerSideStripPolicy.maxStripWidthPx(containerWidthPx = 200, occupiedPx = -10))
    }
}
