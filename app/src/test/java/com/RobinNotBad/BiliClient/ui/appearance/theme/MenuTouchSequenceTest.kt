package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.view.MotionEvent.*
import com.RobinNotBad.BiliClient.ui.appearance.theme.MenuTouchSequence.Dispatch.*
import org.junit.Assert.assertEquals
import org.junit.Test

class MenuTouchSequenceTest {
    private fun result(vararg stream: Pair<Int, Int>) =
        MenuTouchSequence().let { g -> stream.map { g.route(it.first, it.second) } }

    @Test fun normalTapAndSingleFingerDragAreForwarded() {
        assertEquals(listOf(FORWARD, FORWARD, FORWARD),
            result(ACTION_DOWN to 1, ACTION_MOVE to 1, ACTION_UP to 1))
    }

    @Test fun neverReleaseRemainingFingerAsATapAfterAPinch() {
        assertEquals(listOf(FORWARD, CANCEL_CHILDREN, CONSUME, CONSUME, CONSUME, CONSUME, FORWARD, FORWARD),
            result(ACTION_DOWN to 1, ACTION_POINTER_DOWN to 2, ACTION_POINTER_UP to 2, ACTION_MOVE to 1,
                ACTION_MOVE to 1, ACTION_UP to 1, ACTION_DOWN to 1, ACTION_UP to 1))
    }

    @Test fun consumeAdditionalFingersAndSystemCancelButAcceptNextSequence() {
        assertEquals(listOf(FORWARD, CANCEL_CHILDREN, CONSUME, CONSUME, FORWARD, FORWARD),
            result(ACTION_DOWN to 1, ACTION_POINTER_DOWN to 2, ACTION_POINTER_DOWN to 3, ACTION_CANCEL to 3,
                ACTION_DOWN to 1, ACTION_UP to 1))
    }

    @Test fun aFreshDownResetsAnInterruptedGestureAndASingleCancelIsForwarded() {
        assertEquals(listOf(FORWARD, CANCEL_CHILDREN, FORWARD, FORWARD),
            result(ACTION_DOWN to 1, ACTION_POINTER_DOWN to 2, ACTION_DOWN to 1, ACTION_CANCEL to 1))
    }
}
