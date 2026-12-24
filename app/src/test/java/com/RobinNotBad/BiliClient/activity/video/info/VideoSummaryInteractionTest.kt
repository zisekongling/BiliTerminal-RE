package com.RobinNotBad.BiliClient.activity.video.info

import org.junit.Assert.*
import org.junit.Test

class VideoSummaryInteractionTest {

    @Test fun secondTapRenewsRevealButDoesNotDuplicateRequest() {
        val state = VideoSummaryInteraction()
        val request = state.beginRequest(100)!!
        state.onUserInteraction()
        assertNull(state.beginRequest(120))
        val reveal = state.finishRequest(request)!!
        assertTrue(state.canReveal(reveal, 120))
        assertFalse(state.canReveal(reveal, 100))
        assertNull(state.finishRequest(request))
        assertNotNull(state.beginRequest(120))
    }

    @Test fun movingOrTouchingWhileLoadingKeepsResultButCancelsReveal() {
        val state = VideoSummaryInteraction()
        val request = state.beginRequest(100)!!
        // 哪怕位置又回到原处，后续手势也已经撤销自动定位。
        state.onUserInteraction()
        val reveal = state.finishRequest(request)!!
        assertFalse(state.canReveal(reveal, 100))
        assertNotNull(state.beginRequest(100))
    }

    @Test fun flingOrOtherScrollWithoutInputEventAlsoCancelsReveal() {
        val state = VideoSummaryInteraction()
        val request = state.beginRequest(100)!!
        val reveal = state.finishRequest(request)!!
        assertTrue(state.canReveal(reveal, 100))
        assertFalse(state.canReveal(reveal, 101))
    }

    @Test fun anotherTapOrPageChangeBeforeLayoutInvalidatesOldReveal() {
        val state = VideoSummaryInteraction()
        val first = state.newReveal(100)
        val second = state.newReveal(100)
        assertFalse(state.canReveal(first, 100))
        assertTrue(state.canReveal(second, 100))
        state.onUserInteraction()
        assertFalse(state.canReveal(second, 100))
    }

    @Test fun disposeRejectsOldResultAndDelayedLayout() {
        val state = VideoSummaryInteraction()
        val reveal = state.newReveal(100)
        val request = state.beginRequest(100)!!
        state.dispose()
        val next = state.beginRequest(100)!!
        assertNull(state.finishRequest(request))
        assertFalse(state.canReveal(reveal, 100))
        assertNotNull(state.finishRequest(next))
    }

    @Test fun resultFromAnotherBindingCannotFinishThisRequest() {
        val old = VideoSummaryInteraction()
        val current = VideoSummaryInteraction()
        val oldRequest = old.beginRequest(100)!!
        val currentRequest = current.beginRequest(100)!!
        assertNull(current.finishRequest(oldRequest))
        assertTrue(current.canReveal(current.finishRequest(currentRequest)!!, 100))
    }

    @Test fun alreadyVisibleHeaderAndPreviewKeepCurrentPosition() {
        assertNull(VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 110, 280))
    }

    @Test fun belowFoldOrClippedPreviewAlignToHeaderWithoutPaddingOverlap() {
        assertEquals(310, VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 320, 360))
        assertEquals(240, VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 250, 290))
    }

    @Test fun headerAboveViewportAlignsWithTopPaddingAndClampsZero() {
        assertEquals(70, VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 80, 180))
        assertEquals(0, VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 6, 100))
    }

    @Test fun noViewportOrUnmeasuredCardDoNotScroll() {
        assertNull(VideoSummaryInteraction.targetScrollY(100, 30, 10, 20, 300, 350))
        assertNull(VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 300, 300))
        assertNull(VideoSummaryInteraction.targetScrollY(100, 200, 10, 20, 110, 700))
    }
}
