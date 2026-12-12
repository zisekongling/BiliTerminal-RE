package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.DanmakuFilterRule
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.NetWorkUtil
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 账号级弹幕云屏蔽规则（`/x/dm/filter/user` 一组三个接口）。
 *
 * 结构与 PiliPlus 的 `DanmakuFilterHttp`（lib/http/danmaku_block.dart）一一对应：
 * - 拉取：GET，无参，返回 `data.rule` 数组；
 * - 新增：POST form-urlencoded，body 为 `type` + `filter` + `csrf`；
 * - 删除：POST form-urlencoded，body 为 `ids` + `csrf`（服务端一次可删多条，这里逐条删）。
 *
 * `code != 0` 一律当成失败并把 `message` 原样交回调用方——服务端在未登录、
 * 规则条数超限、正则非法这些情况下返回的都是**可读中文**，翻译一遍只会更差。
 *
 * 所有方法阻塞、抛 IOException（网络层口径与 [DanmakuApi] 一致），
 * 因此**必须**在 `CenterThreadPool` 里调用。
 */
object DanmakuFilterApi {

    const val URL_LIST = "https://api.bilibili.com/x/dm/filter/user"
    const val URL_ADD = "https://api.bilibili.com/x/dm/filter/user/add"
    const val URL_DEL = "https://api.bilibili.com/x/dm/filter/user/del"

    /** 一次接口调用的结果：`code == 0` 为成功，[rules] 只在拉取时有内容。 */
    data class Response(
        val code: Int,
        val message: String,
        val rules: List<DanmakuFilterRule> = emptyList()
    ) {
        val isSuccess: Boolean get() = code == 0
    }

    /** 拉取整个账号的云屏蔽规则（关键词 / 正则 / 用户混在一个数组里，靠 type 区分）。 */
    fun fetch(): Response {
        val body = NetWorkUtil.getJson(URL_LIST, NetWorkUtil.webHeaders)
        val code = body.optInt("code", -1)
        val message = body.optString("message", "")
        if (code != 0) return Response(code, message)
        val data = body.optJSONObject("data")
        val rules = ArrayList<DanmakuFilterRule>()
        if (data != null) {
            // 服务端实际只回一个 rule 数组，按 type 分桶是客户端的事（与 PiliPlus 的
            // DanmakuBlockDataModel 一致）；rule1 / rule2 一并兜住，将来接口改成分组下发也不会漏。
            rules.addAll(DanmakuFilterRule.listFromJson(data.optJSONArray("rule")))
            rules.addAll(DanmakuFilterRule.listFromJson(data.optJSONArray("rule1")))
            rules.addAll(DanmakuFilterRule.listFromJson(data.optJSONArray("rule2")))
        }
        Logu.d("云屏蔽", "拉取到 " + rules.size + " 条规则")
        return Response(code, message, rules)
    }

    /**
     * 新增一条规则。
     *
     * @param type   [com.RobinNotBad.BiliClient.model.DanmakuFilterRuleType] 之一
     * @param filter 规则正文：关键词原文 / `/pattern/` / 发送者 mid 的 CRC32 十六进制。
     *               **UID 规则必须传哈希**，传原始 mid 服务端会照存，但它永远匹配不上弹幕的
     *               `midHash`（这与 PiliPlus 在 controller 里先把 UID 转 CRC32 再提交是同一件事）。
     */
    fun add(type: Int, filter: String): Response {
        val arg = "type=" + type +
                "&filter=" + URLEncoder.encode(filter, "UTF-8") +
                "&csrf=" + NetWorkUtil.currentCsrf()
        return postForm(URL_ADD, arg)
    }

    /** 按服务端 id 删除一条规则。 */
    fun delete(id: Long): Response {
        val arg = "ids=" + id + "&csrf=" + NetWorkUtil.currentCsrf()
        return postForm(URL_DEL, arg)
    }

    private fun postForm(url: String, arg: String): Response {
        val response = NetWorkUtil.post(url, arg, NetWorkUtil.webHeaders)
        val text = response.body()?.string().orEmpty()
        val body = try {
            JSONObject(text)
        } catch (e: Exception) {
            Logu.w("云屏蔽", "响应不是合法 JSON：" + text.take(80))
            return Response(-1, text.take(80))
        }
        val code = body.optInt("code", -1)
        val message = body.optString("message", "")
        if (code != 0) Logu.w("云屏蔽", "接口返回 code=" + code + " message=" + message)
        return Response(code, message)
    }
}
