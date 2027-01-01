package com.RobinNotBad.BiliClient.ui.shortvideo

import org.junit.Assert.assertEquals
import org.junit.Test

/** 反馈 #909：短视频放大后双击应优先复原缩放，未放大时才暂停/继续。 */
class ShortVideoDoubleTapPolicyTest {

    @Test
    fun zoomedAndRestoreEnabledResetsZoom() {
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.RESET_ZOOM,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = true, scale = 1.5f),
        )
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.RESET_ZOOM,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = true, scale = 3f, minScale = 1f),
        )
    }

    @Test
    fun originalScaleAlwaysTogglesPlayback() {
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.TOGGLE_PLAY_PAUSE,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = true, scale = 1f),
        )
        // 浮点误差不算放大
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.TOGGLE_PLAY_PAUSE,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = true, scale = 1.0005f),
        )
    }

    @Test
    fun restoreDisabledKeepsPauseToggleWhileZoomed() {
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.TOGGLE_PLAY_PAUSE,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = false, scale = 2f),
        )
    }

    @Test
    fun invalidScaleDoesNotTriggerReset() {
        assertEquals(
            ShortVideoDoubleTapPolicy.Action.TOGGLE_PLAY_PAUSE,
            ShortVideoDoubleTapPolicy.resolve(restoreZoomFirst = true, scale = Float.NaN),
        )
    }
}
