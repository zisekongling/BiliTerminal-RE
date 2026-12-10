package com.RobinNotBad.BiliClient.ui.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * 手表听歌页氛围背景：
 * - 常规模式：将缩小模糊后的封面图铺满底图 + 顶底 OLED 暗色渐晕 + 封面提取主色柔光，呈现高级流光沉浸感；
 * - 省电模式：纯黑 OLED 底色，零光晕绘制开销，手表最省电。
 */
class AudioAmbientBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var accentColor: Int = Color.parseColor("#FF2A2044")
    private var powerSave: Boolean = false
    private var softBackdrop: Bitmap? = null
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dstRect = RectF()
    private var lastW = 0
    private var lastH = 0

    fun setPowerSaveMode(enabled: Boolean) {
        if (powerSave != enabled) {
            powerSave = enabled
            invalidate()
        }
    }

    /** 设置封面图：内部降采样到 24×24 小图再双线性放大绘制，零 RenderScript 依赖且在 API 19 上瞬时实现柔焦效果。 */
    fun setBackdropBitmap(source: Bitmap?) {
        softBackdrop = if (source == null || source.isRecycled) {
            null
        } else {
            try {
                Bitmap.createScaledBitmap(source, 24, 24, true)
            } catch (_: Throwable) {
                null
            }
        }
        invalidate()
    }

    fun setAccentColor(color: Int) {
        val darkTinted = Color.argb(
            200,
            (Color.red(color) * 0.48f).toInt().coerceIn(14, 150),
            (Color.green(color) * 0.48f).toInt().coerceIn(14, 150),
            (Color.blue(color) * 0.48f).toInt().coerceIn(22, 165)
        )
        if (accentColor != darkTinted) {
            accentColor = darkTinted
            rebuildShaders(width, height)
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
    }

    private fun rebuildShaders(w: Int, h: Int) {
        lastW = w
        lastH = h
        if (w <= 0 || h <= 0) return
        val r = max(w, h) * 0.78f
        glowPaint.shader = RadialGradient(
            w * 0.5f,
            h * 0.34f,
            r,
            intArrayOf(accentColor, Color.argb(120, 12, 14, 24), Color.parseColor("#FF08090F")),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        scrimPaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(Color.argb(165, 6, 8, 14), Color.argb(125, 8, 10, 18), Color.argb(215, 5, 6, 11)),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (powerSave) {
            canvas.drawColor(Color.BLACK)
            return
        }
        if (width != lastW || height != lastH) {
            rebuildShaders(width, height)
        }
        canvas.drawColor(Color.parseColor("#FF08090F"))
        val bmp = softBackdrop
        if (bmp != null && !bmp.isRecycled) {
            dstRect.set(0f, 0f, width.toFloat(), height.toFloat())
            bitmapPaint.alpha = 155
            canvas.drawBitmap(bmp, null, dstRect, bitmapPaint)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrimPaint)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)
        }
    }
}
