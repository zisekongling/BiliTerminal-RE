package com.RobinNotBad.BiliClient.player

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.widget.SeekBar
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 播放器共用的 M3 滑块。保留原生 SeekBar 的值域、按键、读屏、触摸和回调。
 * 轨道和抓手由同一张图绘制，给抓手两侧留空；倍速按离散档位打点，视频叠加缓冲。
 * 尺寸取自 AndroidX Material 3 SliderTokens，视频底栏在小表盘上按可用高度收紧。
 */
internal class PlayerSlider private constructor(private val bar: SeekBar) : Drawable() {
    private val video = bar.id == R.id.videoprogress
    private val speed = bar.id == R.id.seekbar_speed
    private val density = bar.resources.displayMetrics.density
    private val colors = ColorScheme.WearStrict
    private val secondary = ContextCompat.getColor(bar.context, R.color.strict_secondary_container)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    companion object {
        fun applyTo(bar: SeekBar) {
            val slider = PlayerSlider(bar)
            val res = bar.resources
            val touch = res.getDimensionPixelSize(R.dimen.touch_min)
            // 小屏保留一行侧栏的空间。弹层独占一屏，可以使用完整的 52dp 控件。
            val height = when {
                !slider.video -> res.getDimensionPixelSize(R.dimen.strict_button_height)
                res.configuration.screenHeightDp < 220 -> (32f * slider.density).roundToInt()
                else -> touch
            }
            bar.layoutParams = bar.layoutParams.apply { this.height = height }
            bar.contentDescription = res.getString(when {
                slider.video -> R.string.setting_player_ui_label_progress
                slider.speed -> R.string.text_activityplayer_07
                else -> R.string.text_activityplayer_09
            })
            if (!slider.video) {
                bar.background = WearShapes.pill(slider.colors.CARD)
                val edge = res.getDimensionPixelSize(R.dimen.space_lg)
                bar.setPadding(edge, 0, edge, 0)
            }
            // 保留透明抓手，系统会继续在进度变化时更新其位置及无障碍、手势排除区域。
            val width = res.getDimensionPixelSize(R.dimen.space_xs)
            bar.thumb = GradientDrawable().apply {
                setSize(width, min(height, (44f * slider.density).roundToInt()))
                setColor(Color.TRANSPARENT)
            }
            bar.thumbOffset = width / 2
            bar.progressDrawable = slider
        }
    }

    override fun draw(canvas: Canvas) {
        // ProgressBar 已把画布平移到内边距内。直接读 SeekBar，避免缓冲覆盖主进度的 level。
        val width = (bar.width - bar.paddingLeft - bar.paddingRight).toFloat()
        val height = (bar.height - bar.paddingTop - bar.paddingBottom).toFloat()
        if (width <= 0f || height <= 0f || bar.max <= 0) return
        val center = height / 2f
        val enabled = bar.isEnabled
        val pressed = enabled && bar.isPressed
        val active = if (enabled) colors.PRIMARY else ColorUtils.setAlphaComponent(colors.ON_SURFACE, 97)
        val inactive = if (enabled) secondary else ColorUtils.setAlphaComponent(colors.ON_SURFACE, 31)
        val progressX = width * (bar.progress.toFloat() / bar.max)
        val handleRadius = (if (pressed) 1f else 2f) * density
        val gap = handleRadius + 4f * density
        val trackRadius = (if (video) 3f else 8f) * density
        val start = -trackRadius
        val end = width + trackRadius
        val rightStart = progressX + gap

        segment(canvas, start, progressX - gap, center, trackRadius, active)
        segment(canvas, rightStart, end, center, trackRadius, inactive)
        if (video && enabled && bar.secondaryProgress > bar.progress) {
            val buffered = width * (bar.secondaryProgress.toFloat() / bar.max)
            segment(canvas, rightStart, buffered + trackRadius, center, trackRadius, colors.BORDER)
        }

        if (enabled) {
            val steps = if (speed) bar.max else 1
            for (index in 0..steps) {
                val x = width * (index.toFloat() / steps)
                if (abs(x - progressX) < gap + 2f * density) continue
                paint.color = if (x < progressX) colors.ON_PRIMARY else active
                canvas.drawCircle(x, center, 2f * density, paint)
            }
        }

        if (pressed || bar.isFocused && enabled) {
            paint.color = colors.RIPPLE
            canvas.drawCircle(progressX, center, min(center, 20f * density), paint)
        }
        val handleHeight = min(height - 4f * density, (if (video) 24f else 44f) * density)
        segment(canvas, progressX - handleRadius, progressX + handleRadius, center, handleHeight / 2f, active)
    }

    private fun segment(canvas: Canvas, left: Float, right: Float, center: Float, halfHeight: Float, color: Int) {
        if (right <= left || halfHeight <= 0f) return
        val radius = min(halfHeight, (right - left) / 2f)
        rect.set(left, center - halfHeight, right, center + halfHeight)
        paint.color = color
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean = true

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    // 禁用透明度由各颜色角色分别控制，跳过系统对整条进度图的二次降亮。
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
