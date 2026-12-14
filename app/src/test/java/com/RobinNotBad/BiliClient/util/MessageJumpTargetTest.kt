package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MessageJumpTarget] 的单元测试。
 *
 * 用例全部取自真实 msgfeed 响应里的链接形态（值只留公开可推的 id，见 R31）：
 * 动态评论、旧式动态、视频、专栏、@ 流、点赞流，以及两条边界——
 * **enterUri 必须压过 comment/detail 里的评论主体 oid**（这正是本次 bug 的成因），
 * 以及**认不出时不许瞎猜**（返回 UNKNOWN，交给调用方走老逻辑）。
 */
class MessageJumpTargetTest {

    @Test
    fun 动态评论的uri取opusId而不是评论主体oid() {
        // 真实同一行：subject_id 与 uri 里的 opus id 不是一个数，status 页要的是后者
        val target = MessageJumpTarget.resolve(
            "https://www.bilibili.com/opus/1276322555067629569",
            "",
            417252076L, "reply", 11
        )
        assertEquals(MessageJumpTarget.KIND_OPUS, target.kind)
        assertEquals(1276322555067629569L, target.id)
    }

    @Test
    fun native里的enterUri优先于评论主体oid() {
        val target = MessageJumpTarget.parse(
            "bilibili://comment/detail/11/417252076/321736829633/?subType=0&enterUri=bilibili://opus/detail/1276322555067629569"
        )
        assertEquals(MessageJumpTarget.KIND_OPUS, target.kind)
        assertEquals(1276322555067629569L, target.id)
    }

    @Test
    fun uri为空时用native的enterUri() {
        val target = MessageJumpTarget.resolve(
            "",
            "bilibili://comment/detail/11/417252076/321736829633/?enterUri=bilibili://opus/detail/1276322555067629569",
            417252076L, "reply", 11
        )
        assertEquals(MessageJumpTarget.KIND_OPUS, target.kind)
        assertEquals(1276322555067629569L, target.id)
    }

    @Test
    fun 新式动态t_bilibili短链() {
        val target = MessageJumpTarget.resolve(
            "https://t.bilibili.com/1132096174600224805#reply325689792208",
            "bilibili://opus/detail/1132096174600224805",
            1132096174600224805L, "dynamic", 17
        )
        assertEquals(MessageJumpTarget.KIND_DYNAMIC, target.kind)
        assertEquals(1132096174600224805L, target.id)
    }

    @Test
    fun 视频链接取BV() {
        val target = MessageJumpTarget.resolve(
            "https://www.bilibili.com/video/BV1us4y147V9", "", 948286081L, "video", 1
        )
        assertEquals(MessageJumpTarget.KIND_VIDEO, target.kind)
        assertEquals("BV1us4y147V9", target.bvid)
    }

    @Test
    fun 视频链接带查询串也能取BV() {
        val target = MessageJumpTarget.parse("https://www.bilibili.com/video/BV14jnb6mEDU?dm_progress=726")
        assertEquals(MessageJumpTarget.KIND_VIDEO, target.kind)
        assertEquals("BV14jnb6mEDU", target.bvid)
    }

    @Test
    fun 专栏链接取cv号() {
        val target = MessageJumpTarget.resolve(
            "https://www.bilibili.com/read/cv48106176", "", 48106176L, "article", 12
        )
        assertEquals(MessageJumpTarget.KIND_ARTICLE, target.kind)
        assertEquals(48106176L, target.id)
    }

    @Test
    fun 没有链接时按专栏兜底() {
        val target = MessageJumpTarget.resolve("", "", 48106176L, "article", 12)
        assertEquals(MessageJumpTarget.KIND_ARTICLE, target.kind)
        assertEquals(48106176L, target.id)
    }

    @Test
    fun 没有链接时动态类交给OpusApi按id判新旧() {
        val target = MessageJumpTarget.resolve("", "", 1132096174600224805L, "dynamic", 17)
        assertEquals(MessageJumpTarget.KIND_OPUS, target.kind)
        assertEquals(1132096174600224805L, target.id)
    }

    @Test
    fun 认不出的链接与空主体都不瞎猜() {
        assertTrue(MessageJumpTarget.resolve("https://www.bilibili.com/", "", 0L, "video", 1).isKnown.not())
        assertTrue(MessageJumpTarget.resolve(null, null, -1L, null, -1).isKnown.not())
        assertTrue(MessageJumpTarget.parse("这是一段没有链接的文案").isKnown.not())
    }

    @Test
    fun uri认不出时退到native() {
        val target = MessageJumpTarget.resolve(
            "https://www.bilibili.com/", "bilibili://following/detail/678126888853438469", 0L, "dynamic", 0
        )
        assertEquals(MessageJumpTarget.KIND_DYNAMIC, target.kind)
        assertEquals(678126888853438469L, target.id)
    }
}
