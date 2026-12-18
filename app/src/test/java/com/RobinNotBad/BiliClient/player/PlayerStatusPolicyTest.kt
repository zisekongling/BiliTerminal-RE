package com.RobinNotBad.BiliClient.player

import org.junit.Assert.*
import org.junit.Test

class PlayerStatusPolicyTest {
    @Test fun percentagesMatchThePersistedChoices() {
        assertEquals(listOf("75%", "100%", "125%", "150%"), PlayerStatusPolicy.scaleLabels)
        assertEquals(listOf(0.75f, 1f, 1.25f, 1.5f), PlayerStatusPolicy.scaleValues.map(PlayerStatusPolicy::scale))
    }

    @Test fun defaultAndMalformedValuesKeepOriginalSize() {
        for (v in listOf(PlayerStatusPolicy.DEFAULT_SCALE, null, "", "-75", "0", "101", "NaN", "9999999999")) {
            assertEquals(1f, PlayerStatusPolicy.scale(v), 0f)
        }
    }

    @Test fun collapseRequiresOptInAndSomethingEnabled() {
        assertFalse(PlayerStatusPolicy.pin(keep = false, collapsed = true, cardOpen = false, anyEnabled = true))
        assertFalse(PlayerStatusPolicy.pin(keep = true, collapsed = true, cardOpen = false, anyEnabled = false))
        assertTrue(PlayerStatusPolicy.pin(keep = true, collapsed = true, cardOpen = false, anyEnabled = true))
    }

    @Test fun expandedControlsAndOpenCardsNeverGetDuplicateStatus() {
        assertFalse(PlayerStatusPolicy.pin(keep = true, collapsed = false, cardOpen = false, anyEnabled = true))
        assertFalse(PlayerStatusPolicy.pin(keep = true, collapsed = true, cardOpen = true, anyEnabled = true))
    }
}
