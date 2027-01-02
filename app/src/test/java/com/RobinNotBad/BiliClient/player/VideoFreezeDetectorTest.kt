package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.player.VideoFreezeDetector.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFreezeDetectorTest {

    /** 每拍 250ms、1x 速度下位置前进 250ms，模拟正常播放的采样。 */
    private fun VideoFreezeDetector.advance(
        fromMs: Long, toMs: Long, startPositionMs: Int, outputFps: Float
    ): Pair<Action, Int> {
        var action = Action.NONE
        var position = startPositionMs
        var t = fromMs + 250L
        while (t <= toMs) {
            position += 250
            val result = onSample(true, position, outputFps, t)
            // 区间内只要触发过一次就带回该动作（触发后的冷却拍会回 NONE）。
            if (result != Action.NONE) action = result
            t += 250L
        }
        return action to position
    }

    @Test fun neverRebuildsWhenDeviceDoesNotReportOutputFps() {
        val d = VideoFreezeDetector()
        // 从没出现过 outputFps > 0：即便「画面没出」持续很久，也不能把读取不到指标当成冻结。
        val (action, _) = d.advance(0L, 20_000L, 0, outputFps = 0f)
        assertEquals(Action.NONE, action)
        assertEquals(0, d.rebuildCount)
    }

    @Test fun rebuildsWhenPositionAdvancesWithoutOutputFrames() {
        val d = VideoFreezeDetector()
        assertEquals(Action.NONE, d.onSample(true, 0, 24f, 0L))
        val (action, _) = d.advance(250L, 6_500L, 0, outputFps = 0f)
        assertEquals(Action.REBUILD, action)
        assertEquals(1, d.rebuildCount)
    }

    @Test fun positionNotAdvancingDoesNotTriggerFreeze() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 24f, 0L)
        var action = Action.NONE
        for (t in 250L..20_000L step 250L) {
            // 位置不动由停滞看门狗处理，这里不能抢着重建。
            action = d.onSample(true, 500, 0f, t)
        }
        assertEquals(Action.NONE, action)
        assertEquals(0, d.rebuildCount)
    }

    @Test fun pausedOrBackgroundTimeDoesNotCount() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 24f, 0L)
        d.advance(250L, 1_000L, 0, outputFps = 0f)
        // 暂停 30 秒：eligible=false 期间不计时。
        d.onSample(false, 1_000, 0f, 1_250L)
        d.onSample(false, 2_000, 0f, 31_250L)
        // 恢复播放后需要重新累计满 4.5 秒，而不是一上来就触发。
        val (early, pos) = d.advance(31_250L, 35_000L, 2_000, outputFps = 0f)
        assertEquals(Action.NONE, early)
        val (triggered, _) = d.advance(35_000L, 36_500L, pos, outputFps = 0f)
        assertEquals(Action.REBUILD, triggered)
    }

    @Test fun outputFramesReturningClearsWindow() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 24f, 0L)
        val (_, pos) = d.advance(250L, 3_000L, 0, outputFps = 0f)
        // 冻结计时期间恢复出帧：计时清零，之后再断要重新等满 4.5 秒。
        assertEquals(Action.NONE, d.onSample(true, pos, 24f, 3_250L))
        val (stillNone, pos2) = d.advance(3_250L, 7_000L, pos, outputFps = 0f)
        assertEquals(Action.NONE, stillNone)
        val (triggered, _) = d.advance(7_000L, 8_000L, pos2, outputFps = 0f)
        assertEquals(Action.REBUILD, triggered)
    }

    @Test fun cooldownAndBudgetStopAfterTwoRebuilds() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 30f, 0L)
        val (first, pos) = d.advance(250L, 6_500L, 0, outputFps = 0f)
        assertEquals(Action.REBUILD, first)
        assertEquals(1, d.rebuildCount)
        // 冷却期内（12 秒）不重复触发。
        val (cooled, pos2) = d.advance(6_500L, 19_000L, pos, outputFps = 0f)
        assertEquals(Action.NONE, cooled)
        val (second, pos3) = d.advance(19_000L, 25_500L, pos2, outputFps = 0f)
        assertEquals(Action.REBUILD, second)
        assertEquals(2, d.rebuildCount)
        // 第三次冻结只提示一次放弃；之后静默，不再每 12 秒弹一次。
        val (cooled2, pos4) = d.advance(25_500L, 33_000L, pos3, outputFps = 0f)
        assertEquals(Action.NONE, cooled2)
        val (giveUp, pos5) = d.advance(33_250L, 40_000L, pos4, outputFps = 0f)
        assertEquals(Action.GIVE_UP, giveUp)
        val (silent, _) = d.advance(40_000L, 60_000L, pos5, outputFps = 0f)
        assertEquals(Action.NONE, silent)
    }

    @Test fun healthyPlaybackRestoresBudget() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 30f, 0L)
        val (first, pos) = d.advance(250L, 6_500L, 0, outputFps = 0f)
        assertEquals(Action.REBUILD, first)
        val (second, pos2) = d.advance(19_000L, 25_500L, pos, outputFps = 0f)
        assertEquals(Action.REBUILD, second)
        assertEquals(2, d.rebuildCount)
        // 连续正常出帧 15 秒后预算归还，下一次冻结还能自动恢复。
        var pos3 = pos2
        for (tick in 1..63) {
            pos3 += 250
            // 可验证的新报告值；恒定正 FPS 也可能只是最后一次渲染留下的缓存。
            assertEquals(Action.NONE, d.onSample(true, pos3, 29f + tick % 2, 25_500L + tick * 250L))
        }
        val (triggered, _) = d.advance(41_000L, 47_500L, pos3, outputFps = 0f)
        assertEquals(Action.REBUILD, triggered)
        assertEquals(1, d.rebuildCount)
    }

    @Test fun newSourceResetsEverything() {
        val d = VideoFreezeDetector()
        d.onSample(true, 0, 30f, 0L)
        val (first, _) = d.advance(250L, 6_500L, 0, outputFps = 0f)
        assertEquals(Action.REBUILD, first)
        d.onNewSource()
        // 新源未出过帧前不布防。
        val (action, _) = d.advance(10_000L, 25_000L, 0, outputFps = 0f)
        assertEquals(Action.NONE, action)
        assertEquals(0, d.rebuildCount)
    }
}
