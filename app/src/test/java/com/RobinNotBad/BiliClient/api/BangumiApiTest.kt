package com.RobinNotBad.BiliClient.api

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 追番列表解析测试（26.10.04 批次 5 的 C16）。
 *
 * 解析结果直接决定"要不要弹追番更新通知"：字段取错会让更新永远检测不到（静默失效），
 * 或者把没开播的番当成更新（每次打开应用都弹）。只测纯解析，不发网络请求。
 */
class BangumiApiTest {
    @Test
    fun 追番明细按账号和类型分页不限制观看状态() {
        assertEquals("https://api.bilibili.com/x/space/bangumi/follow/list?type=1&pn=2&ps=15&vmid=42",
            BangumiApi.followingUrl(42L, 2, 15))
    }

    @Test(expected = JSONException::class)
    fun 有追番但首页为空时走加载失败重试() {
        BangumiApi.followingItems(JSONObject("""{"total":1,"list":[]}"""), 1)
    }

    @Test
    fun 真实空表和末页仍正常结束() {
        assertEquals(0, BangumiApi.followingItems(JSONObject("""{"total":0,"list":null}"""), 1).length())
        assertEquals(0, BangumiApi.followingItems(JSONObject("""{"total":1,"list":[]}"""), 2).length())
    }


    private fun item(
        mediaId: Long,
        title: String = "某番",
        newEpId: Long = 0,
        indexShow: String = ""
    ): String = buildString {
        append("""{"media_id":$mediaId,"title":"$title"""")
        if (newEpId > 0 || indexShow.isNotEmpty()) {
            append(""","new_ep":{"id":$newEpId,"index_show":"$indexShow"}""")
        }
        append("}")
    }

    private fun rootWith(vararg items: String): JSONObject =
        JSONObject("""{"code":0,"data":{"list":[${items.joinToString(",")}],"pn":1,"ps":30,"total":${items.size}}}""")

    @Test
    fun parseFollowingList_取出mediaId与最新集() {
        val list = BangumiApi.parseFollowingList(
            rootWith(
                item(12345L, "葬送的芙莉莲", 307774L, "更新至第13话"),
                item(67890L, "孤独摇滚", 290001L, "全12话")
            )
        )

        assertEquals(2, list.size)
        assertEquals(12345L, list[0].mediaId)
        assertEquals("葬送的芙莉莲", list[0].title)
        assertEquals(307774L, list[0].newEpId)
        assertEquals("更新至第13话", list[0].newEpIndexShow)
        assertEquals(67890L, list[1].mediaId)
        assertEquals(290001L, list[1].newEpId)
    }

    @Test
    fun parseFollowingList_没有new_ep时最新集为0() {
        val list = BangumiApi.parseFollowingList(rootWith(item(111L, "还没开播的番")))

        assertEquals(1, list.size)
        assertEquals(0L, list[0].newEpId)
        assertEquals("", list[0].newEpIndexShow)
    }

    @Test
    fun parseFollowingList_跳过没有media_id的项() {
        val list = BangumiApi.parseFollowingList(
            rootWith(item(0L, "脏数据"), item(222L, "正常番", 5L, "更新至第5话"))
        )

        assertEquals(1, list.size)
        assertEquals(222L, list[0].mediaId)
    }

    @Test
    fun parseFollowingList_缺list或data_返回空表() {
        assertEquals(0, BangumiApi.parseFollowingList(JSONObject("""{"code":0}""")).size)
        assertEquals(0, BangumiApi.parseFollowingList(JSONObject("""{"code":0,"data":{}}""")).size)
        assertEquals(
            0,
            BangumiApi.parseFollowingList(JSONObject("""{"code":0,"data":{"list":null}}""")).size
        )
    }

    @Test
    fun parseFollowingList_错误码_抛出可读异常() {
        var thrown: JSONException? = null
        try {
            BangumiApi.parseFollowingList(JSONObject("""{"code":53013,"message":"用户隐私设置未公开"}"""))
        } catch (e: JSONException) {
            thrown = e
        }

        assertTrue("错误码必须抛出 JSONException", thrown != null)
        assertEquals("用户隐私设置未公开", thrown!!.message)
    }

    @Test
    fun parseFollowingList_错误码但没有message_用错误码兜底() {
        var thrown: JSONException? = null
        try {
            BangumiApi.parseFollowingList(JSONObject("""{"code":-400}"""))
        } catch (e: JSONException) {
            thrown = e
        }

        assertTrue("错误码必须抛出 JSONException", thrown != null)
        assertEquals("错误码：-400", thrown!!.message)
    }

    // ---------- 追番状态（详情页追番按钮） ----------

    @Test
    fun parseFollowStatus_follow为1_已追番() {
        assertTrue(BangumiApi.parseFollowStatus(JSONObject("""{"code":0,"result":{"follow":1}}""")))
    }

    @Test
    fun parseFollowStatus_follow为0_未追番() {
        assertTrue(!BangumiApi.parseFollowStatus(JSONObject("""{"code":0,"result":{"follow":0}}""")))
    }

    @Test
    fun parseFollowStatus_缺result_视为未追番() {
        assertTrue(!BangumiApi.parseFollowStatus(JSONObject("""{"code":0}""")))
        assertTrue(!BangumiApi.parseFollowStatus(JSONObject("""{"code":0,"result":null}""")))
    }

    @Test
    fun parseFollowStatus_错误码_视为未追番() {
        // -101 未登录：显示"追番"比误显示"已追番"安全（点一下会被告知未登录）
        assertTrue(!BangumiApi.parseFollowStatus(JSONObject("""{"code":-101,"message":"账号未登录"}""")))
    }

    // ---------- 季详情解析（详情页页内切季） ----------

    private fun episodeJson(id: Long, title: String = "第1话", longTitle: String = "启程"): String =
        """{"id":$id,"aid":${id + 100},"cid":${id + 200},"cover":"http://x/$id.jpg","badge":"","title":"$title","long_title":"$longTitle"}"""

    @Test
    fun parseSeasonDetail_正片补齐为第一个分区_附加分区排其后() {
        val meta = BangumiApi.parseSeasonDetail(
            JSONObject(
                """{"type":1,"new_ep":{"desc":"已完结，全2话"},""" +
                        """"episodes":[${episodeJson(1)},${episodeJson(2)}],""" +
                        """"section":[{"id":9,"title":"预告花絮","type":1,"episodes":[${episodeJson(3, "PV", "正式预告")}]}]}"""
            )
        )

        assertEquals(1, meta.seasonType)
        assertEquals("已完结，全2话", meta.statusDesc)
        assertEquals(2, meta.sectionList.size)
        // 正片（episodes 平铺数组）必须补成第一个分区，否则切季后的默认选中集无从谈起
        assertEquals("正片", meta.sectionList[0].title)
        assertEquals(2, meta.sectionList[0].episodeList.size)
        assertEquals(1L, meta.sectionList[0].episodeList[0].id)
        assertEquals("预告花絮", meta.sectionList[1].title)
        assertEquals("正式预告", meta.sectionList[1].episodeList[0].title_long)
    }

    @Test
    fun parseSeasonDetail_没有正片集_不补空的正片分区() {
        // 空分区会让切季判断"该季暂无内容"失效，所以正片为空时宁可不补
        val meta = BangumiApi.parseSeasonDetail(
            JSONObject("""{"type":4,"section":[{"id":9,"title":"预告花絮","type":1,"episodes":[${episodeJson(3)}]}]}""")
        )

        assertEquals(1, meta.sectionList.size)
        assertEquals("预告花絮", meta.sectionList[0].title)
        assertEquals(4, meta.seasonType)
        assertEquals("", meta.statusDesc)
    }

    @Test
    fun parseSeasonDetail_空数据_得到空季数据而不是崩溃() {
        val meta = BangumiApi.parseSeasonDetail(JSONObject("{}"))

        assertEquals(0, meta.sectionList.size)
        assertEquals(0, meta.seasonType)
        assertEquals("", meta.statusDesc)
    }

    @Test
    fun parseSeasonDetail_缺longTitle与badge_仍能解析整季() {
        // 线上反馈：番剧缓存页整季报「No value for long_title」而加载失败。
        // 这两个字段只用于展示，缺失时应留空，不能让整季（乃至同季其他正常集）一起解析失败。
        val meta = BangumiApi.parseSeasonDetail(
            JSONObject(
                """{"type":1,"episodes":[""" +
                        // 缺 long_title，badge 正常
                        """{"id":1,"aid":101,"cid":201,"cover":"http://x/1.jpg","title":"第1话","badge":""},""" +
                        // badge 与 long_title 都正常
                        """{"id":2,"aid":102,"cid":202,"cover":"http://x/2.jpg","title":"第2话","badge":"会员","long_title":"再启程"},""" +
                        // 缺 badge，long_title 正常
                        """{"id":3,"aid":103,"cid":203,"cover":"http://x/3.jpg","title":"第3话","long_title":"终点"}]}"""
            )
        )

        assertEquals(1, meta.sectionList.size)
        val episodes = meta.sectionList[0].episodeList
        assertEquals(3, episodes.size)
        assertEquals("第1话", episodes[0].title)
        assertEquals("", episodes[0].title_long)
        assertEquals("", episodes[0].badge)
        assertEquals("会员", episodes[1].badge)
        assertEquals("再启程", episodes[1].title_long)
        assertEquals("", episodes[2].badge)
        assertEquals("终点", episodes[2].title_long)
    }

    // ---------- 按 epid 反查剧集（历史卡片一键续播） ----------

    @Test
    fun parseEpisodeResult_正片命中_带回aid_cid与所属季() {
        val result = BangumiApi.parseEpisodeResult(
            JSONObject(
                """{"season_id":555,"type":1,"episodes":[${episodeJson(1)},${episodeJson(2, "第2话", "再启程")}]}"""
            ),
            2L
        )

        assertEquals(2L, result.episode.id)
        assertEquals(102L, result.episode.aid)
        assertEquals(202L, result.episode.cid)
        assertEquals("再启程", result.episode.title_long)
        // 季 id 与季类型缺一个，播放进度就记不成番剧记录，必须一起带出来
        assertEquals(555L, result.seasonId)
        assertEquals(1, result.seasonType)
    }

    @Test
    fun parseEpisodeResult_正片里没有_到附加分区里找() {
        val result = BangumiApi.parseEpisodeResult(
            JSONObject(
                """{"season_id":555,"type":4,"episodes":[${episodeJson(1)}],""" +
                        """"section":[{"id":9,"title":"预告花絮","type":1,"episodes":[${episodeJson(3, "PV", "正式预告")}]}]}"""
            ),
            3L
        )

        assertEquals(3L, result.episode.id)
        assertEquals("PV", result.episode.title)
        assertEquals(4, result.seasonType)
    }

    @Test(expected = JSONException::class)
    fun parseEpisodeResult_找不到该集_抛异常而不返回空数据() {
        // 只有回退到详情页这一条退路，静默返回 null 会把空播放数据交给播放器
        BangumiApi.parseEpisodeResult(
            JSONObject("""{"season_id":555,"type":1,"episodes":[${episodeJson(1)}]}"""),
            999L
        )
    }

    // ---------- 上次观看的那一集（反馈 #516） ----------

    @Test
    fun parseUserStatus_正常返回result() {
        val result = BangumiApi.parseUserStatus(
            JSONObject("""{"code":0,"result":{"follow":1,"progress":{"last_ep_id":123,"last_ep_index":"5"}}}""")
        )

        assertEquals(1, result?.optInt("follow", 0))
        assertEquals(123L, result?.optJSONObject("progress")?.optLong("last_ep_id", 0L))
    }

    @Test
    fun parseUserStatus_错误码或没有result_返回null() {
        assertNull(BangumiApi.parseUserStatus(null))
        assertNull(BangumiApi.parseUserStatus(JSONObject("""{"code":-101,"message":"账号未登录"}""")))
        assertNull(BangumiApi.parseUserStatus(JSONObject("""{"code":0}""")))
        assertNull(BangumiApi.parseUserStatus(JSONObject("""{"code":0,"result":null}""")))
    }

    @Test
    fun parseFollowStatus_响应里带观看进度_追番状态不受影响() {
        // 追番按钮与自动定位共用同一趟响应：多解析一个 progress 不能把按钮的状态判错
        assertTrue(
            BangumiApi.parseFollowStatus(
                JSONObject("""{"code":0,"result":{"follow":1,"progress":{"last_ep_id":123}}}""")
            )
        )
        assertTrue(
            !BangumiApi.parseFollowStatus(
                JSONObject("""{"code":0,"result":{"follow":0,"progress":{"last_ep_id":123}}}""")
            )
        )
    }

    // ---------- 追番列表的「已看 N 集」（反馈 #516） ----------

    @Test
    fun parseWatchedCount_纯数字_返回集数() {
        assertEquals(12, BangumiApi.parseWatchedCount("12"))
        assertEquals(12, BangumiApi.parseWatchedCount(" 12 "))
        assertEquals(1, BangumiApi.parseWatchedCount("1"))
    }

    @Test
    fun parseWatchedCount_空串或非数字_不显示这一行() {
        assertEquals(0, BangumiApi.parseWatchedCount(""))
        assertEquals(0, BangumiApi.parseWatchedCount("   "))
        assertEquals(0, BangumiApi.parseWatchedCount(null))
        assertEquals(0, BangumiApi.parseWatchedCount("已看至第12话"))
        assertEquals(0, BangumiApi.parseWatchedCount("-3"))
        assertEquals(0, BangumiApi.parseWatchedCount("3.5"))
    }

    @Test
    fun parseWatchedCount_超出int范围的数字_当作没有() {
        // 一串这么长的数字不可能是集数；Integer.parseInt 会抛 NumberFormatException，不能让它冒到界面上
        assertEquals(0, BangumiApi.parseWatchedCount("99999999999"))
    }

    @Test
    fun parseEpisodeResult_带回番剧mediaId_退出播放器后据此进详情页() {
        val result = BangumiApi.parseEpisodeResult(
            JSONObject(
                """{"media_id":777,"season_id":555,"type":1,"episodes":[${episodeJson(1)},${episodeJson(2)}]}"""
            ),
            2L
        )

        assertEquals(777L, result.mediaId)
    }

    @Test
    fun parseEpisodeResult_接口没给mediaId_为0而不是崩溃() {
        val result = BangumiApi.parseEpisodeResult(
            JSONObject("""{"season_id":555,"type":1,"episodes":[${episodeJson(1)}]}"""),
            1L
        )

        assertEquals(0L, result.mediaId)
    }
}
