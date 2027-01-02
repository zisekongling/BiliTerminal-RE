package com.RobinNotBad.BiliClient.activity.reply

import com.RobinNotBad.BiliClient.util.DeepLinkRoute
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.text.BreakIterator
import java.util.Locale

/** 只传公开字段。禁止把带属地的 pubTime、原始 Intent、请求 URL 拼入卡片。 */
internal data class ReplyCard(
    val name: String, val date: String, val likes: Int, val body: String,
    val avatar: String?, val video: Video?, val colors: CardColors,
    val emotes: List<Emote> = emptyList(), val pictures: List<String> = emptyList(),
    val comment: DeepLinkRoute.Target.VideoComment? = null,
    val replies: ReplyCount? = null
) {
    /** 服务端 rcount 是回复条数，不是去重后的用户人数。楼中楼只能展示已知的整楼总数。 */
    data class ReplyCount(val count: Int, val entireThread: Boolean = false) {
        fun label(): String? = count.takeIf { it >= 0 }?.let {
            if (entireThread) "楼层共 $it 条回复" else "$it 条回复"
        }
    }

    data class Emote(val name: String, val url: String, val size: Int)

    data class Video(val aid: Long, val title: String?, val cover: String?) {
        init { require(aid > 0) }
        val url get() = "https://www.bilibili.com/video/av$aid/"
    }

    companion object {
        fun videoFor(isVideo: Boolean, oid: Long, commentOid: Long, info: Video?): Video? {
            if (!isVideo || oid <= 0 || (commentOid > 0 && commentOid != oid)) return null
            return info?.takeIf { it.aid == oid } ?: Video(oid, null, null)
        }
    }

    /** Android 画布与离线出图测试共享坐标、断行、二维码和所有文案。 */
    interface Page {
        fun width(text: String, size: Int, bold: Boolean): Float
        fun start(height: Int)
        fun box(x: Int, y: Int, w: Int, h: Int, radius: Int, color: Int)
        fun text(value: String, x: Int, baseline: Int, size: Int, color: Int, bold: Boolean = false)
        fun logo(x: Int, y: Int, side: Int)
        fun image(avatar: Boolean, x: Int, y: Int, w: Int, h: Int, radius: Int): Boolean
        fun hasEmote(url: String): Boolean = false
        fun asset(url: String, emote: Boolean, x: Int, y: Int, w: Int, h: Int): Boolean = false
        fun missingImage(): String = "图片加载失败"
    }

    class TooLong : Exception()

    // 按字符边界换行，保留正文和显式换行。超出安全画布时拒绝输出残缺的图。
    private fun lines(page: Page, size: Int): List<String> {
        val rows = mutableListOf<String>()
        val it = BreakIterator.getCharacterInstance(Locale.CHINA)
        for (line in body.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            it.setText(line)
            var start = 0
            var last = 0
            var end = it.next()
            while (end != BreakIterator.DONE) {
                if (last > start && page.width(line.substring(start, end), size, false) > 894) {
                    rows.add(line.substring(start, last))
                    start = last
                }
                last = end
                end = it.next()
            }
            rows.add(line.substring(start))
        }
        return rows
    }

    private data class Run(val text: String, val emote: Emote? = null)
    private data class Row(val runs: List<Run>, val height: Int)

    private fun emoteSide(emote: Emote, size: Int) = size * emote.size.coerceIn(1, 2)

    // 表情作为不可拆分的行内元素。加载失败时保留原文字并使用正常换行。
    private fun richRows(page: Page, size: Int): List<Row> {
        val available = emotes.filter { it.name.isNotEmpty() && page.hasEmote(it.url) }
            .distinctBy { it.name }.sortedByDescending { it.name.length }
        if (available.isEmpty()) return lines(page, size).map { Row(listOf(Run(it)), size + 17) }
        val result = mutableListOf<Row>()
        val source = body.replace("\r\n", "\n").replace('\r', '\n')
        for (line in source.split('\n')) {
            val iterator = BreakIterator.getCharacterInstance(Locale.CHINA).apply { setText(line) }
            val runs = mutableListOf<Run>()
            var width = 0f
            var rowHeight = size + 17
            var text = ""
            fun flushText() {
                if (text.isNotEmpty()) {
                    runs.add(Run(text))
                    width += page.width(text, size, false)
                    text = ""
                }
            }
            fun finish() {
                flushText()
                result.add(Row(runs.toList(), rowHeight))
                runs.clear()
                width = 0f
                rowHeight = size + 17
            }
            var pos = 0
            while (pos < line.length) {
                val emoji = available.firstOrNull { line.startsWith(it.name, pos) }
                if (emoji != null) {
                    flushText()
                    val side = emoteSide(emoji, size)
                    if (runs.isNotEmpty() && width + side > 894) finish()
                    runs.add(Run(emoji.name, emoji))
                    width += side
                    rowHeight = maxOf(rowHeight, side + 17)
                    pos += emoji.name.length
                } else {
                    val end = iterator.following(pos).takeIf { it != BreakIterator.DONE } ?: line.length
                    val next = line.substring(pos, end)
                    if ((runs.isNotEmpty() || text.isNotEmpty()) &&
                        width + page.width(text + next, size, false) > 894) finish()
                    text += next
                    pos = end
                }
            }
            finish()
        }
        return result
    }

    fun draw(p: Page) {
        if (body.length > 4096) throw TooLong()
        val ink = colors.ink
        val grey = colors.muted
        val accent = colors.accent
        fun short(value: String, size: Int, max: Int): String {
            val s = value.replace('\n', ' ').replace('\r', ' ')
            if (p.width(s, size, true) <= max) return s
            val breaks = BreakIterator.getCharacterInstance(Locale.CHINA)
            breaks.setText(s)
            var end = breaks.first()
            while (true) {
                val next = breaks.next()
                if (next == BreakIterator.DONE || p.width(s.substring(0, next) + "…", size, true) > max)
                    return s.substring(0, end) + "…"
                end = next
            }
        }

        var size = 47
        var rows = richRows(p, size)
        val extra = if (video == null) 0 else 296
        if (pictures.size > 9) throw TooLong()
        val imageColumns = imageColumns(pictures.size)
        val (imageWidth, imageHeight) = imageSlotSize(pictures.size)
        val galleryHeight = if (pictures.isEmpty()) 0 else
            ((pictures.size + imageColumns - 1) / imageColumns) * (imageHeight + 12) + 20
        fun contentHeight() = rows.sumOf { it.height } + galleryHeight
        fun height() = maxOf(1080, 464 + extra + contentHeight())
        if (height() > 3200) {
            size = 34
            rows = richRows(p, size)
        }
        val h = height()
        if (h > 3200) throw TooLong()
        p.start(h)
        p.logo(61, 38, 68)
        p.text("RE：哔哩终端", 145, 86, 38, ink, true)
        val roles = colors.strict
        if (roles == null) {
            p.text("评论分享", 862, 84, 34, grey)
        } else {
            p.box(816, 36, 188, 72, 36, roles.primaryContainer)
            p.text("评论分享", 850, 83, 30, roles.onPrimaryContainer, true)
        }
        p.box(44, 136, 992, h - 180, if (roles == null) 48 else 60, colors.paper)
        if (!p.image(true, 92, 186, 104, 104, 52)) {
            p.box(92, 186, 104, 104, 52, colors.tint)
            p.text("评", 121, 254, 46, roles?.onPrimaryContainer ?: accent, true)
        }
        p.text(short(name, 39, 605), 220, 230, 39, ink, true)
        p.text(date, 220, 274, 28, grey)
        if (roles == null) p.text("“", 830, 305, 146, colors.tint, true)
        val bottom = h - 76 - extra
        val first = 369 + (bottom - 438 - contentHeight()).coerceAtLeast(0) / 2
        var baseline = first
        rows.forEach { row ->
            var x = 92f
            val lineBaseline = baseline + row.height - size - 17
            row.runs.forEach { run ->
                val emote = run.emote
                if (emote == null) {
                    p.text(run.text, x.toInt(), lineBaseline, size, ink)
                    x += p.width(run.text, size, false)
                } else {
                    val side = emoteSide(emote, size)
                    if (!p.asset(emote.url, true, x.toInt(), lineBaseline - side + 5, side, side)) {
                        p.text("…", x.toInt(), lineBaseline, size, grey)
                    }
                    x += side
                }
            }
            baseline += row.height
        }
        pictures.forEachIndexed { i, url ->
            val x = 92 + (i % imageColumns) * (imageWidth + 12)
            val y = baseline - size + 4 + (i / imageColumns) * (imageHeight + 12)
            p.box(x, y, imageWidth, imageHeight, 18, colors.panel)
            if (!p.asset(url, false, x, y, imageWidth, imageHeight)) {
                p.text(p.missingImage(), x + 14, y + imageHeight / 2, 26, grey)
            }
        }
        val likeLabel = "♥  ${likes.coerceAtLeast(0)} 人赞过"
        val replyLabel = replies?.label()
        var metricSize = 32
        // 两个超大计数也要留白，不让回复数与点赞数重叠或挤进二维码。
        if (replyLabel != null) {
            while (metricSize > 20 &&
                p.width(likeLabel, metricSize, true) + p.width(replyLabel, metricSize, true) + 32 > 892) {
                metricSize -= 2
            }
        }
        p.text(likeLabel, 94, bottom - 20, metricSize, accent, true)
        if (replyLabel != null) {
            val right = 986 - kotlin.math.ceil(p.width(replyLabel, metricSize, true)).toInt()
            p.text(replyLabel, right, bottom - 20, metricSize, accent, true)
        }
        val v = video ?: return
        p.box(76, bottom, 928, 280, if (roles == null) 31 else 36, colors.panel)
        val cover = p.image(false, 100, bottom + 50, 320, 180, 16)
        val left = if (cover) 444 else 112
        p.text("原视频", left, bottom + 70, 29, grey)
        val title = v.title?.takeIf { it.isNotBlank() } ?: "av${v.aid}"
        val titleLine = short(title, 34, 728 - left)
        if (titleLine == title) {
            p.text(titleLine, left, bottom + 138, 34, ink, true)
        } else {
            val firstLine = titleLine.removeSuffix("…")
            p.text(firstLine, left, bottom + 120, 34, ink, true)
            p.text(short(title.drop(firstLine.length), 34, 728 - left), left, bottom + 163, 34, ink, true)
        }
        val target = comment?.takeIf { it.aid == v.aid }
        p.text(if (target != null) "使用哔哩终端扫码查看评论" else "使用哔哩终端扫码观看原视频",
            left, bottom + 210, if (cover) 22 else 30, grey)
        val qr = QRCodeWriter().encode(target?.url ?: v.url, BarcodeFormat.QR_CODE, 246, 246, mapOf(
            EncodeHintType.MARGIN to 4, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.Q
        ))
        p.box(741, bottom + 17, 246, 246, 0, 0xffffff)
        for (y in 0 until qr.height) {
            var x = 0
            while (x < qr.width) {
                val start = x
                while (x < qr.width && qr[x, y]) x++
                if (x > start) p.box(741 + start, bottom + 17 + y, x - start, 1, 0, 0x000000)
                x++
            }
        }
    }

    companion object {
        fun imageColumns(count: Int): Int = when (count) {
            1 -> 1
            2 -> 2
            else -> 3
        }

        /** 单张附图在卡片中的绘制尺寸（px）；Glide 解码按此取值以控制手表端内存峰值。 */
        fun imageSlotSize(count: Int): Pair<Int, Int> {
            val cols = imageColumns(count)
            val width = (894 - (cols - 1) * 12) / cols
            val height = if (cols == 1) 380 else 230
            return width to height
        }
    }
}

