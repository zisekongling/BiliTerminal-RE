package com.RobinNotBad.BiliClient.adapter.video

import com.RobinNotBad.BiliClient.adapter.video.VideoBatch.Action
import com.RobinNotBad.BiliClient.adapter.video.VideoBatch.Result
import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.PlayerData
import com.RobinNotBad.BiliClient.service.download.BatchQuality
import com.RobinNotBad.BiliClient.util.view.DragSelectGesture
import com.RobinNotBad.BiliClient.util.view.MultiSelectModel
import org.junit.Assert.*
import org.junit.Test

class VideoBatchTest {
    @Test fun 菜单必须主动开启且只接受普通投稿() {
        val card = VideoCard().apply { aid = 9 }
        fun visible() = VideoCardMenu.Action.MULTI_SELECT in
            VideoCardMenu.actionsFor(card, false, batchAvailable = true)
        assertTrue(visible())
        assertFalse(VideoCardMenu.Action.MULTI_SELECT in VideoCardMenu.actionsFor(card, false))
        for (type in listOf("media_bangumi", "live", "audio", "au")) {
            card.type = type
            assertFalse(visible())
        }
        card.type = "video"
        card.favType = 12
        assertFalse(visible())
        card.favType = 2
        card.epid = 3
        assertFalse(visible())
        card.epid = 0
        card.aid = 0
        assertFalse(visible())
    }

    @Test fun 点击预选后拖动经过多行只翻转一次() {
        val model = MultiSelectModel(BooleanArray(5) { true })
        model.setChecked(0, true)
        model.toggle(1)
        val drag = DragSelectGesture({ model.isChecked(it) || model.setChecked(it, true) }, { model.toggle(it) })
        assertTrue(drag.begin(1))
        drag.moveTo(4)
        drag.moveTo(2)
        drag.end()
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 4), model.selectedIndices())
    }

    private class Fake : VideoBatch.Gateway {
        val writes = mutableListOf<Long>()
        var active = true
        var cancelAt = -1L
        var unsupported = -1L
        fun exists(id: Long): Boolean {
            if (id == cancelAt) active = false
            if (id == 7L) throw VideoBatch.Rejected(-101)
            if (id == 4L) error("模拟连接中断")
            return id == 2L
        }
        override fun liked(aid: Long) = exists(aid)
        override fun like(aid: Long): Int {
            writes.add(aid)
            return when (aid) { 3L -> -400; 5L -> -412; else -> 0 }
        }
        override fun saved(aid: Long, folder: Long): Boolean {
            assertEquals(17L, folder)
            return exists(aid)
        }
        override fun save(aid: Long, folder: Long): Int {
            assertEquals(17L, folder)
            return like(aid)
        }
        override fun enqueue(aid: Long, quality: Int, active: () -> Boolean): Result {
            assertEquals(64, quality)
            if (exists(aid)) return Result.EXISTS
            if (!active()) return Result.STOPPED
            if (aid == unsupported) return Result.UNSUPPORTED
            if (aid == 3L) return Result.QUALITY
            writes.add(aid)
            return Result.DONE
        }
    }

    private val actions = listOf(Action.Like, Action.Save(17), Action.Download(64))

    @Test fun 三种操作单次提交并统计失败与重复() {
        for (action in actions) {
            val fake = Fake()
            val report = VideoBatch.execute(listOf(1, 1, 2, 3, 4, 0), action, fake) { fake.active }
            assertEquals(1, report[Result.DONE])
            assertEquals(1, report[Result.EXISTS])
            assertEquals(1, report[Result.UNSUPPORTED])
            assertEquals(2, report[Result.FAILED] + report[Result.QUALITY])
            assertEquals(if (action is Action.Download) listOf(1L) else listOf(1L, 3L), fake.writes)
        }
    }

    @Test fun 充电专属稿件按不支持跳过且继续处理后面的稿件() {
        val fake = Fake().apply { unsupported = 8 }
        val report = VideoBatch.execute(listOf(8, 1, 3), Action.Download(64), fake) { true }
        assertEquals(1, report[Result.UNSUPPORTED])
        assertEquals(0, report[Result.FAILED])
        assertEquals(1, report[Result.DONE])
        assertEquals(1, report[Result.QUALITY])
        assertEquals(listOf(1L), fake.writes)
    }

    @Test fun 三种操作在查询期间取消或换号不再写入() {
        for (action in actions) {
            val fake = Fake().apply { cancelAt = 3 }
            val report = VideoBatch.execute(listOf(1, 3, 6), action, fake) { fake.active }
            assertEquals(listOf(1L), fake.writes)
            assertEquals(2, report[Result.STOPPED])
        }
    }

    @Test fun 风控后停止且不重试() {
        val fake = Fake()
        val report = VideoBatch.execute(listOf(5, 6), Action.Like, fake) { true }
        assertEquals(-412, report.code)
        assertEquals(1, report[Result.STOPPED])
        assertEquals(listOf(5L), fake.writes)
    }

    @Test fun 查询发现凭据失效时不提交也不继续() {
        val fake = Fake()
        val report = VideoBatch.execute(listOf(7, 6), Action.Like, fake) { true }
        assertEquals(-101, report.code)
        assertTrue(fake.writes.isEmpty())
        assertEquals(1, report[Result.STOPPED])
    }

    @Test fun 不能按可选列表接受降档() {
        val data = PlayerData().apply {
            qnValueList = intArrayOf(64, 32)
            servedMuxedQn = 32
            videoUrl = "离线占位"
        }
        assertFalse(BatchQuality.matches(data, 64))
        assertTrue(BatchQuality.matches(data, 32))
    }
}
