package com.RobinNotBad.BiliClient.util

import java.util.regex.Pattern

/**
 * 把正文里被换行折断的链接拼回完整地址（纯函数，供 JVM 单测）。
 *
 * <p>背景（26.11.30，反馈「评论区这个玩具链接识别失败」）：UP 主在评论里手打链接时分了行，
 * 服务端下发的正文里 URL 中间就真的夹着一个换行——常见形状是
 * `https://www.bilibili.com/toy/toytoy/index` + 换行 + `.html`，或者
 * `https://store.steampowered` + 换行 + `.com/app/…`。
 * [StringUtil] 里的 URL 正则遇到换行就停，于是 span 只盖住前半截，点开的是缺 `.html` 的半截地址，
 * 玩具详情页自然解析失败。
 *
 * <p>这里**不改显示文本**：返回的每个 [Link] 给出「跨行 span 的起点 / 终点」与「拼好的完整地址」，
 * 由 [StringUtil.setLink] 把 span 铺在整段（含换行）上、把完整地址塞进 span 的 val 里——
 * 与「服务端把链接显示文本缩短、jump_url 才是真地址」用的是同一套机制。
 *
 * <p>拼接判据故意保守，只认「一眼就是被折断」的形状：
 * - 换行后的片段以 `.` 开头（域名被切断，或 `.html` 这类扩展名被甩到下一行）；
 * - 换行后的片段以 `/`、`?`、`#` 开头；
 * - 当前地址以 `/` 结尾，且换行后的片段里有字母或数字（slug 被切断）。
 *
 * <p>同一行里的空格**不算折断**：`看 https://a.com/x 然后` 是正常句子，拼上去只会把链接弄坏。
 * 另外限制连续空白不超过 [MAX_GAP] 个字符、最多一个换行、单个片段不超过 [MAX_SEGMENT] 个字符，
 * 免得把两段正文粘成一条超长 URL。续写还不能侵入正则识别出的下一条完整链接区间，
 * 否则会把独立地址拼坏，并生成互相重叠的点击区间。
 */
object ReplyLinkJoiner {

    /** 一条被拼回的链接：span 铺在 [start, end) 上，点开的是 [url]。 */
    data class Link(val start: Int, val end: Int, val url: String)

    /** 一条链接最多接几段尾巴。 */
    private const val MAX_SEGMENTS = 3

    /** 单个续写片段的最大长度：再长就不像是「同一个 URL 的尾巴」了。 */
    private const val MAX_SEGMENT = 64

    /** 两段之间允许的连续空白上限（含换行字符本身）。 */
    private const val MAX_GAP = 8

    /** 允许的换行个数：一个换行是折行；连续两个（空行）就是新的段落了，不拼。 */
    private const val MAX_BREAKS = 1

    /** URL 里允许出现的字符（与 [StringUtil] 里那条正则的字符集保持一致）。 */
    private const val URL_CHARS = "-A-Za-z0-9+&@#/%?=~_|!:,.;"

    /**
     * 扫出正文里所有链接（含跨行折返的），按出现顺序返回。
     *
     * @param text    正文
     * @param pattern 认链接用的正则（由 [StringUtil] 传入，单测也用同一份）
     */
    @JvmStatic
    fun find(text: String, pattern: Pattern): List<Link> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<Link>()
        val matcher = pattern.matcher(text)
        var hasMatch = matcher.find()
        while (hasMatch) {
            val start = matcher.start()
            val sb = StringBuilder(matcher.group())
            var end = matcher.end()
            // 预读下一条原始匹配，给跨行续写划定边界（包括候选片段内部的链接）。
            hasMatch = matcher.find()
            val nextLinkStart = if (hasMatch) matcher.start() else text.length
            var segments = 0
            while (segments < MAX_SEGMENTS) {
                val next = nextSegment(text, end, sb.toString()) ?: break
                if (next[1] > nextLinkStart) break
                sb.append(text, next[0], next[1])
                end = next[1]
                segments++
            }
            out.add(Link(start, end, sb.toString()))
        }
        return out
    }

    /**
     * 从 [from] 往后找一段「像是这个地址的续写」的片段。
     *
     * @return `[片段起点, 片段终点)`；不构成续写时返回 null
     */
    private fun nextSegment(text: String, from: Int, url: String): IntArray? {
        var i = from
        var breaks = 0
        while (i < text.length && isGap(text[i])) {
            if (text[i] == '\n') breaks++
            i++
        }
        val gap = i - from
        if (gap == 0 || gap > MAX_GAP) return null
        // 同一行里的空格是正常断句，不是折行折断
        if (breaks == 0 || breaks > MAX_BREAKS) return null
        var j = i
        while (j < text.length && j - i < MAX_SEGMENT && isUrlChar(text[j])) j++
        if (j == i) return null
        val segment = text.substring(i, j)
        val joins = segment.startsWith(".") ||
            segment.startsWith("/") ||
            segment.startsWith("?") ||
            segment.startsWith("#") ||
            (url.endsWith("/") && segment.any { it.isLetterOrDigit() })
        return if (joins) intArrayOf(i, j) else null
    }

    private fun isGap(c: Char): Boolean = c == ' ' || c == '\t' || c == '\r' || c == '\n'

    private fun isUrlChar(c: Char): Boolean =
        c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || URL_CHARS.indexOf(c) >= 0
}
