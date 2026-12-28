package com.RobinNotBad.BiliClient.util

import org.junit.Assert.*
import org.junit.Test

class ReboundScrollBoundaryTest {
    @Test fun roundBottomPaddingAllowsNormalScrollUntilRealEnd() {
        // 320px 全屏，顶部 48px，底部 76px，内容 800px；真实 scrollY 范围 0..604。
        fun down(y: Int) = scrollViewHasRoom(1, y, 800, 320, 48, 76)
        assertTrue(down(0))
        assertTrue(down(300))
        assertTrue(down(540))
        assertTrue(down(603))
        assertFalse(down(604))
        assertFalse(down(605))
        assertTrue(scrollViewHasRoom(-1, 604, 800, 320, 48, 76))
        assertFalse(scrollViewHasRoom(-1, 0, 800, 320, 48, 76))
    }

    @Test fun noPaddingStillUsesExactEdge() {
        assertTrue(scrollViewHasRoom(1, 479, 800, 320, 0, 0))
        assertFalse(scrollViewHasRoom(1, 480, 800, 320, 0, 0))
        assertTrue(scrollViewHasRoom(-1, 1, 800, 320, 0, 0))
        assertFalse(scrollViewHasRoom(-1, 0, 800, 320, 0, 0))
    }

    @Test fun shortContentCanScrollOnlyWhenLargerThanPaddedViewport() {
        assertTrue(scrollViewHasRoom(1, 0, 250, 320, 48, 76))
        assertFalse(scrollViewHasRoom(1, 0, 196, 320, 48, 76))
        assertFalse(scrollViewHasRoom(1, 0, 100, 320, 48, 76))
        assertFalse(scrollViewHasRoom(1, 0, 0, 320, 48, 76))
        assertFalse(scrollViewHasRoom(0, 0, 800, 320, 48, 76))
    }
}
