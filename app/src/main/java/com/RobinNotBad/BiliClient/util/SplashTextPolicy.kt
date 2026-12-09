package com.RobinNotBad.BiliClient.util

/**
 * 开屏文字（设置 → 界面与细节 → 开屏文字）的排版规则。
 *
 * 为什么单独抽成纯函数（反馈 #471）：这段规则要在两处用同一套口径——编辑页提交前校验、
 * 设置页把当前值压成一行摘要——两边各写一遍必然漂移，而手表上又没法靠肉眼比字数，
 * 所以判定逻辑放在这里，JVM 单测能直接跑。本文件**不碰 android.***，只处理字符串。
 *
 * 上限为什么是 4 行 / 48 字：开屏文字走的是打字机效果（[com.RobinNotBad.BiliClient.activity.SplashActivity]），
 * 行数由 [SplashActivity] 按行预留高度，超过 4 行在小表盘上会压到下面的版本号；
 * 48 字则是「4 行 × 12 字」在手表上不被截断的经验上限。
 */
object SplashTextPolicy {

    /** 可见字符上限（换行符不计入，见 [validate]）。 */
    const val MAX_LENGTH = 48

    /** 行数上限。 */
    const val MAX_LINES = 4

    /** 校验不过的原因；null 表示通过。 */
    enum class Reason { TOO_LONG, TOO_MANY_LINES }

    /**
     * 统一换行与空白：\r\n / \r 一律当 \n，去掉每行行尾空白，再去掉首尾的空行。
     *
     * 只做「不影响显示结果」的整理——行内前导空格保留（用户可能是故意缩进），
     * 中间的空行也保留（那是用户要的空行，计数时照样算一行）。
     */
    fun normalize(raw: String?): String {
        if (raw == null) return ""
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.trimEnd() }
        var start = 0
        var end = lines.size
        while (start < end && lines[start].isBlank()) start++
        while (end > start && lines[end - 1].isBlank()) end--
        if (start >= end) return ""
        return lines.subList(start, end).joinToString("\n")
    }

    /**
     * 校验已 [normalize] 过的文本。先比总长再比行数：一次输入同时超两项时，
     * 先告诉用户更容易处理的那条（删字比删行直观）。
     *
     * 总长按**可见字符**算：换行符不占「字」，否则「两行各 24 字」会被判成 49 字。
     */
    fun validate(text: String?): Reason? {
        if (text.isNullOrEmpty()) return null
        val lines = text.split('\n')
        val visible = lines.sumOf { it.length }
        if (visible > MAX_LENGTH) return Reason.TOO_LONG
        if (lines.size > MAX_LINES) return Reason.TOO_MANY_LINES
        return null
    }

    /** 最终要落盘/显示的值：全空白就用默认文案，否则用整理过的文本。 */
    fun resolve(raw: String?, default: String): String {
        val normalized = normalize(raw)
        return if (normalized.isBlank()) default else normalized
    }

    /**
     * 设置页那一行的摘要：压成单行（换行显示为「⏎」）。
     *
     * 设置行是单行 TextView，直接把多行文本塞进去只会显示第一行，
     * 用户看不到自己后半段写了什么，等于没摘要。
     */
    fun displayLine(raw: String?): String {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return ""
        return normalized.split('\n').joinToString(" ⏎ ")
    }
}
