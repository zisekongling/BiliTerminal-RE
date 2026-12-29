package com.RobinNotBad.BiliClient.activity.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSubtitleClearanceTest {
    @Test fun collapsedSubtitleClearsMeasuredCapsule() {
        // 240dp 视口：原字幕距底 17dp，胶囊底距 20dp，高 30dp。
        assertEquals(-37f, PlayerSubtitleClearance.upwardTranslation(223, 190, 4), 0f)
    }

    @Test fun expandedSubtitleKeepsItsExistingPosition() {
        // 控制栏占位已给字幕留足空间，不重复抬升。
        assertEquals(0f, PlayerSubtitleClearance.upwardTranslation(164, 190, 4), 0f)
    }

    @Test fun largerCapsuleUsesActualBoundsAndGap() {
        // 大字号增加胶囊高度，按真实上沿计算，不假定 30dp。
        assertEquals(-57f, PlayerSubtitleClearance.upwardTranslation(223, 170, 4), 0f)
        assertEquals(-3f, PlayerSubtitleClearance.upwardTranslation(189, 190, 4), 0f)
    }
}
