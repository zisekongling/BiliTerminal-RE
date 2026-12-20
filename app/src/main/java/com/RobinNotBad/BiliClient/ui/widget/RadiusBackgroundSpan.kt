package com.RobinNotBad.BiliClient.ui.widget

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.style.ReplacementSpan
import kotlin.math.max

/**
 * 给一段文字加圆角底色（标题前的「广告 / 含广告」胶囊等）。
 *
 * [label] 是自备的胶囊明文：给了就只用它测宽和绘制，不再读框架回传的 text[start, end)。
 * 原因见 [resolveRadiusSpanLabel]。
 */
class RadiusBackgroundSpan(
    private val margin: Int,
    private val radius: Int,
    private val textColor: Int,
    private val bgColor: Int,
    private val maxHeight: Int = Integer.MAX_VALUE,
    private val label: String? = null
) : ReplacementSpan() {

    override fun getSize(
        paint: Paint,
        text: CharSequence,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?
    ): Int {
        val newPaint = getCustomTextPaint(paint)
        val drawn = resolveRadiusSpanLabel(label, text, start, end)
        return newPaint.measureText(drawn).toInt() + margin * 2
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint
    ) {
        val newPaint = getCustomTextPaint(paint)
        val drawn = resolveRadiusSpanLabel(label, text, start, end)

        val textWidth = newPaint.measureText(drawn).toInt()

        val rect = RectF()
        val adjustedTop = if (bottom - top > maxHeight) max(bottom - maxHeight, 0) else top
        rect.top = (adjustedTop + margin).toFloat()
        rect.bottom = (bottom - margin).toFloat()
        rect.left = (x + margin)
        rect.right = rect.left + textWidth + margin
        paint.color = bgColor
        canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)

        newPaint.color = textColor
        val fontMetrics = newPaint.fontMetrics
        val offsetX = ((rect.right - rect.left - textWidth) / 2).toInt() + margin
        val offsetY = ((y + fontMetrics.ascent + y + fontMetrics.descent) / 2 - (adjustedTop + bottom) / 2).toInt()
        // 用 String 重载绘制，不走 drawText(CharSequence, start, end, …)
        canvas.drawText(drawn, x + offsetX, y - offsetY.toFloat(), newPaint)
    }

    private fun getCustomTextPaint(srcPaint: Paint): TextPaint {
        return TextPaint(srcPaint)
    }
}

/**
 * 决定 [RadiusBackgroundSpan] 真正要测量、绘制的文字：有自备明文 [label] 就用它，
 * 否则才取框架回传的 text[start, end)。
 *
 * 背景：反馈 #632（小天才 Z5A，Android 7.1.1 / SDK 25）播放页顶栏标题前的胶囊整段被画成
 * 一个一个虚线框，框里写着「OBJ」——那是系统字库对 U+FFFC（对象替换字符）的兜底字形。
 * `" 含广告 "` 5 个字符正好变成 5 个框（旧标签 `" 广告 "` 是 4 个框），说明 ReplacementSpan
 * 区间里的字符是逐个被换成 U+FFFC 的，不是「广告」二字缺字：同一枚 span 在视频详情页的普通
 * TextView 上显示正常，纯 AOSP 7.1.1 的 TextLine 也不会把 U+FFFC 传给 ReplacementSpan.draw。
 * 这是该机 ROM 在播放页跑马灯（MarqueeTextView）路径上的框架差异，拿不到 ROM 源码可改，
 * 所以在 span 里自备一份明文、并用 String 重载直接绘制，绕开框架回传的那份字符。
 */
internal fun resolveRadiusSpanLabel(label: String?, text: CharSequence, start: Int, end: Int): String =
    label ?: text.subSequence(start, end).toString()
