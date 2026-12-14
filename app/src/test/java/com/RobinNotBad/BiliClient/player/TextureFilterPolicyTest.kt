package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [TextureFilterPolicy] 的守卫测试：只在「开 + TextureView + 5.0 以下」时给偏置。 */
class TextureFilterPolicyTest {

    @Test
    fun needsBiasOnKitKatTextureViewWhenEnabled() {
        assertTrue(TextureFilterPolicy.isNeeded(true, 19, true))
        assertTrue(TextureFilterPolicy.isNeeded(true, 20, true))
    }

    @Test
    fun noBiasWhenSwitchOff() {
        assertFalse(TextureFilterPolicy.isNeeded(false, 19, true))
        assertEquals(1f, TextureFilterPolicy.scaleFactor(false, 19, true), 0f)
    }

    @Test
    fun noBiasOnLollipopAndAbove() {
        // 5.0 起系统自己会按变换选线性过滤，再叠偏置只会白裁边
        assertFalse(TextureFilterPolicy.isNeeded(true, 21, true))
        assertFalse(TextureFilterPolicy.isNeeded(true, 34, true))
        assertEquals(1f, TextureFilterPolicy.scaleFactor(true, 21, true), 0f)
    }

    @Test
    fun noBiasOnSurfaceViewPath() {
        // SurfaceView 由 SurfaceFlinger 合成，不经过 hwui 的纹理层分支
        assertFalse(TextureFilterPolicy.isNeeded(true, 19, false))
        assertEquals(1f, TextureFilterPolicy.scaleFactor(true, 19, false), 0f)
    }

    @Test
    fun switchDefaultsToOnBelowLollipop() {
        // 4.x 默认开：这几台机器一定会画糊；5.0 起默认关，免得白裁边
        assertTrue(TextureFilterPolicy.defaultEnabled(19))
        assertTrue(TextureFilterPolicy.defaultEnabled(20))
        assertFalse(TextureFilterPolicy.defaultEnabled(21))
        assertFalse(TextureFilterPolicy.defaultEnabled(34))
        // 默认值与生效判定必须同一条线，否则会出现「默认开却不起作用」
        assertEquals(
            TextureFilterPolicy.defaultEnabled(19),
            TextureFilterPolicy.isNeeded(TextureFilterPolicy.defaultEnabled(19), 19, true)
        )
        assertEquals(
            TextureFilterPolicy.defaultEnabled(34),
            TextureFilterPolicy.isNeeded(TextureFilterPolicy.defaultEnabled(34), 34, true)
        )
    }

    @Test
    fun biasIsTinyButNonZero() {
        // 必须小于千分之一（否则裁边可见），又必须大于 1（否则变换仍是纯平移，不生效）
        assertTrue(TextureFilterPolicy.BIAS_SCALE > 1f)
        assertTrue(TextureFilterPolicy.BIAS_SCALE < 1.001f)
        assertEquals(
            TextureFilterPolicy.BIAS_SCALE,
            TextureFilterPolicy.scaleFactor(true, 19, true),
            0f
        )
    }
}
