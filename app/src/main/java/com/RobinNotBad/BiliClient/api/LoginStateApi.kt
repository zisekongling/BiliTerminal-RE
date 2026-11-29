package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.NetWorkUtil
import org.json.JSONObject

/**
 * 单条账号的登录态检测。
 *
 * 走 `x/web-interface/nav`：它同时给出 `code`（接口层结论）与 `data.isLogin`（服务端对这份
 * Cookie 的看法），两者合起来才能区分「正常 / 已失效 / 风控」。
 */
object LoginStateApi {

    private const val NAV_URL = "https://api.bilibili.com/x/web-interface/nav"

    /**
     * 一次检测的结果。
     *
     * [code] 为 -1 表示请求本身没成功（断网、超时、响应不是 JSON）。调用方要把它和「账号失效」
     * 分开：前者是这次没测出来，后者是测出来了、结论是坏消息。
     */
    data class Probe(val code: Int, val isLogin: Boolean, val uname: String = "")

    /**
     * 用指定 Cookie 检测一次；不切账号、不改本机登录态。
     *
     * 请求走 [NetWorkUtil.getJsonWithCookies]（单次、不重试、不回写 Set-Cookie、不触发
     * 「登录过期」钩子）——这一路刻意绕开通用请求方法，原因见那个方法的注释。
     */
    @JvmStatic
    fun check(cookies: String): Probe {
        if (cookies.isEmpty()) return Probe(-1, false)
        val json: JSONObject = try {
            NetWorkUtil.getJsonWithCookies(NAV_URL, cookies)
        } catch (e: Exception) {
            return Probe(-1, false)
        }
        val code = json.optInt("code", -1)
        val data = json.optJSONObject("data")
        val isLogin = data?.optBoolean("isLogin", false) ?: false
        // org.json 的 optString 会把 JSON null 读成字符串 "null"，这里显式挡一下
        val uname = if (data == null || data.isNull("uname")) "" else data.optString("uname")
        return Probe(code, isLogin, uname)
    }
}
