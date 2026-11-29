package com.RobinNotBad.BiliClient.util

/**
 * 视频详情页「背景音乐」入口的文案归一化。
 *
 * **为什么需要归一**：`bgm_info.music_title` 这个字段不保证是裸歌名——公开接口快照里的示例是
 * 裸歌名（`Unwelcome school`），实际下发也可能是已经包好的整句 `发现《…》`。入口行自己还要
 * 套一层 `发现《%1$s》` 的模板，所以必须先还原成歌名，否则会出现「发现《发现《…》》」。
 *
 * 这里只做"把标题还原成歌名"这一件纯函数的事，套模板的部分留在界面层，便于单测。
 */
object MusicEntryText {

    /** 整句形态：`发现《歌名》`，允许「发现」与书名号之间有空格、书名号用半角。 */
    private val DISCOVERY = Regex("""^发现\s*[《<]\s*(.+?)\s*[》>]\s*$""")

    /** 只被书名号包着的形态：`《歌名》`。 */
    private val WRAPPED = Regex("""^[《<]\s*(.+?)\s*[》>]$""")

    /**
     * 取出干净的歌名。
     *
     * 认不出的形态**原样返回**（只去掉首尾空白），宁可多显示几个字，也不要把用户看不懂的
     * 前缀裁掉一半。空串/null 返回空串，由调用方决定不显示入口。
     */
    fun songName(raw: String?): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return ""
        DISCOVERY.find(text)?.let { return it.groupValues[1].trim() }
        WRAPPED.find(text)?.let { return it.groupValues[1].trim() }
        return text
    }
}
