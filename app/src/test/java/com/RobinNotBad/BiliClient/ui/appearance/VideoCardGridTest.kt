package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「还原B站」档在推荐页开几列。
 *
 * 这里只有「按屏宽 dp 算列数」一个纯函数，但它决定了手表上会不会被硬塞成两列：
 * 手表最窄只有 200dp 上下，两列封面就只剩指甲盖大，所以 360dp 这条线不能随手改。
 */
class VideoCardGridTest {

    @Test
    fun 手机竖屏_两列() {
        assertEquals(2, VideoCardGrid.spanCount(360))
        assertEquals(2, VideoCardGrid.spanCount(411))
    }

    @Test
    fun 手表与窄屏_单列() {
        assertEquals(1, VideoCardGrid.spanCount(200))
        assertEquals(1, VideoCardGrid.spanCount(320))
        // 边界：359 还是单列，差一 dp 不跳
        assertEquals(1, VideoCardGrid.spanCount(VideoCardGrid.TWO_COLUMN_MIN_DP - 1))
        assertEquals(2, VideoCardGrid.spanCount(VideoCardGrid.TWO_COLUMN_MIN_DP))
    }

    @Test
    fun 宽平板_不再加列() {
        // 上限两列是刻意的：三列以上封面被压得太小，与 B 站手机端的观感差得远
        assertEquals(2, VideoCardGrid.spanCount(800))
    }

    @Test
    fun 非法宽度_按单列处理() {
        // screenWidthDp 取不到时会回落成 0，别因此变成两列
        assertEquals(1, VideoCardGrid.spanCount(0))
        assertEquals(1, VideoCardGrid.spanCount(-1))
    }
}
