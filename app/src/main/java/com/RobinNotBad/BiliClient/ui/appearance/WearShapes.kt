package com.RobinNotBad.BiliClient.ui.appearance

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import com.RobinNotBad.BiliClient.R
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.R as MaterialR
import kotlin.math.roundToInt

/** 供动态创建的控件使用；颜色从当前主题的 M3 角色解析（跟随所选主题 / 莫奈取色）。 */
internal object WearShapes {
    fun pill(fill: Int) = GradientDrawable().apply {
        cornerRadius = 10000f
        setColor(fill)
    }

    fun action(fill: Int, pressed: Int) = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), pill(pressed))
        addState(intArrayOf(android.R.attr.state_focused), pill(pressed))
        addState(intArrayOf(), pill(fill))
    }

    /** 轨道可见尺寸始终为 36×22dp，开启圆点直径 26dp，上下各突出 2dp。 */
    fun toggle(control: MaterialSwitch) {
        val context = control.context
        val primary = ThemeAttrs.color(context, MaterialR.attr.colorPrimary)
        val onPrimary = ThemeAttrs.color(context, MaterialR.attr.colorOnPrimary)
        val primaryContainer = ThemeAttrs.color(context, MaterialR.attr.colorPrimaryContainer)
        val card = ThemeAttrs.color(context, MaterialR.attr.colorSurfaceContainer)
        val textSecondary = ThemeAttrs.color(context, MaterialR.attr.colorOnSurfaceVariant)
        val border = ThemeAttrs.color(context, MaterialR.attr.colorOutline)
        val ripple = ThemeAttrs.color(context, MaterialR.attr.colorControlHighlight)
        val density = control.resources.displayMetrics.density
        fun px(dp: Int) = (density * dp).roundToInt()
        fun alpha(color: Int, a: Int) = (a shl 24) or (color and 0x00FFFFFF)
        val checked = intArrayOf(android.R.attr.state_checked)
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled, android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_enabled),
            checked,
            intArrayOf()
        )
        fun tint(on: Int, off: Int, disabledOn: Int, disabledOff: Int) =
            ColorStateList(states, intArrayOf(disabledOn, disabledOff, on, off))

        // SwitchCompat 会把轨道和圆点拉到同一高度。外框始终占 40×26dp，
        // 内缩只改变绘制区域，避免 Drawable 的状态改变测量宽高和滑动距离。
        fun framed(width: Int, insetDp: Int, shape: GradientDrawable): LayerDrawable {
            val frame = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                setSize(px(width), px(26))
            }
            val inset = px(insetDp)
            return LayerDrawable(arrayOf(frame, shape)).apply {
                setLayerInset(1, inset, inset, inset, inset)
            }
        }
        control.splitTrack = false
        control.trackDrawable = framed(40, 2, pill(Color.WHITE))
        control.trackDecorationDrawable = framed(40, 2, pill(Color.TRANSPARENT).apply {
            setStroke(px(2), Color.WHITE)
        })
        control.thumbDrawable = StateListDrawable().apply {
            addState(checked, framed(26, 0, pill(Color.WHITE)))
            addState(intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed), framed(26, 3, pill(Color.WHITE)))
            addState(intArrayOf(), framed(26, 6, pill(Color.WHITE)))
        }
        // MaterialSwitch 的默认样式只提供图标颜色，必须显式提供对勾。它会按拖动进度插值着色。
        control.thumbIconSize = px(16)
        control.setThumbIconResource(R.drawable.ic_player_v2_check)
        val muted = alpha(textSecondary, 0x1F)
        val disabledThumb = alpha(textSecondary, 0x61)
        control.trackTintList = tint(primaryContainer, card, muted, Color.TRANSPARENT)
        control.thumbTintList = tint(primary, textSecondary, disabledThumb, disabledThumb)
        control.trackDecorationTintList = tint(primary, border, muted, disabledThumb)
        control.thumbIconTintList = tint(onPrimary, Color.TRANSPARENT, Color.BLACK, Color.TRANSPARENT)

        control.minHeight = control.resources.getDimensionPixelSize(R.dimen.strict_button_height)
        control.setTextSize(TypedValue.COMPLEX_UNIT_PX, control.resources.getDimension(R.dimen.strict_label_medium))
        control.background = StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), pill(Color.TRANSPARENT))
            addState(intArrayOf(android.R.attr.state_pressed), pill(ripple))
            addState(intArrayOf(android.R.attr.state_focused), pill(ripple).apply {
                setStroke(px(2), primary)
            })
            addState(intArrayOf(), pill(Color.TRANSPARENT))
        }
    }

    fun search(input: EditText, vararg suggestions: View) {
        if (!UiStyle.isStrict()) return
        val context = input.context
        val primary = ThemeAttrs.color(context, MaterialR.attr.colorPrimary)
        val onSurface = ThemeAttrs.color(context, MaterialR.attr.colorOnSurface)
        val onSurfaceVariant = ThemeAttrs.color(context, MaterialR.attr.colorOnSurfaceVariant)
        val surface = ThemeAttrs.color(context, MaterialR.attr.colorSurfaceContainer)
        val res = input.resources
        val edge = res.getDimensionPixelSize(R.dimen.space_md)
        val start = maxOf(input.paddingStart, edge)
        val end = maxOf(input.paddingEnd, edge)
        val fill = if (UiStyle.isLiquid()) {
            AppCompatResources.getColorStateList(context, R.color.liquid_container).defaultColor
        } else surface
        input.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), pill(fill).apply {
                setStroke(res.displayMetrics.density.toInt().coerceAtLeast(1), primary)
            })
            addState(intArrayOf(), pill(fill))
        }
        input.setPaddingRelative(start, input.paddingTop, end, input.paddingBottom)
        input.minHeight = res.getDimensionPixelSize(R.dimen.strict_button_height)
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.strict_body_medium))
        input.setTextColor(onSurface)
        input.setHintTextColor(onSurfaceVariant)
        for (panel in suggestions) {
            panel.background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = res.getDimension(R.dimen.strict_corner_large)
            }
        }
    }
}
