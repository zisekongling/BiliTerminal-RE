package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [PlayerSeekCancelHitPolicy] 的纯函数单测。
 *
 * 手感只能人判（L2），这里钉住的是「手指压在胶囊画出来的地方就一定命中、压在胶囊外一定不命中」，
 * 以及窗口原点不在屏幕左上角时不再整体平移（26.12.09 修的就是这一条）。
 */
class PlayerSeekCancelHitPolicyTest {

    // 胶囊：窗口坐标 (100, 380) - (184, 416)，即 84x36 的一颗，贴近底部
    private val left = 100
    private val top = 380
    private val right = 184
    private val bottom = 416

    private fun contains(screenX: Float, screenY: Float, originX: Int = 0, originY: Int = 0) =
        PlayerSeekCancelHitPolicy.contains(
            left = left, top = top, right = right, bottom = bottom,
            windowOriginX = originX, windowOriginY = originY,
            screenX = screenX, screenY = screenY
        )

    @Test
    fun centerHits() {
        assertTrue(contains(142f, 398f))
    }

    @Test
    fun visibleAreaEdgesHit() {
        // 四角的内侧像素都得命中：可见范围就是 [left, right) x [top, bottom)
        assertTrue(contains(left + 0.5f, top + 0.5f))
        assertTrue(contains(right - 0.5f, bottom - 0.5f))
    }

    @Test
    fun outsideDoesNotHit() {
        assertFalse(contains(left - 1f, 398f))
        assertFalse(contains(right.toFloat(), 398f))
        assertFalse(contains(142f, top - 1f))
        assertFalse(contains(142f, bottom.toFloat()))
        // 同一列但偏到别的行
        assertFalse(contains(142f, 200f))
    }

    @Test
    fun windowOffsetIsSubtracted() {
        // 窗口被状态栏 / 挖孔下移 48px 时，屏幕坐标要减掉这个偏移才是窗口坐标。
        // 修之前直接拿屏幕坐标比窗口矩形，整颗胶囊的命中区会往上错 48px。
        assertTrue(contains(142f, 398f + 48, originY = 48))
        assertFalse(contains(142f, 398f, originY = 48))
        // 横向同理（左对齐窗口 / 悬浮窗）。胶囊的可见右边缘在屏幕上位于 right + 32 = 216：
        // 老写法拿 215.5 直接比 [100, 184) 会判不中，减掉 32 之后是 183.5，正好落在可见区里。
        assertTrue(contains(right + 32 - 0.5f, 398f, originX = 32))
        // 反过来，屏幕 105 在胶囊左侧外面（窗口坐标 73）：老写法 105 ∈ [100, 184) 会误判成命中。
        assertFalse(contains(105f, 398f, originX = 32))
    }

    @Test
    fun unlaidOutRectDoesNotHit() {
        // 胶囊刚 setVisibility(VISIBLE)、还没布局：宽高为 0，不许命中
        assertFalse(
            PlayerSeekCancelHitPolicy.contains(
                left = 0, top = 0, right = 0, bottom = 0,
                windowOriginX = 0, windowOriginY = 0,
                screenX = 0f, screenY = 0f
            )
        )
    }
}
