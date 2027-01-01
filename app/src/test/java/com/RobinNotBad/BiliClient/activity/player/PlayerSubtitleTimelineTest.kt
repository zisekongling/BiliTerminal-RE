package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.activity.player.PlayerSubtitleTimeline.Change
import com.RobinNotBad.BiliClient.model.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSubtitleTimelineTest {
    @Test
    fun 切轨关闭或换视频后旧请求不再重试和报错() {
        val timeline = PlayerSubtitleTimeline()
        val first = timeline.beginLoad()
        val second = timeline.beginLoad()
        assertFalse(timeline.isCurrentLoad(first))
        assertTrue(timeline.isCurrentLoad(second))
        timeline.turnOff()
        assertFalse(timeline.isCurrentLoad(second))
        val third = timeline.beginLoad()
        timeline.resetForNewVideo()
        assertFalse(timeline.isCurrentLoad(third))
    }

    @Test
    fun advancesThroughGapsAndBackwardsSeekWithoutRepeatingUiUpdates() {
        val timeline = PlayerSubtitleTimeline()
        val track = arrayOf(Subtitle("开头", 1.0, 2.0), Subtitle("后半", 4.0, 5.0))
        assertTrue(timeline.finishLoad(timeline.beginLoad(), track))
        assertEquals(Change.Hide, timeline.advance(0f))
        assertEquals(Change.Show("开头"), timeline.advance(1f))
        assertEquals(Change.Unchanged, timeline.advance(2f))
        assertEquals(Change.Hide, timeline.advance(3f))
        assertEquals(Change.Unchanged, timeline.advance(3.5f))
        assertEquals(Change.Show("后半"), timeline.advance(4.5f))
        assertEquals(Change.Show("开头"), timeline.advance(1.5f))
    }

    @Test
    fun refreshesSameIndexWhenTrackChangesAndIgnoresPreviousRequests() {
        val timeline = PlayerSubtitleTimeline()
        val first = timeline.beginLoad()
        assertTrue(timeline.finishLoad(first, arrayOf(Subtitle("旧字幕", 1.0, 2.0))))
        assertEquals(Change.Show("旧字幕"), timeline.advance(1.5f))
        val slow = timeline.beginLoad()
        val latest = timeline.beginLoad()
        assertTrue(timeline.finishLoad(latest, arrayOf(Subtitle("新字幕", 1.0, 2.0))))
        assertFalse(timeline.finishLoad(slow, arrayOf(Subtitle("不该出现", 1.0, 2.0))))
        assertEquals(Change.Show("新字幕"), timeline.advance(1.5f))
    }

    @Test
    fun turningOffInvalidatesInFlightTrackAndClearsTheCurrentLine() {
        val timeline = PlayerSubtitleTimeline()
        val track = arrayOf(Subtitle("当前", 1.0, 2.0))
        assertTrue(timeline.finishLoad(timeline.beginLoad(), track))
        assertEquals(Change.Show("当前"), timeline.advance(1.5f))
        val inFlight = timeline.beginLoad()
        timeline.turnOff()
        assertFalse(timeline.finishLoad(inFlight, track))
        assertFalse(timeline.hasTrack)
        // 关字幕由控制器立即隐藏，不靠下一次进度更新。
        assertEquals(Change.Unchanged, timeline.advance(1.5f))
    }

    @Test
    fun switchingPartRejectsResultsFromPreviousPartAndAllowsNewPart() {
        val timeline = PlayerSubtitleTimeline()
        val previous = timeline.beginLoad()
        timeline.resetForNewVideo()
        val next = timeline.beginLoad()
        assertFalse(timeline.finishLoad(previous, arrayOf(Subtitle("上一 P", 1.0, 2.0))))
        assertFalse(timeline.hasTrack)
        assertTrue(timeline.finishLoad(next, arrayOf(Subtitle("这一 P", 1.0, 2.0))))
        assertEquals(Change.Show("这一 P"), timeline.advance(1.5f))
    }

    @Test
    fun missingTrackClearsPreviousDataAndEmptyTrackNeverDisplaysText() {
        val timeline = PlayerSubtitleTimeline()
        val track = arrayOf(Subtitle("旧字幕", 1.0, 2.0))
        assertTrue(timeline.finishLoad(timeline.beginLoad(), track))
        assertEquals(Change.Show("旧字幕"), timeline.advance(1.5f))
        assertFalse(timeline.finishLoad(timeline.beginLoad(), null))
        assertFalse(timeline.hasTrack)
        assertEquals(Change.Hide, timeline.advance(1.5f))
        assertTrue(timeline.finishLoad(timeline.beginLoad(), emptyArray()))
        assertEquals(Change.Hide, timeline.advance(1.5f))
        assertEquals(Change.Unchanged, timeline.advance(1.8f))
    }
}