/** 输出固定为不透明色，避免透明主题在接收应用中失去对比。 */
internal class CardColors @JvmOverloads constructor(
    primary: Int, secondary: Int, background: Int, light: Boolean, val strict: StrictCardRoles? = null
) {
    private fun mix(a: Int, b: Int, percent: Int): Int {
        fun channel(shift: Int) = (((a ushr shift and 255) * (100 - percent) +
            (b ushr shift and 255) * percent) / 100) shl shift
        return channel(16) or channel(8) or channel(0)
    }

    val paper = strict?.container ?: if (light) 0xffffff else mix(0x15151c, background, 40)
    val ink = strict?.onSurface ?: if (light) 0x202233 else 0xf7f7fc
    val muted = strict?.onSurfaceVariant ?: mix(ink, paper, 31)
    val tint = strict?.primaryContainer ?: mix(paper, primary, 23)
    val panel = strict?.high ?: mix(paper, secondary, 9)
    val start = strict?.surface ?: mix(paper, primary, if (light) 25 else 34)
    val end = strict?.surface ?: mix(paper, secondary, if (light) 13 else 18)
    val accent = strict?.primary ?: mix(primary, ink, if (light) 35 else 42)
}

internal data class StrictCardRoles(
    val surface: Int,
    val container: Int,
    val high: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val primary: Int,
    val primaryContainer: Int,
    val onPrimaryContainer: Int
)
