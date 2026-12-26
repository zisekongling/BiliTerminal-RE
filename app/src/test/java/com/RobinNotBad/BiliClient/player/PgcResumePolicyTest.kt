package com.RobinNotBad.BiliClient.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 番剧续播位置判据的单测。
 *
 * 这些判据决定「进播放器从哪一秒开始播」。写错的代价是用户每次进番剧都从头看，
 * 或者被甩到片尾——两者都只能靠真机慢慢复现，所以这里把口径钉死在纯逻辑上：
 *
 * 1. 服务端 v2 的 `current_watch_progress` 是本集真值，优先采用；
 * 2. 季级 `last_time` 只有在 `last_ep_id` 就是本集时才算本集位置；
 * 3. 超过总时长一律丢弃，不做「毫秒/秒」乱猜；
 * 4. 服务端读不到时才用本地记录兜底，本地记着「已看完」时从头播。
 */
class PgcResumePolicyTest {
    @Test fun switchingEpisodeUsesOnlyItsOwnLocalProgress() {
        val server = PgcResumePolicy.select(0, 101, 480000, 102, 900000)
        assertEquals(0L, PgcResumePolicy.resolve(server.ms, 0, false, 0, 900000))
        assertEquals(42000L, PgcResumePolicy.resolve(server.ms, 42000, false, 0, 900000))
        assertEquals(0L, PgcResumePolicy.resolve(server.ms, 0, true, 42000, 900000))
    }


    private fun v2Body(current: Long, lastEpid: Long, lastTime: Long): JSONObject = JSONObject()
        .put(
            "result",
            JSONObject()
                .put("video_info", JSONObject().put("timelength", 1_440_000))
                .put(
                    "play_view_business_info",
                    JSONObject().put(
                        "user_status",
                        JSONObject().put(
                            "watch_progress",
                            JSONObject()
                                .put("current_watch_progress", current)
                                .put("last_ep_id", lastEpid)
                                .put("last_time", lastTime)
                        )
                    )
                )
        )

    @Test
    fun `v2响应能取到本集进度三元组`() {
        val wp = PgcResumePolicy.extractWatchProgress(v2Body(125_000, 9001, 125_000))
        assertNotNull(wp)
        assertEquals(125_000L, wp!!.currentMs)
        assertEquals(9001L, wp.lastEpid)
        assertEquals(125_000L, wp.lastTimeMs)
    }

    @Test
    fun `v1响应没有进度字段时返回null`() {
        val v1 = JSONObject().put("result", JSONObject().put("timelength", 1_440_000))
        assertNull(PgcResumePolicy.extractWatchProgress(v1))
        assertNull(PgcResumePolicy.extractWatchProgress(null))
    }

    @Test
    fun `三个字段全为0视为没有记录`() {
        assertNull(PgcResumePolicy.extractWatchProgress(v2Body(0, 0, 0)))
    }

    @Test
    fun `字段换位置也能按key找到`() {
        // v2 与 v1 的字段位置历史上变过：路径取不到时要能按 key 兜底
        val body = JSONObject().put(
            "result",
            JSONObject().put(
                "video_info",
                JSONObject().put(
                    "watch_progress",
                    JSONObject().put("current_watch_progress", 66_000)
                )
            )
        )
        val wp = PgcResumePolicy.extractWatchProgress(body)
        assertNotNull(wp)
        assertEquals(66_000L, wp!!.currentMs)
    }

    @Test
    fun `本集进度优先于季级last_time`() {
        val choice = PgcResumePolicy.select(
            currentMs = 300_000,
            lastEpid = 9002,
            lastTimeMs = 999_000,
            episodeEpid = 9001,
            durationMs = 1_440_000,
        )
        assertEquals(300_000L, choice.ms)
        assertFalse(choice.overDurationDiscarded)
    }

    @Test
    fun `本集没有集级进度时用同响应的last_time`() {
        val choice = PgcResumePolicy.select(
            currentMs = 0,
            lastEpid = 9001,
            lastTimeMs = 480_000,
            episodeEpid = 9001,
            durationMs = 1_440_000,
        )
        assertEquals(480_000L, choice.ms)
        assertEquals("季级(同响应 last_time)", choice.source)
    }

    @Test
    fun `last_time属于别的集时绝不能套过来`() {
        // 服务端每季只留一条「最近观看」，别的集的 last_time 与本集无关
        val choice = PgcResumePolicy.select(
            currentMs = 0,
            lastEpid = 9002,
            lastTimeMs = 480_000,
            episodeEpid = 9001,
            durationMs = 1_440_000,
        )
        assertEquals(0L, choice.ms)
        assertNull(choice.source)
    }

