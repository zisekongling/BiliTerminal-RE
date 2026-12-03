package com.RobinNotBad.BiliClient.player

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.CornerStyle
import com.RobinNotBad.BiliClient.ui.appearance.GlassStyle
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors

/** 播放器内的选集与字幕行共用选中色，并沿用用户选择的圆角和玻璃预设。 */
internal fun stylePlayerChoice(view: View, label: TextView, selected: Boolean) {
    if (GlassStyle.isEnabled()) {
        val colors = ColorScheme.darkColors()
        label.setTextColor(if (selected) colors.SECONDARY else colors.TEXT_PRIMARY)
        view.background = GlassStyle.choiceBackground(view.context, selected)
        return
    }

    val fill = if (selected) MaterialR.attr.colorPrimaryContainer else MaterialR.attr.colorSurfaceContainerHighest
    val foreground = if (selected) MaterialR.attr.colorOnPrimaryContainer else MaterialR.attr.colorOnSurface
    label.setTextColor(MaterialColors.getColor(view, foreground))
    view.background = GradientDrawable().apply {
        cornerRadius = CornerStyle.radiusPx(view.context)
        setColor(MaterialColors.getColor(view, fill))
    }
}
