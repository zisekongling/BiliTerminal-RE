package com.RobinNotBad.BiliClient.util

import java.util.Locale

/**
 * 「App 里的 Cookie 串能不能灌进 WebView、灌给哪些域」的准入规则（反馈 #482）。
 *
 * <h3>为什么需要这一层</h3>
 * App 的登录态只存在自己的网络层（[NetWorkUtil] 往 OkHttp 请求头里塞 `Cookie`，值来自
 * 存档），而 WebView 用的是系统 [android.webkit.CookieManager] 的**另一套存储**，两边互不相通。
 * 于是「明明登录了，H5 还提示要登录」：页面按自己的 Cookie 判登录，一个都没有，自然判未登录。
 *
 * Cookie 串来自存档，且会被原样交给系统 CookieManager，所以不能直接塞进去：
 * - 存档里可能有换行（历史上手工粘贴过、或导入过外部导出文件），换行会把一条 Cookie 变成两条；
 * - 可能有空段、没有等号的垃圾段；
 * - 可能有几十上百条（真实浏览器会拒绝超长 Cookie 头）。
 *
 * 这里只放**纯规则**，不引用 android 的类型，可以在 JVM 单测里直接把各种脏取值打进来；
 * 真正调用 CookieManager 的适配在 [WebCookieBridge]。
 *
 * 注意：本类任何函数都不打印 Cookie 内容——凭证不进日志，口径见 docs/agents/security.md。
 */
object WebCookiePolicy {

    /** 单次注入的 Cookie 条数上限（浏览器对单个 Cookie 头也有长度上限，这里取一个保守值）。 */
    const val MAX_COOKIES = 64

    /** 多段 Cookie 的连接符：半角分号 + 空格，与 HTTP 里 `Cookie:` 头的惯用写法一致。 */
    const val SEPARATOR = "; "

    /**
     * 允许注入 Cookie 的站点域（只写主干域，子域由 [cookieDomainsFor] 折算）。
     *
     * - `bilibili.com`：主站，含 `api.` / `www.` / `m.` 等全部子域；
     * - `bilibilitoy.com`：创作玩具的实例运行域，与 [DeepLinkPolicy.TOY_HOSTS] 同一份口径
     *   （玩具页在它上面跑，页面自己要调 bilibili 域的接口）。
     */
    private val COOKIE_DOMAINS = listOf("bilibili.com", "bilibilitoy.com")

    /**
     * 把存档里的 Cookie 串清洗成「只含合法 `name=value` 段」的列表。
     *
     * 处理顺序：按半角分号切段 → 去首尾空白 → 丢空段 → 丢含换行（CR / LF）的段 →
     * 只留 `name=value` 形态（第一个等号前必须有非空、不含空白的 name）→ 取前
     * [MAX_COOKIES] 条。值里允许出现等号（base64 补位 `==` 很常见），也允许为空
     * （`SESSDATA=` 是「已退出」的正常形态）。
     *
     * @param cookieHeader 存档里的原始 Cookie 串（可能为 null / 空串 / 带空段）
     * @return 每条都是 `name=value`，顺序与入参一致（便于排查，截断结果也可预期）
     */
    @JvmStatic
    fun cookieList(cookieHeader: String?): List<String> {
        if (cookieHeader.isNullOrBlank()) return emptyList()
        val result = ArrayList<String>()
        for (raw in cookieHeader.split(';')) {
            if (result.size >= MAX_COOKIES) break
            val segment = raw.trim()
            if (segment.isEmpty()) continue
            if (segment.indexOf('\r') >= 0 || segment.indexOf('\n') >= 0) continue
            val eq = segment.indexOf('=')
            // eq == 0 是形如 "=value" 的段（没有 name）；eq < 0 根本没有等号，都不是 name=value
            if (eq <= 0) continue
            val name = segment.substring(0, eq).trim()
            if (name.isEmpty() || name.any { it.isWhitespace() }) continue
            val value = segment.substring(eq + 1).trim()
            result.add(name + "=" + value)
        }
        return result
    }

    /** 清洗后重新拼成一行 Cookie 头；没有任何合法段时返回空串。@see cookieList */
    @JvmStatic
    fun sanitize(cookieHeader: String?): String = cookieList(cookieHeader).joinToString(SEPARATOR)

    /**
     * 这个主机该往哪几个「域」灌 Cookie。
     *
     * 命中 [COOKIE_DOMAINS] 里某一族（主干域本身或它的任意层子域）时返回两条：
     * 主机名形态 `bilibili.com` 与子域树形态 `.bilibili.com`——CookieManager 按域存 Cookie，
     * 只写一条时子域（`www.` / `api.`）读不到。其它主机（含短链域 `b23.tv`、站外域、
     * 伪装域如 `bilibili.com.evil.com`）一律返回空列表。
     *
     * 主机规范化复用 [CookieDomainPolicy.normalizeHost]：大小写、前导点、末尾点、host:port
     * 都按同一套规则折算，避免「深链放行的域」与「灌 Cookie 的域」悄悄分叉。
     */
    @JvmStatic
    fun cookieDomainsFor(host: String?): List<String> {
        val domain = familyOf(host) ?: return emptyList()
        return listOf(domain, "." + domain)
    }

    /** 全部白名单族的两种域形态（两族共 4 条），供 [WebCookieBridge] 一次把两边都灌上。 */
    @JvmStatic
    fun injectableDomains(): List<String> = COOKIE_DOMAINS.flatMap { listOf(it, "." + it) }

    /**
     * 这次到底要不要注入：清洗后非空 **且** 主机在域白名单内。
     *
     * 两个条件缺一不可——未登录时 Cookie 串为空，注入了反而会把 WebView 里已有的
     * 游客 Cookie 覆盖成空；站外页面则根本不该拿到 B 站凭证。
     */
    @JvmStatic
    fun shouldInject(cookieHeader: String?, host: String?): Boolean =
        sanitize(cookieHeader).isNotEmpty() && familyOf(host) != null

    /** 主机 → 命中的主干域；不在白名单时 null。 */
    private fun familyOf(host: String?): String? {
        val normalized = CookieDomainPolicy.normalizeHost(host) ?: return null
        val lower = normalized.lowercase(Locale.ROOT)
        return COOKIE_DOMAINS.firstOrNull { lower == it || lower.endsWith("." + it) }
    }
}
