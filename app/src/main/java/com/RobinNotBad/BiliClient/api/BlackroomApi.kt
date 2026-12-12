package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.BlockedUser
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 社区小黑屋（封禁公示）接口。
 *
 * 两个端点都来自 bilibili-API 公开快照 `docs/blackroom/banlist.md`：
 * - `GET x/credit/blocked/list`：公示列表，**每页最多 10 项**，匿名可调；
 * - `GET x/credit/blocked/info`：单条公示详情（裁决正文只有这里才有）。
 *
 * 与关注 / 黑名单那套不同，这两个接口**不要求登录**，也不带 wbi 签名（路径里没有 `wbi/`），
 * 直接走 [NetWorkUtil.getJson] 即可。
 *
 * 解析与请求分开：[parseList] / [parseOne] 是纯函数，JVM 单测可以直接喂 JSON。
 */
object BlackroomApi {

    /** 服务端每页最多给 10 项（快照明写），传更大也不会多给。 */
    const val PAGE_SIZE = 10

    /**
     * 拉一页封禁公示。
     *
     * 快照没有给 `has_more` 之类的翻页字段，所以「这一页不满 [PAGE_SIZE]」或「一条都没解析出来」
     * 就判到底——与 `FollowApi.getBlackList` 同一套口径。
     *
     * @return 0 还有下一页；1 已经到底
     */
    fun getBlockedList(page: Int, out: MutableList<BlockedUser>): Int {
        val callback = NetWorkUtil.getJson(
            "https://api.bilibili.com/x/credit/blocked/list?otype=0&pn=$page"
        )
        checkCode(callback)
        val data = callback.optJSONArray("data")
        val added = parseList(data, out)
        return if (added == 0 || data == null || data.length() < PAGE_SIZE) 1 else 0
    }

    /**
     * 拉一条公示详情。
     *
     * @return 解析后的记录；接口返回 `data: null` 时返回 null（`code != 0` 走异常）
     */
    fun getBlockedDetail(id: Long): BlockedUser? {
        val callback = NetWorkUtil.getJson("https://api.bilibili.com/x/credit/blocked/info?id=$id")
        checkCode(callback)
        return parseOne(callback.optJSONObject("data"))
    }

    /**
     * 纯解析：把 `data` 数组解析进 [out]，返回实际加入的条数。
     *
     * `id <= 0` 的条目直接跳过——它是详情页的唯一入口，没有 id 的条目点了也进不去，
     * 塞进列表只会变成一行死数据。
     */
    fun parseList(array: JSONArray?, out: MutableList<BlockedUser>): Int {
        if (array == null) return 0
        var added = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val user = parseOne(obj) ?: continue
            out.add(user)
            added++
        }
        return added
    }

    /** 纯解析：单个公示对象 → [BlockedUser]；`id` 缺失或非正时返回 null。 */
    fun parseOne(obj: JSONObject?): BlockedUser? {
        if (obj == null) return null
        val id = obj.optLong("id", 0)
        if (id <= 0) return null
        return BlockedUser(
            id = id,
            uid = obj.optLong("uid", 0),
            name = obj.optString("uname", ""),
            face = obj.optString("face", ""),
            originTitle = obj.optString("originTitle", ""),
            originUrl = obj.optString("originUrl", ""),
            originType = obj.optInt("originType", 0),
            originTypeName = obj.optString("originTypeName", ""),
            originContent = obj.optString("originContentModify", ""),
            punishTitle = obj.optString("punishTitle", ""),
            // 时间戳是秒，展示层自己 ×1000（见 TimeUtil 的注释）
            punishTime = obj.optLong("punishTime", 0),
            punishType = obj.optInt("punishType", 0),
            punishTypeName = obj.optString("punishTypeName", ""),
            blockedDays = obj.optInt("blockedDays", 0),
            blockedForever = obj.optInt("blockedForever", 0) == 1,
            reasonTypeName = obj.optString("reasonTypeName", ""),
            ctime = obj.optLong("ctime", 0),
            commentSum = obj.optInt("commentSum", 0)
        )
    }

    private fun checkCode(callback: JSONObject) {
        val code = callback.optInt("code", -1)
        if (code != 0) {
            throw JSONException(code.toString() + "：" + callback.optString("message", "未知API错误"))
        }
    }
}
