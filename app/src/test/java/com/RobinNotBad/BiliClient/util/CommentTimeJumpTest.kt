package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CommentTimeJump.durationSec] 的纯 JVM 单测。
 *
 * 视频详情页与评论详情页共用这一份口径，所以第 1P 优先、缺页退回时长字符串、
 * 都拿不到返回 0（调用方据此不做时间戳识别）三条都得钉住。
 */
class CommentTimeJumpTest {

    private fun info(pageDurations: ArrayList<Long>, duration: String?): VideoInfo =
        VideoInfo().apply {
            this.pageDurations = pageDurations
            this.duration = duration
        }

    @Test
    fun 第1P时长优先于时长字符串() {
        val v = info(arrayListOf(300L, 400L), "11:00")
        assertEquals("应取第 1P 的 300 秒", 300, CommentTimeJump.durationSec(v))
    }

    @Test
    fun 缺第1P时退回时长字符串() {
        assertEquals("空的分P表", 754, CommentTimeJump.durationSec(info(ArrayList(), "12:34")))
        assertEquals("第 1P 时长是 0 也算缺", 754, CommentTimeJump.durationSec(info(arrayListOf(0L), "12:34")))
    }

    @Test
    fun 两者都没有时返回0() {
        assertEquals("空分P + 空时长", 0, CommentTimeJump.durationSec(info(ArrayList(), null)))
        assertEquals("空分P + 空串", 0, CommentTimeJump.durationSec(info(ArrayList(), "")))
        assertEquals("时长字符串认不出来", 0, CommentTimeJump.durationSec(info(ArrayList(), "未知")))
    }

    @Test
    fun 分P表为null时不崩() {
        val v = VideoInfo().apply {
            pageDurations = null
            duration = "3:05"
        }
        assertEquals("退回时长字符串", 185, CommentTimeJump.durationSec(v))
    }

    @Test
    fun 时分秒格式的时长也认() {
        val v = info(ArrayList(), "1:02:03")
        assertEquals("3723 秒", 3723, CommentTimeJump.durationSec(v))
    }
}
