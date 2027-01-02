package com.RobinNotBad.BiliClient.activity.reply

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.text.BreakIterator
import java.util.Locale

/** 只传公开字段。禁止把带属地的 pubTime、原始 Intent、请求 URL 拼入卡片。 */
internal data class ReplyCard(
    val name: String, val date: String, val likes: Int, val body: String,
    val avatar: String?, val video: Video?, val colors: CardColors
) {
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
        var rows = lines(p, size)
        val extra = if (video == null) 0 else 296
        fun height() = maxOf(1080, 464 + extra + rows.size * (size + 17))
        if (height() > 3200) {
            size = 34
            rows = lines(p, size)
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
        val first = 369 + (bottom - 438 - rows.size * (size + 17)).coerceAtLeast(0) / 2
        rows.forEachIndexed { i, line -> p.text(line, 92, first + i * (size + 17), size, ink) }
        p.text("♥  ${likes.coerceAtLeast(0)} 人赞过", 94, bottom - 20, 32, accent, true)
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
        p.text("使用哔哩终端扫码观看原视频", left, bottom + 210, if (cover) 22 else 30, grey)
        val qr = QRCodeWriter().encode(v.url, BarcodeFormat.QR_CODE, 246, 246, mapOf(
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
