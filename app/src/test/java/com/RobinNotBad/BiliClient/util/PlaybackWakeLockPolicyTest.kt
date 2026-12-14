package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [PlaybackWakeLockPolicy] 的口径：只有「服务活着且确实在放」才该锁住 CPU。 */
class PlaybackWakeLockPolicyTest {

    @Test
    fun 服务活着且在播放时持锁() {
        assertTrue(PlaybackWakeLockPolicy.shouldHold(serviceAlive = true, playing = true))
    }

    @Test
    fun 服务没进前台时不持锁() {
        assertFalse(PlaybackWakeLockPolicy.shouldHold(serviceAlive = false, playing = true))
    }

    @Test
    fun 暂停时不持锁() {
        assertFalse(PlaybackWakeLockPolicy.shouldHold(serviceAlive = true, playing = false))
    }

    @Test
    fun 服务没了也没在放时当然不持锁() {
        assertFalse(PlaybackWakeLockPolicy.shouldHold(serviceAlive = false, playing = false))
    }
}
