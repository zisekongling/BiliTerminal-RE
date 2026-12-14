package com.RobinNotBad.BiliClient.util

import java.util.Locale

/**
 * 导出缓存音频时用到的文件名与歌词文本生成。
 *
 * 全是纯函数（不碰 Android、不读文件），单测直接喂字符串就能验：
 * 文件名要能落在 FAT32 上、歌词要能被各家播放器认出来，这两件事都不该藏在 Activity 里靠手点。
 *
 * 为什么不在这里引 LRC 库：歌词只有「一行时间戳 + 一行文本」这一种形态，自己拼十几行就够，
 * 多一个依赖不划算（见 docs/agents/workflow.md 的不轻引入第三方库）。
 */
object AudioExportNaming {

    /** 标题为空、或清洗完一个字都不剩时的兜底文件名。 */
    const val FALLBACK_BASE = "音频"

    /** 文件名主干上限：部分 ROM 的文件管理器与 MediaStore 对文件名长度有限制，留出后缀余量。 */
    const val MAX_BASE_LENGTH = 60

    /** 文件系统不认的字符 + 控制字符，一律换成下划线（与 [ApkDownloadStore] 同一口径）。 */
    private val ILLEGAL_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")

    private val WHITESPACE = Regex("\\s+")

    /** 一行歌词：起始秒数 + 文本。这里不复用 model/Subtitle，是为了让本文件可以被纯 JVM 单测直接调用。 */
    class LrcLine(val fromSeconds: Double, val content: String)

    /**
     * 清洗一段用户可见文本，让它能当文件名：
     * 非法字符换下划线、连续空白压成一个空格、去掉首尾空白与点（Windows 上结尾是点会被系统吞掉）。
     */
    fun sanitize(raw: String?): String {
        val cleaned = ILLEGAL_CHARS.replace(WHITESPACE.replace(raw.orEmpty(), " "), "_")
            .trim()
            .trim('.', '-', '_')
        return if (cleaned.isEmpty()) FALLBACK_BASE else cleaned
    }

    /**
     * 算出这一页音频的文件名主干（不含扩展名）。
     *
     * 单 P 直接就是标题；多 P 拼成「标题 - 分P名」，分P名缺失时退回「第 NP」。
     * 标题部分会按剩余长度截断，保证分P那一截不被 MAX_BASE_LENGTH 切掉——不然多 P 导出会一串同名。
     */
    fun baseName(title: String?, pageName: String?, pageIndex: Int, pageCount: Int): String {
        val head = sanitize(title)
        if (pageCount <= 1) return head.take(MAX_BASE_LENGTH)
        val page = sanitize(pageName)
        val label = if (page != FALLBACK_BASE) page else "第" + (pageIndex + 1) + "P"
        val suffix = " - " + label
        val maxHead = (MAX_BASE_LENGTH - suffix.length).coerceAtLeast(8)
        val trimmedHead = if (head.length > maxHead) head.take(maxHead) else head
        return (trimmedHead + suffix).take(MAX_BASE_LENGTH)
    }

    /**
     * 生成 LRC 文本（UTF-8，\n 换行）。
     *
     * 头部只写 [ti:] 与 [by:]。B 站字幕接口不带歌手，硬编一个 [ar:] 只会是错的，索性不写；
     * 播放器没有 [ar:] 时会拿文件名补显，不影响识别。
     *
     * 一句字幕里带换行时，按行拆成多条同时间戳的行——LRC 一行只能有一条文本。
     */
    fun lrcText(title: String?, by: String?, lines: List<LrcLine>?): String {
        val builder = StringBuilder()
        val head = sanitize(title)
        if (head != FALLBACK_BASE) builder.append("[ti:").append(head).append("]\n")
        if (!by.isNullOrEmpty()) builder.append("[by:").append(by).append("]\n")
        lines?.forEach { line ->
            // trim() 会一并去掉 CRLF 里的 \r，不必先做一次全局替换
            val content = line.content.trim()
            if (content.isEmpty()) return@forEach
            val stamp = timeTag(line.fromSeconds)
            content.split('\n').forEach { part ->
                val text = part.trim()
                if (text.isNotEmpty()) builder.append(stamp).append(text).append('\n')
            }
        }
        return builder.toString()
    }

    /**
     * 时间戳格式 [mm:ss.xx]，分钟不封顶（超过 99 分钟仍然是三位数），与主流播放器一致。
     * 负值、NaN 一律按 0 处理——字幕里偶尔会有 -0.0。
     */
    fun timeTag(seconds: Double): String {
        val centis = if (seconds.isNaN() || seconds <= 0.0) 0L else (seconds * 100.0).toLong()
        val cs = centis % 100
        val sec = centis / 100 % 60
        val min = centis / 6000
        return String.format(Locale.US, "[%02d:%02d.%02d]", min, sec, cs)
    }
}
