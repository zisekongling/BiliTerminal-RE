package com.RobinNotBad.BiliClient.ui.appearance

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import com.RobinNotBad.BiliClient.R
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.math.roundToInt

/** 供动态创建的控件使用，颜色来自严格档。API 19 的 drawable XML 无法解析主题属性。 */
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

    /** Wear SwitchButton 的 32×22dp 轨道。滑块保持 22dp 外框，选中前后的圆点分别为 12、18dp。 */
    fun toggle(control: MaterialSwitch) {
        val colors = ColorScheme.WearStrict
        val density = control.resources.displayMetrics.density
        fun px(dp: Int) = (density * dp).roundToInt()
        val checked = intArrayOf(android.R.attr.state_checked)
        fun tint(on: Int, off: Int) = ColorStateList(arrayOf(checked, intArrayOf()), intArrayOf(on, off))
        fun thumb(inset: Int) = InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            val diameter = px(22) - 2 * px(inset)
            setSize(diameter, diameter)
            setColor(Color.WHITE)
        }, px(inset))
        control.trackDrawable = pill(Color.WHITE).apply { setSize(px(32), px(22)) }
        control.trackDecorationDrawable = pill(Color.TRANSPARENT).apply {
            setSize(px(32), px(22))
            setStroke(px(2), Color.WHITE)
        }
        control.thumbDrawable = StateListDrawable().apply {
            addState(checked, thumb(2))
            addState(intArrayOf(), thumb(5))
        }
        control.trackTintList = tint(colors.PRIMARY, colors.CARD)
        control.thumbTintList = tint(colors.PRIMARY_DARK, colors.BORDER)
        control.trackDecorationTintList = tint(colors.PRIMARY, colors.BORDER)
        control.thumbIconTintList = tint(colors.PRIMARY, colors.CARD)
    }

    fun search(input: EditText, vararg suggestions: View) {
        if (!UiStyle.isStrict()) return
        val colors = ColorScheme.WearStrict
        val res = input.resources
        val edge = res.getDimensionPixelSize(R.dimen.space_md)
        val start = maxOf(input.paddingStart, edge)
        val end = maxOf(input.paddingEnd, edge)
        input.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), pill(colors.CARD).apply {
                setStroke(res.displayMetrics.density.toInt().coerceAtLeast(1), colors.PRIMARY)
            })
            addState(intArrayOf(), pill(colors.CARD))
        }
        input.setPaddingRelative(start, input.paddingTop, end, input.paddingBottom)
        input.minHeight = res.getDimensionPixelSize(R.dimen.strict_button_height)
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.strict_body_medium))
        input.setTextColor(colors.ON_SURFACE)
        input.setHintTextColor(colors.TEXT_SECONDARY)
        for (panel in suggestions) {
            panel.background = GradientDrawable().apply {
                setColor(colors.SURFACE)
                cornerRadius = res.getDimension(R.dimen.strict_corner_large)
            }
        }
    }
}
