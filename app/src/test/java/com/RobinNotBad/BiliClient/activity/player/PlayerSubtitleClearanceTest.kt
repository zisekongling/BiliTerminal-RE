package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSubtitleClearanceTest {
    @Test fun topCapsuleLeavesBottomSubtitlesInPlace() {
        assertEquals(0f, PlayerSubtitleClearance.downwardTranslation(203, 50, 17, 4), 0f)
        assertEquals(0f, PlayerSubtitleClearance.downwardTranslation(54, 50, 76, 4), 0f)
    }

    @Test fun tallSubtitleClearsMeasuredCapsuleAndGap() {
        assertEquals(14f, PlayerSubtitleClearance.downwardTranslation(40, 50, 17, 4), 0f)
    }

    @Test fun shortScreenNeverPushesSubtitlePastBottom() {
        assertEquals(17f, PlayerSubtitleClearance.downwardTranslation(20, 50, 17, 4), 0f)
        assertEquals(0f, PlayerSubtitleClearance.downwardTranslation(20, 50, -1, 4), 0f)
    }
}
