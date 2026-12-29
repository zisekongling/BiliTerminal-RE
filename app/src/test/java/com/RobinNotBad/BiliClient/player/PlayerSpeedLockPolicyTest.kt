package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.activity.settings.PlayerSettingsPlan
import com.RobinNotBad.BiliClient.util.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSpeedLockPolicyTest {
    @Test fun upwardDragGetsPriorityUntilPastTopOrOutsideSides() {
        fun within(x: Float, y: Float) = PlayerSpeedLockPolicy.withinDragReach(x, y, 60, 188, 40, 24f)
        assertTrue(within(124f, 200f))
        assertTrue(within(36f, 16f))
        assertTrue(within(212f, 40f))
        assertFalse(within(124f, 15f))
        assertFalse(within(35f, 100f))
        assertFalse(within(213f, 100f))
    }

    private val unlocked = PlayerSpeedLockPolicy.State()

    @Test
    fun locksAtThreeTimesAndRestoresPreviousSpeed() {
        val locked = PlayerSpeedLockPolicy.lock(unlocked, 1.37f)

        assertTrue(locked.active)
        assertEquals(3.0f, PlayerSpeedLockPolicy.speedFor(locked, 0.5f), 0.0001f)
        assertEquals(3.0f, PlayerSpeedLockPolicy.speedFor(locked, 4.0f), 0.0001f)
        assertEquals(1.37f, PlayerSpeedLockPolicy.restoreSpeed(locked)!!, 0.0001f)
    }

    @Test
    fun `非直播都能恢复锁前倍速，外挂音轨固定一倍时推迟恢复`() {
        val locked = PlayerSpeedLockPolicy.lock(unlocked, 1.37f)
        assertEquals(1.37f, PlayerSpeedLockPolicy.restoreSpeed(locked)!!, 0.0001f)
        val target = PlayerSpeedLockPolicy.RestoreTarget.PLAYER
        assertEquals(target, PlayerSpeedLockPolicy.restoreTarget(live = false, externalAudioLocked = false))
        assertEquals(
            PlayerSpeedLockPolicy.RestoreTarget.EXTERNAL_UNLOCK,
            PlayerSpeedLockPolicy.restoreTarget(live = false, externalAudioLocked = true)
        )
        assertEquals(
            PlayerSpeedLockPolicy.RestoreTarget.NONE,
            PlayerSpeedLockPolicy.restoreTarget(live = true, externalAudioLocked = true)
        )
    }

    @Test
    fun repeatedLockKeepsOriginalRestoreSpeed() {
        val first = PlayerSpeedLockPolicy.lock(unlocked, 1.5f)
        val second = PlayerSpeedLockPolicy.lock(first, 2.0f)

        assertSame(first, second)
        assertEquals(1.5f, PlayerSpeedLockPolicy.restoreSpeed(second)!!, 0.0001f)
    }

    @Test
    fun clampsRestoreSpeedAndRejectsDirtyValues() {
        assertEquals(4.0f, PlayerSpeedLockPolicy.restoreSpeed(PlayerSpeedLockPolicy.lock(unlocked, 9f))!!, 0.0001f)
        assertEquals(0.25f, PlayerSpeedLockPolicy.restoreSpeed(PlayerSpeedLockPolicy.lock(unlocked, 0.01f))!!, 0.0001f)
        assertEquals(1.0f, PlayerSpeedLockPolicy.restoreSpeed(PlayerSpeedLockPolicy.lock(unlocked, Float.NaN))!!, 0.0001f)
    }

    @Test
    fun unlockedStateKeepsNormalSpeedPolicyAndHasNothingToRestore() {
        assertFalse(unlocked.active)
        assertNull(PlayerSpeedLockPolicy.restoreSpeed(unlocked))
        assertEquals(2.0f, PlayerSpeedLockPolicy.speedFor(unlocked, 2.0f), 0.0001f)
        assertEquals(4.0f, PlayerSpeedLockPolicy.speedFor(unlocked, 9f), 0.0001f)
    }

    @Test
    fun disabledLockDoesNotOfferThreeTimesBoostLock() {
        assertTrue(PlayerSpeedLockPolicy.DEFAULT_ENABLED)
        assertFalse(PlayerSpeedLockPolicy.isLockableBoost(3f, enabled = false))
        val key = SettingsKeys.PLAYER_SPEED_LOCK
        assertEquals(PlayerSettingsPlan.Fold.LONGPRESS, PlayerSettingsPlan.byKey.getValue(key).fold)
        assertEquals(SettingsKeys.PLAYER_LONGCLICK,
            PlayerSettingsPlan.prerequisite(key, { _, _ -> false }, { _, d -> d }))
    }

    @Test
    fun onlyThreeTimesBoostOffersTheCapsule() {
        assertTrue(PlayerSpeedLockPolicy.isLockableBoost(3.0f))
        assertTrue(PlayerSpeedLockPolicy.isLockableBoost(3.0005f))
        assertFalse(PlayerSpeedLockPolicy.isLockableBoost(2.0f))
        assertFalse(PlayerSpeedLockPolicy.isLockableBoost(3.1f))
        assertFalse(PlayerSpeedLockPolicy.isLockableBoost(Float.NaN))
    }

    @Test
    fun `拖入提示跟随已锁定胶囊的不透明度，只有压住待锁定时高亮`() {
        val locked = PlayerSpeedLockPolicy.CapsuleMode.LOCKED.hintAlpha
        assertEquals(0.6f, locked, 0f)
        assertEquals(locked, PlayerSpeedLockPolicy.CapsuleMode.BOOST_OFFER.hintAlpha, 0f)
        assertEquals(1f, PlayerSpeedLockPolicy.CapsuleMode.RELEASE_TO_LOCK.hintAlpha, 0f)
    }

    @Test
    fun capsuleFollowsLongPressHoverAndLockTransitions() {
        val hidden = PlayerSpeedLockPolicy.CapsuleMode.HIDDEN
        val offer = PlayerSpeedLockPolicy.CapsuleMode.BOOST_OFFER
        val release = PlayerSpeedLockPolicy.CapsuleMode.RELEASE_TO_LOCK
        val locked = PlayerSpeedLockPolicy.CapsuleMode.LOCKED

        assertEquals(offer, PlayerSpeedLockPolicy.capsuleMode(false, true, false, false))
        assertEquals(release, PlayerSpeedLockPolicy.capsuleMode(false, true, true, false))
        assertEquals(locked, PlayerSpeedLockPolicy.capsuleMode(true, true, true, false))
        assertEquals(hidden, PlayerSpeedLockPolicy.capsuleMode(false, false, false, false))
        assertEquals(hidden, PlayerSpeedLockPolicy.capsuleMode(false, true, true, true))
        assertEquals(hidden, PlayerSpeedLockPolicy.capsuleMode(true, false, false, true))
    }
}
