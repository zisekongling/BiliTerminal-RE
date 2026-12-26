package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.player.DanmakuStreamLoader
import com.RobinNotBad.BiliClient.player.FirstWindowResult
import org.junit.Assert.*
import org.junit.Test

class ListenVideoWorkTest {
    @Test fun preparePendingRequiresNewInstanceInBothDirections() {
        val state = ListenVideoPreparation<Any>()
        val old = Any()
        assertFalse(state.requiresRestart(old, true)) // 尚未配置：直接采用最新模式
        state.configured(old, false) // 尚未 onPrepared
        assertTrue(state.requiresRestart(old, true))
        val audio = Any()
        state.configured(audio, true)
        assertFalse(state.requiresRestart(audio, true))
        assertTrue(state.requiresRestart(audio, false))
        assertFalse(state.requiresRestart(old, true))
        state.clear()
        assertFalse(state.requiresRestart(audio, false))
    }

    @Test fun suppressedLoadsCannotCommitOrOccupyRestoredLoadSlot() {
        val work = ListenVideoDanmakuWork()
        val owner = Any()
        val before = work.claim(owner)!!
        assertNull(work.claim(owner))
        work.setSuspended(true)
        assertFalse(work.owns(before))
        assertNull(work.claim(owner))
        assertNull(work.whileOwned(before) { error("旧请求不应提交") })
        work.setSuspended(false)
        val after = work.claim(owner)!!
        work.finish(before)
        assertTrue(work.owns(after))
        work.finish(after)
        assertNotNull(work.claim(owner))
    }

    @Test fun changingSourceInvalidatesOldManagerEvenWithoutModeChange() {
        val work = ListenVideoDanmakuWork()
        val first = work.claim(Any())!!
        val second = work.claim(Any())!!
        assertFalse(work.owns(first))
        assertTrue(work.owns(second))
        work.finish(first)
        assertTrue(work.owns(second))
    }

    @Test fun suspendedSegmentGenerationNeverResumesAfterReturn() {
        val loader = DanmakuStreamLoader()
        assertNull(loader.stopped(0))
        loader.suspendForAudioOnly(true)
        assertEquals(FirstWindowResult.STALE, loader.stopped(0))
        assertEquals(FirstWindowResult.STALE, loader.stopped(1))
        loader.suspendForAudioOnly(false)
        assertEquals(FirstWindowResult.STALE, loader.stopped(0))
        assertNull(loader.stopped(2))
        loader.release()
        loader.suspendForAudioOnly(false)
        assertEquals(FirstWindowResult.STALE, loader.stopped(2))
    }

    @Test fun listenVideoScreenOptInNeverOverridesBackgroundEndErrorOrLocalAudio() {
        fun keep(fg: Boolean = true, error: Boolean = false, audio: Boolean = true,
                 localAudio: Boolean = false, ended: Boolean = false, pref: Boolean = false) =
            PlayerKeepScreenOnPolicy.shouldKeepScreenOn(fg, error, audio, localAudio, ended, pref)
        assertFalse(keep())
        assertTrue(keep(pref = true))
        assertFalse(keep(fg = false, pref = true))
        assertFalse(keep(error = true, pref = true))
        assertFalse(keep(ended = true, pref = true))
        assertFalse(keep(localAudio = true, pref = true))
        assertTrue(keep(audio = false))
        assertTrue(keep(audio = false, pref = true))
    }
}
