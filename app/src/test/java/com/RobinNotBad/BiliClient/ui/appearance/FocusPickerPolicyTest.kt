package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 反馈 #651 二轮：聚焦框固定在中央，表冠一格只切一个按钮。
 *
 * <p>页面里的滚动与裁剪交给真机验；这里钉住「一格走一项、到边界停住」与「居中位置」两件
 * 算错只会悄悄生效的纯计算。
 */
class FocusPickerPolicyTest {

    @Test
    fun step_movesExactlyOneInDirection() {
        assertEquals(1, FocusPickerPolicy.step(0, 1, 5))
        assertEquals(3, FocusPickerPolicy.step(2, 1, 5))
        assertEquals(1, FocusPickerPolicy.step(2, -1, 5))
        assertEquals(0, FocusPickerPolicy.step(1, -1, 5))
    }

    @Test
    fun step_stopsAtEdges() {
        assertEquals("第一项再往上还是第一项", 0, FocusPickerPolicy.step(0, -1, 5))
        assertEquals("最后一项再往下还是最后一项", 4, FocusPickerPolicy.step(4, 1, 5))
    }

    @Test
    fun step_singleItemNeverMoves() {
        assertEquals(0, FocusPickerPolicy.step(0, 1, 1))
        assertEquals(0, FocusPickerPolicy.step(0, -1, 1))
    }

    @Test
    fun step_emptyListHasNothingToSelect() {
        assertEquals(-1, FocusPickerPolicy.step(0, 1, 0))
        assertEquals(-1, FocusPickerPolicy.step(-1, -1, 0))
    }

    @Test
    fun step_outOfRangeIndexIsClampedToEdge() {
        assertEquals("越界下标先夹到第一项，再走一格", 1, FocusPickerPolicy.step(-5, 1, 4))
        assertEquals("越界下标先夹到最后一项，再退一格", 8, FocusPickerPolicy.step(99, -1, 10))
        assertEquals("最后一项再往下仍停在最后一项", 9, FocusPickerPolicy.step(99, 1, 10))
    }

    @Test
    fun centeredScrollY_putsRowCenterAtViewportMiddle() {
        // 视口 300、顶部留白 (300-48)/2 = 126、行高 48 的行中心 y = i*48 + 24
        val viewport = 300
        val pad = (viewport - 48) / 2
        for (i in 0 until 8) {
            val center = i * 48 + 24
            val scrollY = FocusPickerPolicy.centeredScrollY(center, viewport, pad)
            assertEquals(i * 48, scrollY)
            assertEquals(
                "第 $i 行的中心必须正好落在视口中线",
                viewport / 2.0, (pad + center - scrollY).toDouble(), 0.01
            )
        }
    }

    @Test
    fun centeredScrollY_firstRowNeverGoesNegative() {
        assertEquals(0, FocusPickerPolicy.centeredScrollY(10, 300, 0))
    }

    @Test
    fun shouldAcceptStep_blocksDoubleEventBurstFromSingleDetent() {
        assertEquals(true, FocusPickerPolicy.shouldAcceptStep(-1L, 1000L))
        assertEquals(false, FocusPickerPolicy.shouldAcceptStep(1000L, 1020L))
        assertEquals(false, FocusPickerPolicy.shouldAcceptStep(1000L, 1000L + FocusPickerPolicy.ROTARY_STEP_MIN_INTERVAL_MS - 1L))
        assertEquals(true, FocusPickerPolicy.shouldAcceptStep(1000L, 1000L + FocusPickerPolicy.ROTARY_STEP_MIN_INTERVAL_MS))
        assertEquals(true, FocusPickerPolicy.shouldAcceptStep(1000L, 500L))
        assertEquals(false, FocusPickerPolicy.shouldAcceptStep(1000L, 1020L, lastDirection = 1, direction = 1))
        assertEquals(true, FocusPickerPolicy.shouldAcceptStep(1000L, 1020L, lastDirection = 1, direction = -1))
    }

    @Test
    fun step_clampsLargeDirectionToSingleStep() {
        assertEquals(1, FocusPickerPolicy.step(0, 16, 5))
        assertEquals(3, FocusPickerPolicy.step(4, -16, 5))
    }
}
