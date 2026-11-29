package com.RobinNotBad.BiliClient.util

import android.content.Context
import android.text.TextUtils
import com.RobinNotBad.BiliClient.R

/**
 * 「上次看到」标记的统一画法（反馈 #324）。
 *
 * 缓存列表、订阅合集详情、UP 主合集详情三处都要标「上次看到哪一集 / 哪个位置」。
 * 合集页原来那两处各自手写了一遍拼接，措辞也就各写一遍；现在统一走这里，
 * 前缀文案、时间格式、拼接方式都只有一份——用户要的「同一套规则、同一个标记样式」
 * 落地就是这一层。
 *
 * 为什么用 TextUtils.concat 而不是字符串相加：VideoCardHolder.showVideoCard 会给
 * 直播 / 系列卡片的标题套颜色 span，一旦先把标题转成 String 再拼，span 全部丢失，
 * 标记是画上了但整行变成黑白。
 */
object ResumeMark {

    /** 前缀（带一个尾随空格），三处共用同一份文案。 */
    fun prefix(context: Context): String = context.getString(R.string.resume_mark_prefix) + " "

    /** 给标题前面加上「[上次看到] 」，保留标题原有的 span。 */
    fun withTitle(context: Context, title: CharSequence?): CharSequence =
        TextUtils.concat(prefix(context), title ?: "")

    /**
     * 缓存条目副标题上的完整形态：「[上次看到] 12:34 / 45:10」。
     *
     * - 总时长探不到时只给位置：探不到时长不等于没有进度，不该因此整条不标；
     * - 多 P 缓存里只有其中一页在播，得说清是第几页，否则用户会以为整条都看成这样了。
     *
     * @param pageIndex 0 起的分页下标；0 表示单条或第一页，不额外标页号。
     */
    /**
     * 只要「位置 / 总时长」这一段：「12:34 / 45:10」，不带 [prefix]。
     *
     * 缓存合集的选集页（反馈 #309）那一行本身就是「第几 P」，标题前面已经挂了标记，
     * 右侧只要进度就够；总时长探不到时同样只给位置，理由与 [cacheTag] 一致。
     */
    fun cacheTime(context: Context, positionMs: Long, durationMs: Long): String {
        val position = DurationText.format(positionMs / 1000)
        val total = DurationText.format(durationMs / 1000)
        return if (total.isNotEmpty())
            context.getString(R.string.resume_mark_time_of, position, total)
        else position
    }

    fun cacheTag(context: Context, positionMs: Long, durationMs: Long, pageIndex: Int): String {
        val timePart = cacheTime(context, positionMs, durationMs)
        val body = if (pageIndex > 0)
            context.getString(R.string.resume_mark_page_time, pageIndex + 1, timePart)
        else timePart
        return prefix(context) + body
    }
}
