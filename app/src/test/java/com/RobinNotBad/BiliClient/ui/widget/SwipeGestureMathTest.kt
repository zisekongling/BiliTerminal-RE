package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SwipeGestureMath] 纯函数单测（26.12.12）。
 *
 * 重点守左滑方向：写反的表现（手指往左划页面往右跑、永远判不出横滑）真机上很难一句话定位，
 * 这里用纯函数一次钉死。
 */
class SwipeGestureMathTest {

    // ---------- distance：朝退出方向的有效位移 ----------

    @Test
    fun distance_右滑取原始位移() {
        assertEquals(30f, SwipeGestureMath.distance(30f, swipeLeft = false), 0f)
        assertEquals(-10f, SwipeGestureMath.distance(-10f, swipeLeft = false), 0f)
    }

    @Test
    fun distance_左滑取反() {
        assertEquals(30f, SwipeGestureMath.distance(-30f, swipeLeft = true), 0f)
        assertEquals(-10f, SwipeGestureMath.distance(10f, swipeLeft = true), 0f)
    }

    // ---------- translationX：带符号、反向归零 ----------

    @Test
    fun translationX_右滑为正() {
        assertEquals(30f, SwipeGestureMath.translationX(30f, swipeLeft = false), 0f)
    }

    @Test
    fun translationX_左滑为负() {
        assertEquals(-30f, SwipeGestureMath.translationX(-30f, swipeLeft = true), 0f)
    }

    @Test
    fun translationX_反向位移不跟手() {
        assertEquals(0f, SwipeGestureMath.translationX(-30f, swipeLeft = false), 0f)
        assertEquals(0f, SwipeGestureMath.translationX(30f, swipeLeft = true), 0f)
    }

    // ---------- isHorizontalSwipe：横向主导 ----------

    @Test
    fun isHorizontalSwipe_横向两倍于纵向才算() {
        assertTrue(SwipeGestureMath.isHorizontalSwipe(30f, 10f))
        assertTrue(SwipeGestureMath.isHorizontalSwipe(30f, 0f))
        assertFalse("刚好 2 倍不算（要严格大于）", SwipeGestureMath.isHorizontalSwipe(20f, 10f))
        assertFalse("太斜不算", SwipeGestureMath.isHorizontalSwipe(30f, 20f))
        assertFalse("反向不算", SwipeGestureMath.isHorizontalSwipe(-30f, 0f))
    }

    // ---------- exitTranslationX ----------

    @Test
    fun exitTranslationX_左右方向相反() {
        assertEquals(300f, SwipeGestureMath.exitTranslationX(300, swipeLeft = false), 0f)
        assertEquals(-300f, SwipeGestureMath.exitTranslationX(300, swipeLeft = true), 0f)
    }
}
