package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class CrownScrollObserverTest {
    private data class Event(val target: String, val dx: Int, val dy: Int, val x: Int?, val y: Int?)

    private val events = mutableListOf<Event>()
    private fun record(target: String, dx: Int, dy: Int, x: Int?, y: Int?) {
        events.add(Event(target, dx, dy, x, y))
    }

    @Test
    fun 非零初始偏移不计入位移且同一位置不重复记录() {
        val track = CrownScrollTrack("横滑", ::record, 120, 5)
        track.sample(120, 5)
        track.sample(92, 5)
        track.sample(92, 5)
        track.sample(96, -1)
        assertEquals(listOf(Event("横滑", -28, 0, 92, 5), Event("横滑", 4, -6, 96, -1)), events)
    }

    @Test
    fun 列表只记实际回调且不把布局刷新和窗口通知算进去() {
        val track = CrownScrollTrack("列表", ::record)
        track.onScrolled(0, 0)
        track.onScrolled(0, 14)
        track.sample(0, 14)
        track.onScrolled(-7, 0)
        assertEquals(listOf(Event("列表", 0, 14, null, null), Event("列表", -7, 0, null, null)), events)
    }

    @Test
    fun 嵌套容器独立计量且回收再挂不沿用旧偏移() {
        val outer = CrownScrollTrack("外层", ::record, 0, 30)
        val inner = CrownScrollTrack("内层", ::record, 0, 100)
        inner.sample(0, 115)
        outer.sample(0, 30)
        outer.sample(0, 46)
        val recycled = CrownScrollTrack("新行", ::record, 0, 0)
        recycled.sample(0, 2)
        assertEquals(
            listOf(Event("内层", 0, 15, 0, 115), Event("外层", 0, 16, 0, 46), Event("新行", 0, 2, 0, 2)),
            events
        )
    }
}
