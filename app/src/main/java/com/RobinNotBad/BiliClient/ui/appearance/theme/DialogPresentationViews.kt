package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import kotlin.math.roundToInt

/** Only gets host views and a validated style, never dialog strings, actions or business state. */
internal object DialogPresentationViews {
    private fun dp(v: View, n: Int) = (n * v.resources.displayMetrics.density).roundToInt()

    fun header(style: DialogLayout, title: TextView) {
        title.gravity = (if (style.titleAlign == "center") Gravity.CENTER_HORIZONTAL else Gravity.START) or Gravity.CENTER_VERTICAL
    }

    fun row(style: DialogLayout, root: View, label: TextView, fill: Int, outline: Int, pressed: Int, iconRes: Int?) {
        label.gravity = Gravity.CENTER_VERTICAL or (if (style.textAlign == "center") Gravity.CENTER_HORIZONTAL else Gravity.START)
        val rowMin = maxOf(root.minimumHeight, dp(root, if (style.density == "comfortable") 56 else 48))
        if (style.layout == "cards") {
            (root.layoutParams as? LinearLayout.LayoutParams)?.let { p ->
                p.setMargins(dp(root, 6), dp(root, 2), dp(root, 6), dp(root, 2))
                root.layoutParams = p
            }
            fun card(color: Int) = GradientDrawable().apply {
                cornerRadius = dp(root, 12).toFloat()
                setColor(fill)
                setStroke(dp(root, if (color == outline) 1 else 2).coerceAtLeast(1), color)
            }
            val left = root.paddingLeft; val top = root.paddingTop
            val right = root.paddingRight; val bottom = root.paddingBottom
            root.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), card(pressed))
                addState(intArrayOf(android.R.attr.state_focused), card(pressed))
                addState(intArrayOf(), card(outline))
            }
            root.setPadding(left, top, right, bottom)
        }
        root.minimumHeight = rowMin
        if (style.icons == "host" && iconRes != null) {
            val icon = AppCompatResources.getDrawable(label.context, iconRes)?.mutate()
            if (icon != null) {
                val size = dp(label, 20)
                icon.setBounds(0, 0, size, size)
                label.setCompoundDrawablesRelative(icon, null, null, null)
                label.compoundDrawablePadding = dp(label, 6)
            }
        }
    }
}
