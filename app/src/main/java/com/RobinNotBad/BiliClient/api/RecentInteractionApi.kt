package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.StringUtil
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 仅使用仓内公开文档 bilibili-API/docs/user/space.md 的 Web 最近列表，不支持翻页。 */
internal object RecentInteractionApi {
    enum class Kind(val key: String, val path: String) {
        LIKES("recent_likes", "like"), COINS("recent_coins", "coin")
    }

    // 普通类，不为 Cookie 生成 toString；不写入 Bundle、磁盘或日志。
    class Session internal constructor(val mid: Long, internal val cookies: String)

    fun currentSession(): Session? {
        val cookies = NetWorkUtil.getCachedCookies()
        val mid = SharedPreferencesUtil.getLong(SharedPreferencesUtil.mid, 0L)
        val cookieMid = NetWorkUtil.getInfoFromCookie("DedeUserID", cookies).toLongOrNull()
        val loggedIn = NetWorkUtil.getInfoFromCookie("SESSDATA", cookies).isNotBlank()
        return if (ownsSession(mid, cookieMid, loggedIn)) Session(mid, cookies) else null
    }

    internal fun ownsSession(mid: Long, cookieMid: Long?, loggedIn: Boolean): Boolean =
        loggedIn && mid > 0 && mid == cookieMid

    fun load(kind: Kind, session: Session): List<VideoCard> {
        // URL 和 Cookie 属于同一份快照；不允许通过 Intent 指定其他 UID，不重试为游客。
        val url = "https://api.bilibili.com/x/space/${kind.path}/video?vmid=${session.mid}"
        return parse(NetWorkUtil.getJsonWithCookies(url, session.cookies))
    }

    internal fun parse(json: JSONObject): List<VideoCard> {
        val code = json.getInt("code")
        if (code != 0) throw BiliApiException(code, "")
        // 点赞的文档示例为 data.list，投币为 data 数组。
        val data = json.opt("data")
        val rows = when (data) {
            is JSONArray -> data
            is JSONObject -> data.getJSONArray("list")
            else -> throw JSONException("缺少视频列表")
        }
        val cards = ArrayList<VideoCard>()
        val seen = HashSet<Long>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val aid = row.optLong("aid")
            val title = row.optString("title")
            if (aid <= 0 || title.isBlank() || !seen.add(aid)) continue
            val owner = row.optJSONObject("owner")
            val views = row.optJSONObject("stat")?.optLong("view", -1L) ?: -1L
            cards += VideoCard(title, owner?.optString("name").orEmpty(),
                if (views >= 0) StringUtil.toWan(views) else "", row.optString("pic"),
                aid, row.optString("bvid")).apply {
                upMid = owner?.optLong("mid") ?: 0L
                duration = row.optLong("duration")
            }
        }
        if (rows.length() > 0 && cards.isEmpty()) throw JSONException("缺少有效视频")
        return cards
    }
}
