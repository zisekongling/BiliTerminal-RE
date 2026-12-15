package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Test

class RoundBottomBarPolicyTest {
    @Test
    fun `wrap content button drops wide tier min height`() {
        // 宽屏档 48dp、密度 2 → 96px；圆屏应回到自然高度
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(96, wrapContent = true))
        // 窄屏档 34dp、密度 2 → 68px；圆屏同样不保留额外最小高度
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(68, wrapContent = true))
    }

    @Test
    fun `fixed height bar keeps its min height`() {
        assertEquals(96, RoundBottomBarPolicy.compactedMinHeightPx(96, wrapContent = false))
    }

    @Test
    fun `zero or negative min height stays untouched`() {
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(0, wrapContent = true))
        assertEquals(-1, RoundBottomBarPolicy.compactedMinHeightPx(-1, wrapContent = true))
    }
}
