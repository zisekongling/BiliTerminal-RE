package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.CookieDomainPolicy
import com.RobinNotBad.BiliClient.util.CookieJarPolicy
import com.RobinNotBad.BiliClient.util.CookieMerge
import com.RobinNotBad.BiliClient.util.Cookies
import org.json.JSONObject

/** 公开快照 bilibili-API/docs/login/login_action/SMS.md。两条通道的凭据只取自本次响应。 */
internal object SmsLoginCookies {
    fun collect(data: JSONObject?, host: String, headers: List<String>, previous: String): String? {
        if (!CookieDomainPolicy.isBilibiliDomain(host) || data == null || data.optInt("status", 0) != 0) return null
        val accepted = headers.filter {
            CookieDomainPolicy.shouldAccept(host, CookieDomainPolicy.domainAttributeOf(it))
        }
        // 保留设备 Cookie，不能借旧账号的用户 ID、会话或 CSRF 补齐新账号。
        val base = CookieJarPolicy.parseCookieString(previous)
            .filterNot { CookieMerge.isAuthCookie(it.first) }
            .joinToString("; ") { "${it.first}=${it.second}" }
        val cookies = Cookies(CookieMerge.mergeHeaders(base, accepted, true).cookies)
        val entries = data.optJSONObject("cookie_info")?.optJSONArray("cookies") ?: data.optJSONArray("cookie_info")
        if (entries != null) {
            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue
                val name = entry.optString("name")
                val value = entry.optString("value")
                if (entry.isNull("name") || name.isBlank() || entry.isNull("value") || value.isBlank()) continue
                if (name.any { it.isWhitespace() || it in ";=" } || value.any { it in ";\r\n" }) return null
                cookies.set(name, value)
            }
        }
        val mid = cookies.get("DedeUserID")?.toLongOrNull() ?: return null
        val tokenMid = data.optJSONObject("token_info")?.optLong("mid", mid) ?: mid
        if (mid <= 0 || mid != tokenMid || cookies.get("SESSDATA").isNullOrBlank()) return null
        return cookies.toString()
    }
}
