package com.RobinNotBad.BiliClient.util

/**
 * 从一段用户文本里抠出「第一条看起来是链接」的内容。
 *
 * 为什么单独一层：搜索框长按（[LinkUrlUtil.handleId]）以前只认 `(https?|ftp|file)://…` 这一种形态，
 * 于是下面这些粘贴进来都识别不到，而且**没有任何提示**：
 * - `bilibili://video/BV…`、`bilibili://space/123`（App 分享出去的原生 scheme）；
 * - `b23.tv/xxxx`（分享文案里常常省掉协议）；
 * - `【标题-哔哩哔哩】 https://b23.tv/xxxx`（整段分享文案，链接前后带中文与标点）。
 *
 * 这里只做「文本 → 候选 URL」这一步：判断它指向什么页面是 [DeepLinkRoute] 的事、跟随短链是
 * [DeepLinkDispatcher] 的事，所以本文件不碰 Android API、不联网，能被 DeepLinkInputTest 全覆盖。
 */
object DeepLinkInput {

    /**
     * 「链接到此结束」的字符：空白、引号、尖括号、成对括号，以及中文、全角标点。
     *
     * 中文必须排除，否则 `看这个https://b23.tv/abc好笑` 会把「好笑」一起吃进 URL；
     * 括号也排除，分享文案常写成 `（https://b23.tv/abc）`。
     */
    private const val ENDER_CHARS = "\\s\"'<>()\\[\\]{} \u3000-\u303F\u4E00-\u9FFF\uFF00-\uFFEF"

    /** 至少一个链接字符（scheme 之后必须有东西）。 */
    private const val LINK_ONE = "[^$ENDER_CHARS]+"

    /** 任意个链接字符（路径可以没有）。 */
    private const val LINK_ANY = "[^$ENDER_CHARS]*"

    /** 原生 scheme：`bilibili://video/BV…`。这一层没有 host，整串都要保留。 */
    private val CUSTOM_SCHEME_LINK = Regex("(?i)bilibili://$LINK_ONE")

    /**
     * 带协议的网页链接。
     *
     * **站外域也照样返回**：这个函数只回答「文本里有没有链接」，要不要交给浏览器由调用方决定
     * （长按入口保持既有行为——认不出的网址仍然能用系统浏览器打开）。
     */
    private val WEB_LINK = Regex("(?i)https?://$LINK_ONE")

    /**
     * 省掉协议的站内地址与短链：`b23.tv/xxx`、`www.bilibili.com/video/BV…`。
     *
     * 前面必须是一个「不属于域名」的字符（或行首），否则 `evilbilibili.com` 里的 `bilibili.com`
     * 会被当成站内地址；反过来 `evil.bilibili.com` 是合法子域，照常认。
     * 域名集合与 [DeepLinkPolicy] 的白名单保持一致（短链 5 个域 + 主站 + 玩具实例域），不在这里另开一套。
     */
    private val BARE_LINK = Regex(
        "(?i)(?:^|[^A-Za-z0-9._-])" +
            "((?:[A-Za-z0-9-]+\\.)*" +
            "(?:bilibili\\.com|b23\\.tv|bili22\\.cn|bili23\\.cn|bili33\\.cn|bili2233\\.cn|bilibilitoy\\.com)" +
            "(?:/$LINK_ANY)?)"
    )

    /**
     * 取出文本里第一条链接；没有就返回 null（调用方据此退回「裸 BV/av/cv/uid 号」或提示没认出来）。
     *
     * 返回的是**补好协议的完整 URL**，可直接交给 [DeepLinkDispatcher.open]。
     */
    @JvmStatic
    fun extractLink(text: String?): String? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null
        CUSTOM_SCHEME_LINK.find(raw)?.let { return trimTail(it.value) }
        WEB_LINK.find(raw)?.let { return trimTail(it.value) }
        BARE_LINK.find(raw)?.let { return trimTail("https://" + it.groupValues[1]) }
        return null
    }

    /** 句末的英文标点不算链接的一部分（`…/BV1xx.` 这种）。中文标点已在 [ENDER_CHARS] 里挡掉。 */
    private fun trimTail(url: String): String =
        url.trimEnd('.', ',', ';', ':', '!', '?', '\'', '"')
}
