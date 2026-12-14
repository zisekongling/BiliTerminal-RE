package com.RobinNotBad.BiliClient.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** 转发预览及合集条目都从 VideoInfo 构造卡片，不能把详情里已有的时长丢掉。 */
class VideoInfoCardTest {
    @Test
    fun toCard_保留格式化时长() {
        val info = VideoInfo().apply {
            duration = "01:23"
            title = "标题"
            stats = null // 防御空 staff / stats 的旧行为不能被这次修复破坏。
        }

        assertEquals("", info.toCard().view)
        assertEquals(83L, info.toCard().duration)
    }

    @Test
    fun toCard_兼容小时和缺失时长() {
        assertEquals(3723L, VideoInfo().apply { duration = "1:02:03" }.toCard().duration)
        assertEquals(0L, VideoInfo().toCard().duration)
    }
}
