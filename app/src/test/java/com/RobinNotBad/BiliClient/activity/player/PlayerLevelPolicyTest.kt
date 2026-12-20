package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.activity.player.PlayerLevelPolicy.Direction
import org.junit.Assert.*
import org.junit.Test

class PlayerLevelPolicyTest {
    @Test fun startSideAndDominantAxis() {
        assertEquals(Direction.WAIT, PlayerLevelPolicy.direction(10f, 200, 2f, 8f, 8))
        assertEquals(Direction.HORIZONTAL, PlayerLevelPolicy.direction(10f, 200, 20f, -19f, 8))
        assertEquals(Direction.BRIGHTNESS, PlayerLevelPolicy.direction(99f, 200, 12f, -40f, 8))
        assertEquals(Direction.VOLUME, PlayerLevelPolicy.direction(100f, 200, -12f, 40f, 8))
    }

    @Test fun levelsFollowFingerAndClamp() {
        assertEquals(75, PlayerLevelPolicy.level(50, 50f, 200, 100))
        assertEquals(0, PlayerLevelPolicy.level(1, -100f, 200, 15))
        assertEquals(15, PlayerLevelPolicy.level(12, 100f, 200, 15))
        assertEquals(1, PlayerLevelPolicy.level(0, 12f, 200, 15))
    }

    @Test fun mutedRequiresExplicitConsent() {
        assertTrue(PlayerLevelPolicy.needsConfirmation(true, false))
        assertFalse(PlayerLevelPolicy.needsConfirmation(true, true))
        assertFalse(PlayerLevelPolicy.needsConfirmation(false, false))
    }
}
