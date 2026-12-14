package com.RobinNotBad.BiliClient.ui.audio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 手表听歌页流光封面氛围背景（纯矢量着色器渲染，彻底摒弃低分辨率柔焦位图）：
 * - 常规模式：提取封面主色与副色绘制双层弥散流光，播放时沿柔和轨道缓缓流动，视觉干净通透；
 * - 省电模式：纯黑 OLED 底色，停止一切动画与着色器绘制，手表最省电。
 */
class AudioAmbientBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var primaryGlowColor: Int = Color.argb(190, 62, 46, 118)
    private var secondaryGlowColor: Int = Color.argb(145, 34, 72, 128)
    private var powerSave: Boolean = false
    private var flowPlaying: Boolean = false

    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var lastW = 0
    private var lastH = 0

    /** 流光相位角 `[0, 2π)`；仅做轻量 translate，不每帧重建 Shader，零 GC 压力。 */
    private var flowPhase: Float = 0f
    private var flowAnimator: ValueAnimator? = null

    fun setPowerSaveMode(enabled: Boolean) {
        if (powerSave != enabled) {
            powerSave = enabled
            updateFlowAnimator()
            invalidate()
        }
    }

    /** 控制流光是否缓慢呼吸流动（暂停/后台/省电时自动停住）。 */
    fun setFlowActive(active: Boolean) {
        if (flowPlaying != active) {
            flowPlaying = active
            updateFlowAnimator()
        }
    }

    /** 设置从封面提取的主色与副色，自动压暗至适合 OLED 深底高对比度的流光色。 */
    fun setFlowColors(primary: Int, secondary: Int = primary) {
        val p = Color.argb(
            195,
            (Color.red(primary) * 0.56f).toInt().coerceIn(22, 165),
            (Color.green(primary) * 0.56f).toInt().coerceIn(20, 155),
            (Color.blue(primary) * 0.56f).toInt().coerceIn(30, 180)
        )
        val s = Color.argb(
            150,
            (Color.red(secondary) * 0.46f).toInt().coerceIn(18, 145),
            (Color.green(secondary) * 0.46f).toInt().coerceIn(18, 140),
            (Color.blue(secondary) * 0.46f).toInt().coerceIn(26, 165)
        )
        if (primaryGlowColor != p || secondaryGlowColor != s) {
            primaryGlowColor = p
            secondaryGlowColor = s
            rebuildShaders(width, height)
            invalidate()
        }
    }

    fun setAccentColor(color: Int) {
        // 单色入口：副色自动做轻微色相偏转，保持双光斑层次
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + 38f) % 360f
        hsv[1] = (hsv[1] * 0.85f).coerceIn(0.25f, 0.9f)
        setFlowColors(color, Color.HSVToColor(hsv))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateFlowAnimator()
    }

    override fun onDetachedFromWindow() {
        stopFlowAnimator()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders(w, h)
    }

    private fun updateFlowAnimator() {
        if (isAttachedToWindow && flowPlaying && !powerSave) {
            startFlowAnimator()
        } else {
            stopFlowAnimator()
        }
    }

    private fun startFlowAnimator() {
        val existing = flowAnimator
        if (existing != null && existing.isRunning) return
        flowAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
            duration = 14_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                flowPhase = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopFlowAnimator() {
        flowAnimator?.cancel()
        flowAnimator = null
    }

    private fun rebuildShaders(w: Int, h: Int) {
        lastW = w
        lastH = h
        if (w <= 0 || h <= 0) return
        val r1 = max(w, h) * 0.72f
        primaryPaint.shader = RadialGradient(
            w * 0.42f,
            h * 0.28f,
            r1,
            intArrayOf(
                primaryGlowColor,
                Color.argb(65, Color.red(primaryGlowColor), Color.green(primaryGlowColor), Color.blue(primaryGlowColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        val r2 = max(w, h) * 0.68f
        secondaryPaint.shader = RadialGradient(
            w * 0.64f,
            h * 0.72f,
            r2,
            intArrayOf(
                secondaryGlowColor,
                Color.argb(45, Color.red(secondaryGlowColor), Color.green(secondaryGlowColor), Color.blue(secondaryGlowColor)),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.55f, 1f),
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

        val w = width.toFloat()
        val h = height.toFloat()
        val driftX = (cos(flowPhase.toDouble()) * w * 0.08).toFloat()
        val driftY = (sin(flowPhase.toDouble()) * h * 0.06).toFloat()

        // 主流光斑（偏左上缓缓漂移）
        canvas.save()
        canvas.translate(driftX, driftY)
        canvas.drawRect(-w * 0.2f, -h * 0.2f, w * 1.2f, h * 1.2f, primaryPaint)
        canvas.restore()

        // 副流光斑（反相位偏右下缓缓呼应）
        canvas.save()
        canvas.translate(-driftX * 0.9f, -driftY * 0.85f)
        canvas.drawRect(-w * 0.2f, -h * 0.2f, w * 1.2f, h * 1.2f, secondaryPaint)
        canvas.restore()
    }
}
