package com.RobinNotBad.BiliClient.util.view

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.EditText
import androidx.core.view.ViewCompat
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors

/** 搜索栏直接从所在页面取色，API 19 也能显示当前主题的输入焦点与结果浮层。 */
object SearchFieldStyle {
    fun apply(input: EditText) {
        val fill = MaterialColors.getColor(input, MaterialR.attr.colorSurfaceContainerHigh)
        val primary = MaterialColors.getColor(input, MaterialR.attr.colorPrimary)
        val stroke = input.resources.displayMetrics.density.toInt().coerceAtLeast(1)
        val radius = input.resources.getDimension(com.RobinNotBad.BiliClient.R.dimen.search_field_radius)
        val focused = surface(fill, radius).apply { setStroke(stroke, primary) }
        // 原生输入框的背景染色会盖掉色调层，排序图标的留白和搜索键的触控区域由布局控制。
        ViewCompat.setBackgroundTintList(input, null)
        input.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), surface(fill, radius))
        }
        input.setTextColor(MaterialColors.getColor(input, MaterialR.attr.colorOnSurface))
        input.setHintTextColor(MaterialColors.getColor(input, MaterialR.attr.colorOnSurfaceVariant))
    }

    fun applyResults(view: View) {
        val fill = MaterialColors.getColor(view, MaterialR.attr.colorSurfaceContainerHigh)
        view.background = surface(fill, CornerStyle.radiusPx(view.context))
    }

    private fun surface(fill: Int, radius: Float) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
    }
}
