package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackResourceTest {
    @Test fun reducePreloadForEitherConstraint() {
        assertEquals(3, PlayerBufferPolicy.shortPreloadCount(false, false))
        assertEquals(1, PlayerBufferPolicy.shortPreloadCount(true, false))
        assertEquals(1, PlayerBufferPolicy.shortPreloadCount(false, true))
        assertEquals(1, PlayerBufferPolicy.shortPreloadCount(true, true))
    }

    @Test fun restoreOnlyFromMuteAndRespectCurrentOutputRange() {
        assertEquals(6, MediaVolumeRestorer.restoreTarget(6, 0, 15))
        assertEquals(4, MediaVolumeRestorer.restoreTarget(6, 0, 4))
        assertNull(MediaVolumeRestorer.restoreTarget(6, 2, 15))
        assertNull(MediaVolumeRestorer.restoreTarget(0, 0, 15))
        assertNull(MediaVolumeRestorer.restoreTarget(-1, 0, 15))
        assertNull(MediaVolumeRestorer.restoreTarget(6, 0, 0))
    }
}
