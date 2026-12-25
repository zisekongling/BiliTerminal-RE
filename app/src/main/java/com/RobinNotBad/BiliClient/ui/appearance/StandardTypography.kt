package com.RobinNotBad.BiliClient.ui.appearance

import android.util.TypedValue
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt

/** 普通 M3 与经典共用字号。只给尚未通过 XML 角色定尺寸的指定控件调用。 */
internal object StandardTypography {
    fun applyRole(view: TextView, @AttrRes role: Int) {
        val style = UiStyle.current()
        if (style != UiStyle.M3 && style != UiStyle.CLASSIC) return
        val attrs = view.context.obtainStyledAttributes(intArrayOf(role))
        val sizePx = try { attrs.getDimension(0, -1f) } finally { attrs.recycle() }
        if (sizePx <= 0f) return

        if (TextViewCompat.getAutoSizeTextType(view) == TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM) {
            // 整行按钮仍按实际宽度自动缩字。复用原来的候选尺寸，只收口最大值；
            // 把角色的真实 px 加进去，避免非线性字体倍率下被固定步长向下取整。
            val maxPx = sizePx.roundToInt().coerceAtLeast(1)
            val sizes = (TextViewCompat.getAutoSizeTextAvailableSizes(view)
                .filter { it in 1..maxPx } + maxPx).distinct().sorted().toIntArray()
            TextViewCompat.setAutoSizeTextTypeUniformWithPresetSizes(view, sizes, TypedValue.COMPLEX_UNIT_PX)
        } else {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
        }
    }
}
