package com.RobinNotBad.BiliClient.util

import java.util.Locale

/**
 * 外部深链的白名单策略（安全审计 P2-7）。
 *
 * 背景：[com.RobinNotBad.BiliClient.activity.GetIntentActivity] 是导出组件（`exported="true"`），
 * 清单里注册了 `bilibili://` 自定义 scheme 与不带 host 限定的 http/https。任何应用都能把任意 URL
 * 塞进 `Intent.data` 拉它起来；页面若直接按 `uri.host` 分派，等于把外部输入当命令解析。
 *
 * 本策略把「这个 scheme + host 组合允不允许处理」收敛成纯函数（不碰 Android API），便于单测：
 * - `bilibili://…`：本项目自己的 scheme，放行（host 在这里是 `video` / `article` 这类路径段）；
 * - `http(s)://`：只允许 `bilibili.com` 及其子域、5 个短链域、玩具实例域 `bilibilitoy.com`，
 *   大小写、前导点、末尾点、带端口都按规范形式比较；
 * - 其余（`javascript` / `file` / `content` / 无 scheme / 站外域 / 伪装域）一律拒绝。
 *
 * 域规范化复用 [CookieDomainPolicy.normalizeHost]，两者是同一套「什么算 B 站主机」的判定，
 * 避免深链放行的域和收 Cookie 的域悄悄分叉。
 */
object DeepLinkPolicy {

    /** 本项目自定义 scheme。 */
    const val CUSTOM_SCHEME = "bilibili"

    /**
     * B 站短链域（`https://b23.tv/xxxx`）。都是精确主机名，没有子域。
     *
     * 26.11.29 起补齐官方客户端接的 5 个短链域：官方清单里 `bili22.cn` / `bili23.cn` / `bili33.cn` /
     * `bili2233.cn` 与 `b23.tv` 平级，都在 IntentHandlerActivity 里注册了无 path 限定的 http(s) filter。
     * 只认 `.cn` 这一批真正的短链域，`bili23.tv` 之类的相似域名不在其中（有单测锁住）。
     */
    val SHORT_LINK_HOSTS = setOf("b23.tv", "bili22.cn", "bili23.cn", "bili33.cn", "bili2233.cn")

    /** 兼容旧调用点（`LinkUrlUtil` 早就用字面量 `b23.tv`，这里保留主短链域常量）。 */
    const val SHORT_LINK_HOST = "b23.tv"

    /**
     * 创作玩具（toy）的实例运行域。
     *
     * 单个玩具的实例页地址形如 `https://www.bilibilitoy.com/toy/<slug>/<id>-v<ver>/index.html`：
     * 站内链接是 `bilibili.com/toy/<slug>/` 那一层，但用户从网页里复制、分享出来的往往是实例地址。
     * 放行这一个域只是为了把这类链接送进玩具详情页（路由侧见 [DeepLinkRoute] 的 toy 分支，
     * 那里只认 `/toy/<slug>/…`，这个域上别的路径一概不接）。
     */
    val TOY_HOSTS = setOf("bilibilitoy.com")

    private val WEB_SCHEMES = setOf("http", "https")

    /** 深链的判定结果。 */
    enum class Decision {
        /** `bilibili://…`，按自定义 scheme 的路径语义解析。 */
        CUSTOM_SCHEME,

        /** `http(s)://` + 白名单域。 */
        WEB_LINK,

        /** 不在白名单内，调用方应提示并结束。 */
        REJECTED
    }

    /**
     * 判定一个深链能否处理。
     *
     * @param scheme `Uri.scheme`（可能为 null：`content://` 之外的相对 URI 很常见）
     * @param host   `Uri.host`；自定义 scheme 下这里是路径里的第一段（`bilibili://video/1` → `video`）
     */
    fun decisionOf(scheme: String?, host: String?): Decision {
        val s = scheme?.trim()?.lowercase(Locale.ROOT)
        if (s.isNullOrEmpty()) return Decision.REJECTED
        if (s == CUSTOM_SCHEME) return Decision.CUSTOM_SCHEME
        if (s !in WEB_SCHEMES) return Decision.REJECTED
        return if (isAllowedWebHost(host)) Decision.WEB_LINK else Decision.REJECTED
    }

    /** http/https 深链的主机是否在白名单内（`bilibili.com` / 任意子域 / 5 个短链域 / 玩具实例域）。 */
    fun isAllowedWebHost(rawHost: String?): Boolean {
        val host = CookieDomainPolicy.normalizeHost(rawHost) ?: return false
        return host in SHORT_LINK_HOSTS ||
            CookieDomainPolicy.isBilibiliDomain(host) ||
            isToyHost(host)
    }

    /** 是不是玩具的实例运行域（`bilibilitoy.com` 及其子域）。 */
    fun isToyHost(rawHost: String?): Boolean {
        val host = CookieDomainPolicy.normalizeHost(rawHost) ?: return false
        return TOY_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /**
     * 是不是短链域（需要跟随一次 3xx 才知道真实目标）。
     *
     * 网络层（[com.RobinNotBad.BiliClient.util.NetWorkUtil] 的跟随拦截器）与路由层共用这一处判定：
     * 以前拦截器把 `b23.tv` 字面量写死，补齐另外 4 个域之后网络层不认，短链会被当成普通页面请求回来。
     */
    @JvmStatic
    fun isShortLinkHost(rawHost: String?): Boolean {
        val host = CookieDomainPolicy.normalizeHost(rawHost) ?: return false
        return host in SHORT_LINK_HOSTS
    }
}