    @Test
    fun `进度超过总时长按脏数据丢弃`() {
        val choice = PgcResumePolicy.select(
            currentMs = 9_999_999,
            lastEpid = 9001,
            lastTimeMs = 0,
            episodeEpid = 9001,
            durationMs = 1_440_000,
        )
        assertEquals(0L, choice.ms)
        assertTrue(choice.overDurationDiscarded)
    }

    @Test
    fun `服务端确认本集无记录才跳过观看记录扫描`() {
        assertTrue(PgcResumePolicy.serverConfirmsNoRecord(0, 9001, 9001))
        // 最近观看是别的集：不能当成「本集无记录」，仍要走兜底扫描
        assertFalse(PgcResumePolicy.serverConfirmsNoRecord(0, 9002, 9001))
        // 本集有进度：更不该扫
        assertFalse(PgcResumePolicy.serverConfirmsNoRecord(120_000, 9001, 9001))
        // 不是番剧（没有 epid）：语义不成立
        assertFalse(PgcResumePolicy.serverConfirmsNoRecord(0, 0, 0))
    }

    @Test
    fun `毫秒值正常时不换算`() {
        assertEquals(125_000L, PgcResumePolicy.normalize(125_000, 1_440_000))
    }

    @Test
    fun `越界一律丢弃不做按秒兜底`() {
        // 落在时长内：原样返回（125 秒 = 125000ms，时长 24 分钟）
        assertEquals(125_000L, PgcResumePolicy.normalize(125_000, 1_440_000))
        // 刚好等于时长：仍算合法位置
        assertEquals(1_440_000L, PgcResumePolicy.normalize(1_440_000, 1_440_000))
        // 超出一毫秒就丢弃
        assertEquals(0L, PgcResumePolicy.normalize(1_440_001, 1_440_000))
        // 曾经按秒换算过的小值：现在只当毫秒，原样保留（不做单位猜测）
        assertEquals(1_250L, PgcResumePolicy.normalize(1_250, 1_440_000))
        // 超过 24 小时上限一律丢弃
        assertEquals(0L, PgcResumePolicy.normalize(PgcResumePolicy.MAX_PROGRESS_MS + 1, 0))
        // 0 / 负数视为没有
        assertEquals(0L, PgcResumePolicy.normalize(0, 1_440_000))
        assertEquals(0L, PgcResumePolicy.normalize(-5, 1_440_000))
    }

    @Test
    fun `服务端为准本地兜底`() {
        // 服务端有值：用服务端的
        assertEquals(
            300_000L,
            PgcResumePolicy.resolve(300_000, 120_000, false, 60_000, 1_440_000)
        )
        // 服务端读不到：用本地按集记录
        assertEquals(
            120_000L,
            PgcResumePolicy.resolve(0, 120_000, false, 60_000, 1_440_000)
        )
        // 服务端与本地都没有：沿用调用方（历史列表带来的进度）
        assertEquals(
            60_000L,
            PgcResumePolicy.resolve(0, 0, false, 60_000, 1_440_000)
        )
    }

    @Test
    fun `本地记着已看完时从头播`() {
        // 已看完不能从末尾续播：本地记录被传成 0 + completed=true
        assertEquals(0L, PgcResumePolicy.resolve(0, 0, true, 60_000, 1_440_000))
        // 但服务端明确给了新的本集进度时仍以服务端为准（用户可能又看了一遍）
        assertEquals(
            30_000L,
            PgcResumePolicy.resolve(30_000, 0, true, 0, 1_440_000)
        )
    }

    @Test
    fun `服务端值越界时回落本地`() {
        assertEquals(
            120_000L,
            PgcResumePolicy.resolve(9_999_999, 120_000, false, 0, 1_440_000)
        )
    }

    @Test
    fun `进度必须属于本次请求的这一集`() {
        // 两侧都有值且相等：属于本集，可采纳
        assertTrue(PgcResumePolicy.cidMatches(2_140_001, 2_140_001))
        // 切集后上游回了隔壁那集的进度：丢弃
        assertFalse(PgcResumePolicy.cidMatches(2_140_002, 2_140_001))
        // 响应没带 episode_info.cid：不校验，交给时长越界兜底
        assertTrue(PgcResumePolicy.cidMatches(0, 2_140_001))
        // 调用方没有 cid（非番剧 / 分P）：同样不校验
        assertTrue(PgcResumePolicy.cidMatches(2_140_001, 0))
    }
}
