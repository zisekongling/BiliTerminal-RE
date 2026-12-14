package com.RobinNotBad.BiliClient.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 多P 投稿「按 aid+cid 取观看记录进度」的纯解析测试（反馈 #517）。
 *
 * 这道闸门决定"换 P 播放时会不会从别的 P 的位置续播"：
 * [HistoryApi.parseHistoryProgressMs] 只按 oid（+可选 epid）匹配、不看 history.cid，
 * 同一 aid 的记录会命中"上一次看的那个 P"，所以多P 必须用按 cid 校验的变体。
 * 只测纯解析，不发网络请求。
 *
 * 另：服务端用 progress<0 标记"已看完"，本解析会返回 [HistoryApi.PROGRESS_FINISHED] 哨兵
 * （与"没有进度"的 0 区分开），这几条也在下面覆盖。
 */
class HistoryApiProgressByCidTest {

    /** 造一条观看记录：history.oid 是稿件 aid，history.cid 是分P cid，progress 单位秒。 */
    private fun record(aid: Long, cid: Long, progress: Int): JSONObject = JSONObject(
        """{"history":{"oid":$aid,"cid":$cid},"progress":$progress}"""
    )

    private fun list(vararg items: JSONObject): JSONArray = JSONArray().apply {
        items.forEach { put(it) }
    }

    @Test
    fun parseHistoryProgressMsByCid_命中同一分P_返回毫秒进度() {
        val ms = HistoryApi.parseHistoryProgressMsByCid(
            list(record(1001L, 2001L, 123), record(1001L, 2002L, 45)), 1001L, 2002L
        )
        assertEquals(45000L, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_oid命中但cid不符_丢弃不串P() {
        //同一个 aid 下别的分P：必须丢弃，否则点开 P3 却从 P2 的位置续播
        val ms = HistoryApi.parseHistoryProgressMsByCid(list(record(1001L, 2001L, 300)), 1001L, 2003L)
        assertEquals(0L, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_cid命中但oid不符_丢弃() {
        val ms = HistoryApi.parseHistoryProgressMsByCid(list(record(1001L, 2001L, 300)), 2002L, 2001L)
        assertEquals(0L, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_请求cid传0_直接返回0() {
        //宁可从头播，也不猜是哪一P
        assertEquals(0L, HistoryApi.parseHistoryProgressMsByCid(list(record(1001L, 2001L, 300)), 1001L, 0L))
    }

    @Test
    fun parseHistoryProgressMsByCid_记录里没有cid字段_按不属于这一P丢弃() {
        val noCid = JSONObject("""{"history":{"oid":1001},"progress":300}""")
        assertEquals(0L, HistoryApi.parseHistoryProgressMsByCid(list(noCid), 1001L, 2001L))
    }

    @Test
    fun parseHistoryProgressMsByCid_progress为0_没有可续播位置() {
        assertEquals(0L, HistoryApi.parseHistoryProgressMsByCid(list(record(1001L, 2001L, 0)), 1001L, 2001L))
    }

    @Test
    fun parseHistoryProgressMsByCid_progress为负1_返回已看完哨兵() {
        //服务端用 progress=-1 标记"这一P 已经看完"（bilibili-API/docs/historytoview/history.md），
        //它不是"没有进度"：调用方要据此从头播并清掉本地旧位置，而不是拿本地位置续播
        assertEquals(
            HistoryApi.PROGRESS_FINISHED,
            HistoryApi.parseHistoryProgressMsByCid(list(record(1001L, 2001L, -1)), 1001L, 2001L)
        )
        assertEquals(-1L, HistoryApi.PROGRESS_FINISHED)
    }

    @Test
    fun parseHistoryProgressMsByCid_第一条命中就是已看完_不再往后取更早的进度() {
        val ms = HistoryApi.parseHistoryProgressMsByCid(
            list(record(1001L, 2001L, -1), record(1001L, 2001L, 300)), 1001L, 2001L
        )
        assertEquals(HistoryApi.PROGRESS_FINISHED, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_第一条命中progress为0_后面同cid是已看完_返回已看完() {
        //progress 为 0 按现状继续往后找；更早的那条说"已看完"就以它为准
        val ms = HistoryApi.parseHistoryProgressMsByCid(
            list(record(1001L, 2001L, 0), record(1001L, 2001L, -1)), 1001L, 2001L
        )
        assertEquals(HistoryApi.PROGRESS_FINISHED, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_跳过不匹配的记录_取第一条命中的() {
        val ms = HistoryApi.parseHistoryProgressMsByCid(
            list(record(1001L, 2001L, 300), record(1001L, 2002L, 42), record(1001L, 2002L, 99)),
            1001L, 2002L
        )
        assertEquals(42000L, ms)
    }

    @Test
    fun parseHistoryProgressMsByCid_缺history节点的脏数据_跳过而不是崩溃() {
        val dirty = JSONArray().apply {
            put(JSONObject("""{"progress":300}"""))
            put(record(1001L, 2001L, 42))
        }
        assertEquals(42000L, HistoryApi.parseHistoryProgressMsByCid(dirty, 1001L, 2001L))
    }

    @Test
    fun parseHistoryProgressMsByCid_列表为null或为空_返回0() {
        assertEquals(0L, HistoryApi.parseHistoryProgressMsByCid(null, 1001L, 2001L))
        assertEquals(0L, HistoryApi.parseHistoryProgressMsByCid(JSONArray(), 1001L, 2001L))
    }

    @Test
    fun 旧签名行为不变_epid传0时仍只按aid匹配() {
        //番剧那条链路在用：只按 oid 匹配、不看 cid，多P 这边不能顺手把它改严
        val ms = HistoryApi.parseHistoryProgressMs(list(record(1001L, 2001L, 30)), 1001L, 0L)
        assertEquals(30000L, ms)
    }
}
