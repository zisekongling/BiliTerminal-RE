package com.RobinNotBad.BiliClient.ui.audio

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import kotlin.math.max

/**
 * 听歌页封面动态氛围光晕背景（纯 Canvas，兼容 API 19+，极低耗电）。
 *
 * 切歌时根据 [com.RobinNotBad.BiliClient.player.CoverTintPolicy] 提取的封面主色，
 * 平滑过渡顶/中部的柔和径向光晕，底色保持深邃暗调（OLED 手表更省电）。
 */
class AudioAmbientBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var accentColor: Int = DEFAULT_ACCENT
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var cachedWidth = 0
    private var cachedHeight = 0

    fun setAccentColor(targetColor: Int, animate: Boolean = true) {
        if (targetColor == accentColor) return
        animator?.cancel()
        if (!animate) {
            accentColor = targetColor
            rebuildShader()
            invalidate()
            return
        }
        val from = accentColor
        animator = ValueAnimator.ofObject(ArgbEvaluator(), from, targetColor).apply {
            duration = 420L
            addUpdateListener { anim ->
                accentColor = anim.animatedValue as Int
                rebuildShader()
                invalidate()
            }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedWidth = w
        cachedHeight = h
        rebuildShader()
    }

    private fun rebuildShader() {
        if (cachedWidth <= 0 || cachedHeight <= 0) return
        val r = max(cachedWidth, cachedHeight) * 0.78f
        val topGlow = (0x54 shl 24) or (accentColor and 0x00FFFFFF)
        val midGlow = (0x24 shl 24) or (accentColor and 0x00FFFFFF)
        val edge = 0xFF0A0B0F.toInt()
        paint.shader = RadialGradient(
            cachedWidth * 0.5f,
            cachedHeight * 0.34f,
            r,
            intArrayOf(topGlow, midGlow, edge),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF0A0B0F.toInt())
        if (paint.shader != null) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    companion object {
        const val DEFAULT_ACCENT: Int = 0xFFFB7299.toInt()
    }
}
