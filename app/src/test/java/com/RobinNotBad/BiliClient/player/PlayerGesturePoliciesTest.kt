package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.activity.player.PlayerSwipeSeekPolicy
import com.RobinNotBad.BiliClient.activity.player.PlayerZoomPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 26.10.20「缩放后左右滑动仍在调进度」与 26.10.30「长按加速期间仍能横滑调进度」
 * 的纯判据回归。
 *
 * 注意：这里只锁判据本身，不覆盖真实触摸链路——手势分发、ACTION_UP/CANCEL 的顺序
 * 仍需真机验证（见 docs/review/fix-progress.md §3.32、§3.81、§3.106）。
 */
class PlayerGesturePoliciesTest {

    private fun seekAllowed(
        enabled: Boolean = true,
        prepared: Boolean = true,
        live: Boolean = false,
        playerReady: Boolean = true,
        scaleX: Float = 1f,
        scaleY: Float = scaleX,
        longPressBoost: Boolean = false
    ) = PlayerSwipeSeekPolicy.isSeekAllowed(
        enabled, prepared, live, playerReady, scaleX, scaleY, longPressBoost
    )

    @Test
    fun normalScale_isNotZoomed() {
        assertFalse(PlayerZoomPolicy.isZoomed(1f, 1f))
    }

    @Test
    fun zoomedBothAxes_isZoomed() {
        assertTrue(PlayerZoomPolicy.isZoomed(2f, 2f))
        assertTrue(PlayerZoomPolicy.isZoomed(5f, 5f))
    }

    @Test
    fun eitherAxisZoomed_isZoomed() {
        assertTrue(PlayerZoomPolicy.isZoomed(2f, 1f))
        assertTrue(PlayerZoomPolicy.isZoomed(1f, 2f))
    }

    @Test
    fun floatNoise_doesNotCountAsZoom() {
        assertFalse(PlayerZoomPolicy.isZoomed(1.0005f, 0.9995f))
        assertFalse(PlayerZoomPolicy.isZoomed(0.999f, 1f))
        assertFalse(PlayerZoomPolicy.isZoomed(1f, 1.0009f))
    }

    @Test
    fun unzoomed_everythingReady_allowsSwipeSeek() {
        assertTrue(seekAllowed())
    }

    @Test
    fun zoomedVideo_permanentlyDisablesSwipeSeek() {
        // 用户捏合放大后松手，手势标志已复位，但画面仍是 2 倍——横滑必须不再调进度。
        assertFalse(seekAllowed(scaleX = 2f))
        assertFalse(seekAllowed(scaleX = 1f, scaleY = 2f))
        assertFalse(seekAllowed(scaleX = 5f, scaleY = 5f))
    }

    @Test
    fun zoomReset_restoresSwipeSeek() {
        assertFalse(seekAllowed(scaleX = 2f))
        assertTrue(seekAllowed(scaleX = 1f))
    }

    @Test
    fun tinyScaleRounding_stillAllowsSwipeSeek() {
        assertTrue(seekAllowed(scaleX = 1.0005f, scaleY = 0.9995f))
    }

    @Test
    fun longPressBoost_blocksSwipeSeek() {
        // 按住画面触发长按加速时，手指稍微横向移动不应改进度。
        assertFalse(seekAllowed(longPressBoost = true))
        // 长按加速是唯一否决项：其它条件都满足时放行。
        assertTrue(seekAllowed(longPressBoost = false))
    }

    @Test
    fun longPressRelease_restoresSwipeSeek() {
        // 松手（ACTION_UP / ACTION_CANCEL）后 endLongPressBoost() 复位 onLongClick，
        // 下一次横滑必须重新能调进度——否则长按一次就把滑动进度永久锁死。
        assertFalse(seekAllowed(longPressBoost = true))
        assertTrue(seekAllowed(longPressBoost = false))
    }

    @Test
    fun zoomButtonTogglesBetweenTwiceAndOriginal() {
        // 26.11.29 放大按钮（反馈 #293）：未放大→放大到 2 倍；已放大→复原到 1 倍。
        assertEquals(PlayerZoomPolicy.BUTTON_SCALE, PlayerZoomPolicy.toggleTarget(zoomed = false), 0.0001f)
        assertEquals(PlayerZoomPolicy.MIN_SCALE, PlayerZoomPolicy.toggleTarget(zoomed = true), 0.0001f)
    }

    @Test
    fun zoomButtonScaleStaysInsideGestureLimits() {
        // 按钮放大也必须落在手势那条夹取区间里，免得以后有人把 BUTTON_SCALE 调到 MAX_SCALE 之上。
        assertTrue(PlayerZoomPolicy.BUTTON_SCALE >= PlayerZoomPolicy.MIN_SCALE)
        assertTrue(PlayerZoomPolicy.BUTTON_SCALE <= PlayerZoomPolicy.MAX_SCALE)
        assertEquals(
            PlayerZoomPolicy.BUTTON_SCALE,
            PlayerZoomPolicy.clampScale(PlayerZoomPolicy.BUTTON_SCALE),
            0.0001f
        )
    }

    @Test
    fun settingsAndPlayerStateStillGate() {
        assertFalse(seekAllowed(enabled = false))
        assertFalse(seekAllowed(prepared = false))
        assertFalse(seekAllowed(live = true))
        assertFalse(seekAllowed(playerReady = false))
        // 缩放之外的条件都满足时，缩放是唯一否决项。
        assertTrue(seekAllowed(enabled = true, prepared = true, live = false, playerReady = true))
    }
}
