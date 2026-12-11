package com.RobinNotBad.BiliClient.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「关注」页过滤规则的 JVM 单测（反馈 #513）。
 *
 * 只测纯函数 [FollowFeedPolicy]：不碰网络、不读 Android 资源。
 * 字段位置见 `bilibili-API/docs/dynamic/all.md`：`items[].type`、
 * `items[].modules.module_dynamic.major.archive`。
 */
class FollowFeedPolicyTest {

    /** 一条正常的关注视频动态；[type] 传 null 表示类型字段显式为 null。 */
    private fun itemOf(
        type: String? = FollowFeedPolicy.TYPE_AV,
        archive: JSONObject? = archive()
    ): JSONObject {
        val major = JSONObject()
        if (archive != null) major.put("archive", archive)
        return JSONObject()
            .put("type", type ?: JSONObject.NULL)
            .put("modules", JSONObject().put("module_dynamic", JSONObject().put("major", major)))
    }

    /** 稿件对象；[bvid] / [title] 传 null 表示字段缺失。 */
    private fun archive(bvid: String? = "BV1xx411c7mD", title: String? = "测试稿件"): JSONObject {
        val json = JSONObject()
        if (bvid != null) json.put("bvid", bvid)
        if (title != null) json.put("title", title)
        return json
    }

    @Test
    fun isFollowVideo_directSubmission_isFollowVideo() {
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf()))
    }

    @Test
    fun isFollowVideo_otherDynamicTypes_areRejected() {
        val types = listOf(
            "DYNAMIC_TYPE_FORWARD",    // 转发
            "DYNAMIC_TYPE_ARTICLE",    // 专栏
            "DYNAMIC_TYPE_PGC",        // 追番
            "DYNAMIC_TYPE_UGC_SEASON", // 合集
            "DYNAMIC_TYPE_DRAW",       // 图文
            "DYNAMIC_TYPE_WORD",       // 纯文字
            "DYNAMIC_TYPE_LIVE_RCMD"   // 直播推荐
        )
        for (type in types) {
            assertFalse("类型 $type 不该算关注视频", FollowFeedPolicy.isFollowVideo(itemOf(type = type)))
        }
        // 类型显式 null / 空串
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(type = null)))
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(type = "")))
        // 类型字段整个缺失
        val noType = JSONObject()
            .put("modules", JSONObject().put("module_dynamic", JSONObject().put("major", JSONObject().put("archive", archive()))))
        assertFalse(FollowFeedPolicy.isFollowVideo(noType))
    }

    @Test
    fun isFollowVideo_missingBvidOrTitle_isRejected() {
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive(bvid = null))))
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive(title = null))))
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive(bvid = ""))))
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive(title = ""))))
        // 字段在、值是显式 null：Android 的 org.json 会把 optString 读成字符串 "null"，
        // 所以实现里先判 isNull；这里确认两种形态都判否
        val nullBvid = JSONObject().put("bvid", JSONObject.NULL).put("title", "测试稿件")
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = nullBvid)))
        val nullTitle = JSONObject().put("bvid", "BV1xx411c7mD").put("title", JSONObject.NULL)
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = nullTitle)))
    }

    @Test
    fun isFollowVideo_adMarked_isRejected() {
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("is_ad", true))))
        assertFalse(
            FollowFeedPolicy.isFollowVideo(
                itemOf(archive = archive().put("ad_info", JSONObject().put("id", 1)))
            )
        )
        assertFalse(
            FollowFeedPolicy.isFollowVideo(
                itemOf(archive = archive().put("business_info", JSONObject().put("id", 1)))
            )
        )
        // 字符串 / 数组形态的广告标记同样算广告
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("business_info", "推广"))))
        assertFalse(
            FollowFeedPolicy.isFollowVideo(
                itemOf(archive = archive().put("ad_info", JSONArray().put("x")))
            )
        )
    }

    @Test
    fun isFollowVideo_withoutAdMarker_isFollowVideo() {
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("is_ad", false))))
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("ad_info", JSONObject.NULL))))
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("ad_info", JSONObject()))))
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("business_info", ""))))
        assertTrue(FollowFeedPolicy.isFollowVideo(itemOf(archive = archive().put("business_info", 0))))
    }

    @Test
    fun isFollowVideo_brokenStructure_isRejected() {
        assertFalse(FollowFeedPolicy.isFollowVideo(null))
        assertFalse(FollowFeedPolicy.isFollowVideo(JSONObject()))
        assertFalse(FollowFeedPolicy.isFollowVideo(JSONObject().put("type", FollowFeedPolicy.TYPE_AV)))
        // major 里没有 archive
        assertFalse(FollowFeedPolicy.isFollowVideo(itemOf(archive = null)))
        // modules / module_dynamic / major 逐层缺失
        assertFalse(
            FollowFeedPolicy.isFollowVideo(
                JSONObject().put("type", FollowFeedPolicy.TYPE_AV).put("modules", JSONObject())
            )
        )
        assertFalse(
            FollowFeedPolicy.isFollowVideo(
                JSONObject().put("type", FollowFeedPolicy.TYPE_AV)
                    .put("modules", JSONObject().put("module_dynamic", JSONObject()))
            )
        )
        // archive 显式为 null
        val nullArchive = JSONObject().put("type", FollowFeedPolicy.TYPE_AV)
            .put(
                "modules",
                JSONObject().put(
                    "module_dynamic",
                    JSONObject().put("major", JSONObject().put("archive", JSONObject.NULL))
                )
            )
        assertFalse(FollowFeedPolicy.isFollowVideo(nullArchive))
    }

    @Test
    fun archiveOf_returnsArchiveOrNull() {
        val archive = archive()
        assertEquals(archive.toString(), FollowFeedPolicy.archiveOf(itemOf(archive = archive))?.toString())
        assertNull(FollowFeedPolicy.archiveOf(null))
        assertNull(FollowFeedPolicy.archiveOf(JSONObject()))
        assertNull(FollowFeedPolicy.archiveOf(itemOf(archive = null)))
    }

    @Test
    fun hasMore_onlyWhenCursorMovesForward() {
        // 接口说还有、游标往前走了 → 还有下一页（首页的 currentOffset 是 null）
        assertTrue(FollowFeedPolicy.hasMore(true, "100", "50"))
        assertTrue(FollowFeedPolicy.hasMore(true, "100", null))
        // 游标没变：继续请求只会反复刷同一页，必须停
        assertFalse(FollowFeedPolicy.hasMore(true, "100", "100"))
        // 没给游标
        assertFalse(FollowFeedPolicy.hasMore(true, "", "50"))
        assertFalse(FollowFeedPolicy.hasMore(true, null, null))
        // 接口说没有下一页
        assertFalse(FollowFeedPolicy.hasMore(false, "100", "50"))
    }
}
