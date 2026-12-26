package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.activity.player.PlayerQuickScaleHold.Decision.*
import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan
import com.RobinNotBad.BiliClient.util.SettingsKeys as K
import org.junit.Assert.*
import org.junit.Test

class PlayerQuickScaleHoldTest {
    @Test fun zeroIsLegacyDistanceOnlyAndInvalidValuesAreNotTimingOverrides() {
        val gate = PlayerQuickScaleHold()
        assertEquals(0, PlayerQuickScaleHold.millis(PlayerQuickScaleHold.DEFAULT))
        for (raw in listOf("-1", "350", "1001", "broken")) assertEquals(0, PlayerQuickScaleHold.millis(raw))
        gate.begin(1000, 42f, 42f, 0)
        assertEquals(PASS, gate.move(1000, 42f, 70f, 5))
    }

    @Test fun exactBoundaryFromSecondDownAndJitterIsNotAPan() {
        for (choice in PlayerQuickScaleHold.values.drop(1)) {
            val ms = PlayerQuickScaleHold.millis(choice)
            val gate = PlayerQuickScaleHold()
            gate.begin(4321, 42f, 42f, ms)
            assertEquals(WAIT, gate.move(4321L + ms - 1, 45f, 46f, 5))
            assertEquals(PASS, gate.move(4321L + ms, 42f, 42f, 5))
            assertEquals(PASS, gate.move(4321L + ms + 1, 42f, 54f, 5))
        }
    }

    @Test fun earlyRealDragIsRejectedAndFreshSecondDownGetsItsOwnClock() {
        val gate = PlayerQuickScaleHold()
        gate.begin(1000, 50f, 20f, 300)
        assertEquals(REJECT, gate.move(1299, 54f, 24f, 5))
        gate.begin(1300, 80f, 60f, 300)
        assertEquals(WAIT, gate.move(1301, 80f, 60f, 5))
        gate.reset()
        assertEquals(PASS, gate.move(1302, 20f, 92f, 5))
    }

    @Test fun bothSettingsAreIndividuallyRoutableAndUseCorrectParent() {
        fun parent(key: String, off: String) = PlayerSettingsPlan.prerequisite(key, { k, d -> k != off && d }, { _, d -> d })
        for (key in listOf(K.PLAYER_QUICK_SCALE, K.PLAYER_QUICK_SCALE_HOLD_MS)) {
            assertEquals(PlayerSettingsPlan.Page.PICTURE, PlayerSettingsPlan.byKey.getValue(key).page)
            assertEquals(K.PLAYER_SCALE, parent(key, K.PLAYER_SCALE))
            assertNull(parent(key, ""))
        }
        assertEquals(K.PLAYER_QUICK_SCALE, parent(K.PLAYER_QUICK_SCALE_HOLD_MS, K.PLAYER_QUICK_SCALE))
    }
}
