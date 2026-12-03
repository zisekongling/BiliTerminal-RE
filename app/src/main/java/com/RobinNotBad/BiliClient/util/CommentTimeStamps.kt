package com.RobinNotBad.BiliClient.util

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ClickableSpan
import android.view.View
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme

/**
 * 评论正文里的时间戳：识别 + 变成可点击片段。
 *
 * ## 认什么
 * 只认两种写法（C5/C6）：`mm:ss` 与 `h:mm:ss`；冒号半角 `:` 与全角 `：` 都算。
 * 识别时会校验：秒位必须 < 60、长格式的分位必须 < 60、折算出的总秒数必须 > 0，
 * 且不能超过视频总时长（拿不到时长就一律不认，见 [find] 的 `durationSec`）。
 * 不合法的当普通文字，不可点。
 *
 * ## 为什么先认长格式
 * `1:02:03` 里含有 `02:03` 这一截。若先跑短格式正则，蹲到的是后半段而不是整条，
 * 点下去会跳到 2 分 3 秒。所以 [find] 先把长格式全部收下，再让短格式跳过与它们重叠的区间。
 *
 * ## 边界断言
 * 两个正则都带 `(?<![\d:])` / `(?![\d:])`：既不许从 `1234:56` 里截出 `234:56`，
 * 也不许把 `1:02:03` 的尾巴当成一条独立时间戳。
 *
 * 识别本身不碰 Android（[find] 是纯函数，便于单测）；[linkify] 才落到 Span 上。
 */
object CommentTimeStamps {

    /** 一处命中：[start]、[end] 是原文下标（end 不含），[seconds] 是折算出的秒数。 */
    data class Match(val start: Int, val end: Int, val seconds: Int)

    /** 长格式 h:mm:ss。 */
    private val LONG = Regex("""(?<![\d:])(\d{1,2})[:：](\d{1,2})[:：](\d{1,2})(?![\d:])""")

    /** 短格式 mm:ss；分钟位放宽到 3 位——长视频的进度常写成 `100:30` 这种。 */
    private val SHORT = Regex("""(?<![\d:])(\d{1,3})[:：](\d{1,2})(?![\d:])""")

    /**
     * 找出 [text] 里所有合法且不越界的时间戳，按出现顺序返回。
     *
     * [durationSec] 必须 > 0：拿不到总时长就没法判断"有没有超出视频时长"，
     * 这时宁可一个都不认（点了只会跳到片尾或干脆无效），也不放出可能越界的点击目标。
     */
    fun find(text: CharSequence, durationSec: Int): List<Match> {
        if (durationSec <= 0 || text.isEmpty()) return emptyList()

        val hits = ArrayList<Match>(4)
        for (m in LONG.findAll(text)) {
            val hours = m.groupValues[1].toInt()
            val minutes = m.groupValues[2].toInt()
            val seconds = m.groupValues[3].toInt()
            if (minutes >= 60 || seconds >= 60) continue
            val total = hours * 3600 + minutes * 60 + seconds
            if (!inRange(total, durationSec)) continue
            hits.add(Match(m.range.first, m.range.last + 1, total))
        }
        for (m in SHORT.findAll(text)) {
            val start = m.range.first
            val end = m.range.last + 1
            // 与已收下的长格式重叠就跳过（正常不会重叠，靠的是正则边界；这里只是兜底）
            if (hits.any { start < it.end && end > it.start }) continue
            val minutes = m.groupValues[1].toInt()
            val seconds = m.groupValues[2].toInt()
            if (seconds >= 60) continue
            val total = minutes * 60 + seconds
            if (!inRange(total, durationSec)) continue
            hits.add(Match(start, end, total))
        }
        hits.sortBy { it.start }
        return hits
    }

    private fun inRange(total: Int, durationSec: Int): Boolean = total in 1..durationSec

    /**
     * 把 [text] 里命中的时间戳替换成可点击片段；没有命中就原样返回（连 Span 都不建）。
     *
     * 用 [SpannableStringBuilder] 拷贝原文，原有的表情 / 链接 / @ 等 Span 会一并保留下来，
     * 不会被这条功能"洗掉"。
     */
    fun linkify(text: CharSequence, durationSec: Int, onSeek: (Int) -> Unit): CharSequence {
        val matches = find(text, durationSec)
        if (matches.isEmpty()) return text
        val builder = SpannableStringBuilder(text)
        for (match in matches) {
            builder.setSpan(
                SeekSpan(match.seconds, onSeek),
                match.start,
                match.end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return builder
    }

    /** 点到时间戳就回调秒数；样式走主题主色、不加下划线（与站内链接 Span 同一约定）。 */
    class SeekSpan(
        private val seconds: Int,
        private val onSeek: (Int) -> Unit
    ) : ClickableSpan() {
        override fun onClick(widget: View) {
            onSeek(seconds)
        }

        override fun updateDrawState(ds: TextPaint) {
            super.updateDrawState(ds)
            ds.isUnderlineText = false
            ds.color = ColorScheme.PRIMARY
        }
    }
}
