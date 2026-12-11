package com.RobinNotBad.BiliClient.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 番剧详情页「上次看到哪一集」的纯解析与判据测试（反馈 #516）。
 *
 * 这几道闸门决定详情页进页后要不要动界面：判据宽了会把用户刚点的集抢走、把历史来路的行为改掉，
 * 判据严了又会让「上次看到哪一集」永远定位不上。只测纯函数，不发请求、不碰界面、不读资源。
 */
class BangumiLastWatchedTest {

    /** 造一份 user/status 的 result：progress 按原样塞进去，方便喂各种脏数据。 */
    private fun result(progress: String): JSONObject =
        JSONObject("""{"follow":1,"progress":${progress}}""")

    // ---------- parse：user/status 的 result → 上次观看的那一集 ----------

    @Test
    fun parse_有观看进度_返回剧集id与集号文案() {
        val record = BangumiLastWatched.parse(result("""{"last_ep_id":123,"last_ep_index":"5"}"""))

        assertEquals(123L, record?.epid)
        assertEquals("5", record?.index)
    }

    @Test
    fun parse_没有progress_当作没有记录() {
        assertNull(BangumiLastWatched.parse(JSONObject("""{"follow":1}""")))
        assertNull(BangumiLastWatched.parse(result("null")))
        assertNull(BangumiLastWatched.parse(null))
    }

    @Test
    fun parse_last_ep_id缺失或非正_当作没有记录() {
        assertNull(BangumiLastWatched.parse(result("""{"last_ep_index":"5"}""")))
        assertNull(BangumiLastWatched.parse(result("""{"last_ep_id":0}""")))
        assertNull(BangumiLastWatched.parse(result("""{"last_ep_id":-1}""")))
    }

    @Test
    fun parse_last_ep_index不是字符串_留空而不是把null摆到状态行() {
        // 集号文案只收字符串：接口给数字 / null 时宁可留空，由调用方退回那一集自己的标题
        assertEquals("", BangumiLastWatched.parse(result("""{"last_ep_id":7,"last_ep_index":5}"""))?.index)
        assertEquals("", BangumiLastWatched.parse(result("""{"last_ep_id":7,"last_ep_index":null}"""))?.index)
        assertEquals("", BangumiLastWatched.parse(result("""{"last_ep_id":7}"""))?.index)
    }

    // ---------- shouldApply：结果回来之后要不要动界面 ----------

    @Test
    fun shouldApply_调用方没传epid_用户没点过_那一集能定位_才动界面() {
        assertTrue(BangumiLastWatched.shouldApply(0L, userPicked = false, located = true))
    }

    @Test
    fun shouldApply_调用方已传epid_行为完全不变() {
        // 历史来路：定位早在进页时就做完了，后台回来的结果不该再插一脚
        assertFalse(BangumiLastWatched.shouldApply(500L, userPicked = false, located = true))
    }

    @Test
    fun shouldApply_用户已经手动点过集_保留用户的选择() {
        assertFalse(BangumiLastWatched.shouldApply(0L, userPicked = true, located = true))
    }

    @Test
    fun shouldApply_那一集找不到_静默保持默认() {
        assertFalse(BangumiLastWatched.shouldApply(0L, userPicked = false, located = false))
    }

    // ---------- indexLabel：状态行里「上次看到 第 N 话」的 N ----------

    @Test
    fun indexLabel_优先用那一集在列表里的标题() {
        assertEquals("第5话", BangumiLastWatched.indexLabel(" 第5话 ", "5"))
    }

    @Test
    fun indexLabel_标题为空_退回接口给的集号文案() {
        assertEquals("5", BangumiLastWatched.indexLabel("", " 5 "))
        assertEquals("5", BangumiLastWatched.indexLabel(null, "5"))
    }

    @Test
    fun indexLabel_两边都没有_留空() {
        assertEquals("", BangumiLastWatched.indexLabel("  ", null))
        assertEquals("", BangumiLastWatched.indexLabel(null, " "))
    }

    // ---------- isPlainIndex / statusStyle：状态行用哪种文案（用户拍板） ----------

    @Test
    fun isPlainIndex_只认ASCII数字() {
        assertTrue(BangumiLastWatched.isPlainIndex("5"))
        assertTrue(BangumiLastWatched.isPlainIndex("05"))
        assertTrue(BangumiLastWatched.isPlainIndex("0"))

        assertFalse(BangumiLastWatched.isPlainIndex(""))
        assertFalse(BangumiLastWatched.isPlainIndex("第5话"))
        assertFalse(BangumiLastWatched.isPlainIndex("第五话"))
        assertFalse(BangumiLastWatched.isPlainIndex("EP05"))
        assertFalse(BangumiLastWatched.isPlainIndex("PV"))
        assertFalse(BangumiLastWatched.isPlainIndex("5.5"))
        assertFalse(BangumiLastWatched.isPlainIndex("５")) // 全角数字不算
        assertFalse(BangumiLastWatched.isPlainIndex(" 5")) // 调用方传的是 trim 过的标签，这里不替它清洗
        assertFalse(BangumiLastWatched.isPlainIndex("-1"))
    }

    @Test
    fun statusStyle_三分支() {
        assertEquals(BangumiLastWatched.LastWatchedStyle.NONE, BangumiLastWatched.statusStyle(""))
        assertEquals(BangumiLastWatched.LastWatchedStyle.INDEX, BangumiLastWatched.statusStyle("5"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.INDEX, BangumiLastWatched.statusStyle("05"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("第5话"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("第五话"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("EP05"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("PV"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("5.5"))
        assertEquals(BangumiLastWatched.LastWatchedStyle.TITLED, BangumiLastWatched.statusStyle("５"))
    }

    @Test
    fun statusStyle_接在indexLabel后面_标题带字就不套第话() {
        // 标题是「第5话」时状态行应是「上次看到 第5话」，不是「上次看到 第 第5话 话」
        assertEquals(
            BangumiLastWatched.LastWatchedStyle.TITLED,
            BangumiLastWatched.statusStyle(BangumiLastWatched.indexLabel("第5话", "5"))
        )
        // 标题为空、退回接口的集号文案时才套「第…话」
        assertEquals(
            BangumiLastWatched.LastWatchedStyle.INDEX,
            BangumiLastWatched.statusStyle(BangumiLastWatched.indexLabel("", "5"))
        )
        // 两边都没有就不显示
        assertEquals(
            BangumiLastWatched.LastWatchedStyle.NONE,
            BangumiLastWatched.statusStyle(BangumiLastWatched.indexLabel(null, null))
        )
    }
}
