package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class TopbarCornerInsetTest {
    @Test fun roundLayoutIgnoresInset() {
        assertEquals(0, TopbarCornerInset.resolvePx(12, 2f, true))
        assertEquals(24, TopbarCornerInset.resolvePx(12, 2f, false))
    }

    @Test fun normalLayoutClampsBeforeScaling() {
        assertEquals(0, TopbarCornerInset.resolvePx(0, 2f, false))
        assertEquals(0, TopbarCornerInset.resolvePx(-1, 2f, false))
        assertEquals(36, TopbarCornerInset.resolvePx(Int.MAX_VALUE, 1.5f, false))
    }

    @Test fun nextPaddingIsIdempotentWhenAppliedTwice() {
        val first = TopbarCornerInset.nextPadding(
            currentLeft = 10,
            currentRight = 12,
            previousAppliedPx = 0,
            raw = 12,
            density = 2f,
            roundMode = false
        )
        assertEquals(34, first.left)
        assertEquals(36, first.right)
        assertEquals(24, first.appliedPx)

        val second = TopbarCornerInset.nextPadding(
            currentLeft = first.left,
            currentRight = first.right,
            previousAppliedPx = first.appliedPx,
            raw = 12,
            density = 2f,
            roundMode = false
        )
        assertEquals(first, second)
    }

    @Test fun switchingToRoundAndBackRestoresTheSavedInset() {
        val state = TopbarCornerInset.nextPadding(
            currentLeft = 34,
            currentRight = 36,
            previousAppliedPx = 24,
            raw = 12,
            density = 2f,
            roundMode = true
        )
        assertEquals(10, state.left)
        assertEquals(12, state.right)
        assertEquals(0, state.appliedPx)

        val restored = TopbarCornerInset.nextPadding(
            state.left, state.right, state.appliedPx, raw = 12, density = 2f, roundMode = false
        )
        assertEquals(TopbarCornerInset.PaddingState(34, 36, 24), restored)
    }

    @Test fun editingAndClearingTheInsetPreservesOriginalPadding() {
        val edited = TopbarCornerInset.nextPadding(34, 36, 24, raw = 4, density = 2f, roundMode = false)
        assertEquals(TopbarCornerInset.PaddingState(18, 20, 8), edited)
        val cleared = TopbarCornerInset.nextPadding(
            edited.left, edited.right, edited.appliedPx, raw = 0, density = 2f, roundMode = false
        )
        assertEquals(TopbarCornerInset.PaddingState(10, 12, 0), cleared)
    }
}
