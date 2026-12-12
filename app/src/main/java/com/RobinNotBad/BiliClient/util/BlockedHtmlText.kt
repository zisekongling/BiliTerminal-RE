package com.RobinNotBad.BiliClient.util

/**
 * 封禁公示「裁决正文」的 HTML → 纯文本。
 *
 * 接口给的 `originContentModify` 是网页版直接渲染的 HTML（`<p>` / `<br/>` / `<span>` / `<ol>`），
 * 而手表端只有 TextView，塞进去只会把标签原样显示出来。这里做一次最小清洗：
 *
 * - `<br>` → 换行；`</p>` → 空行；`<li>` → 行首加「· 」；
 * - 其余标签一律删掉（不解析样式、不保留链接）；
 * - 常见 HTML 实体反转义；
 * - 每行去掉行尾空白，连续空行压成一行，整体 trim。
 *
 * 是**纯函数**（不读资源、不联网），JVM 单测直接喂字符串，见 `BlockedHtmlTextTest`。
 */
object BlockedHtmlText {

    private val BR = Regex("(?i)<br\\s*/?>")
    private val P_END = Regex("(?i)</p\\s*>")
    private val LI_START = Regex("(?i)<li[^>]*>")
    private val LI_END = Regex("(?i)</li\\s*>")
    private val TAG = Regex("<[^>]+>")
    private val BLANK_LINES = Regex("\n{3,}")

    /** 把 [html] 洗成适合 TextView 的纯文本；null / 空白返回空串。 */
    fun toPlainText(html: String?): String {
        if (html.isNullOrBlank()) return ""
        var text = html.replace("\r\n", "\n").replace('\r', '\n')
        text = BR.replace(text, "\n")
        text = P_END.replace(text, "\n\n")
        text = LI_START.replace(text, "\n· ")
        text = LI_END.replace(text, "")
        text = TAG.replace(text, "")
        text = unescape(text)
        // 行尾空白去掉，连续空行压成一行——网页正文里常有一堆 <p><br/></p> 占位
        text = text.split('\n').joinToString("\n") { it.trimEnd() }
        text = BLANK_LINES.replace(text, "\n\n")
        return text.trim()
    }

    /** 常见 HTML 实体反转义；`&amp;` 必须最后替换，否则 `&amp;lt;` 会被错当成 `<`。 */
    private fun unescape(text: String): String = text
        .replace("&nbsp;", " ")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&amp;", "&")
}
