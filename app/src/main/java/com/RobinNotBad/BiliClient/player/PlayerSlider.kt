package com.RobinNotBad.BiliClient.player

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.widget.SeekBar
import androidx.core.graphics.ColorUtils
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.WearShapes
import com.google.android.material.R as MaterialR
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
    // 颜色全部取当前主题的 M3 角色：严格档跟随所选主题，莫奈开启时跟随系统动态色。
    private val primary = ThemeAttrs.color(bar.context, MaterialR.attr.colorPrimary)
    private val onPrimary = ThemeAttrs.color(bar.context, MaterialR.attr.colorOnPrimary)
    private val onSurface = ThemeAttrs.color(bar.context, MaterialR.attr.colorOnSurface)
    private val outline = ThemeAttrs.color(bar.context, MaterialR.attr.colorOutline)
    private val ripple = ThemeAttrs.color(bar.context, MaterialR.attr.colorControlHighlight)
    private val surface = ThemeAttrs.color(bar.context, MaterialR.attr.colorSurfaceContainer)
    private val secondary = ThemeAttrs.color(bar.context, MaterialR.attr.colorSecondaryContainer)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    companion object {
        fun applyTo(bar: SeekBar) {
            val slider = PlayerSlider(bar)
            val res = bar.resources
            val height = when {
                !slider.video -> res.getDimensionPixelSize(R.dimen.strict_button_height)
                else -> {
                    val dimenHeight = res.getDimensionPixelSize(R.dimen.strict_player_slider_height)
                    if (res.configuration.screenHeightDp < 220) {
                        min(dimenHeight, (22f * slider.density).roundToInt())
                    } else {
                        dimenHeight
                    }
                }
            }
            bar.layoutParams = bar.layoutParams.apply { this.height = height }
            // API 21 起 SeekBar 默认 splitTrack=true：系统会按光标位置裁剪进度图（两边各让出一段），
            // 自绘的抓手 / 轨道会被切掉一截。轨道与抓手是一张图，必须关掉。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) bar.splitTrack = false
            bar.contentDescription = res.getString(when {
                slider.video -> R.string.setting_player_ui_label_progress
                slider.speed -> R.string.text_activityplayer_07
                else -> R.string.text_activityplayer_09
            })
            if (!slider.video) {
                bar.background = WearShapes.pill(slider.surface)
                val edge = res.getDimensionPixelSize(R.dimen.strict_padding_horizontal)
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
        val active = if (enabled) primary else ColorUtils.setAlphaComponent(onSurface, 97)
        val inactive = if (enabled) secondary else ColorUtils.setAlphaComponent(onSurface, 31)
        val progressX = width * (bar.progress.toFloat() / bar.max)
        val handleRadius = (if (pressed) 1f else if (video) 1.5f else 2f) * density
        val gap = handleRadius + (if (video) 2f else 4f) * density
        val trackRadius = (if (video) 2f else 8f) * density
        val start = -trackRadius
        val end = width + trackRadius
        val rightStart = progressX + gap

        segment(canvas, start, progressX - gap, center, trackRadius, active)
        segment(canvas, rightStart, end, center, trackRadius, inactive)
        if (video && enabled && bar.secondaryProgress > bar.progress) {
            val buffered = width * (bar.secondaryProgress.toFloat() / bar.max)
            segment(canvas, rightStart, buffered + trackRadius, center, trackRadius, outline)
        }

        if (enabled) {
            val steps = if (speed) bar.max else 1
            for (index in 0..steps) {
                val x = width * (index.toFloat() / steps)
                if (abs(x - progressX) < gap + 2f * density) continue
                paint.color = if (x < progressX) onPrimary else active
                canvas.drawCircle(x, center, 2f * density, paint)
            }
        }

        if (pressed || bar.isFocused && enabled) {
            paint.color = ripple
            val rippleRadius = (if (video) 6f else 20f) * density
            canvas.drawCircle(progressX, center, min(center, rippleRadius), paint)
        }
        val handleHeight = min(height - 4f * density, (if (video) 9f else 44f) * density)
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
