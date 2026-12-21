package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 听歌页 / 短视频页圆屏布局的判定口径（反馈 #688）。
 *
 * 这里钉死三条：没设过时跟随设备形状、显式打开在方屏也生效、显式关掉在圆表也生效。
 */
class RoundModePolicyTest {

    @Test
    fun neverSet_followsDeviceShape() {
        assertTrue("圆屏且从没设过 → 默认走圆屏布局", RoundModePolicy.resolveRoundMode(null, true))
        assertFalse("方屏且从没设过 → 保持方屏布局", RoundModePolicy.resolveRoundMode(null, false))
    }

    @Test
    fun explicitOn_winsOverDeviceShape() {
        assertTrue("显式打开时圆屏仍是圆屏布局", RoundModePolicy.resolveRoundMode(true, true))
        assertTrue("显式打开时方屏也听用户的", RoundModePolicy.resolveRoundMode(true, false))
    }

    @Test
    fun explicitOff_winsOverDeviceShape() {
        assertFalse("显式关闭时圆表也听用户的", RoundModePolicy.resolveRoundMode(false, true))
        assertFalse("显式关闭时方屏仍是方屏布局", RoundModePolicy.resolveRoundMode(false, false))
    }
}
