package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import androidx.cardview.widget.CardView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * P4 组件策略渲染器：将不可变 [ResolvedAppearance] 精确应用到真实 Android View。
 *
 * 设计原则：
 * - 业务页面只引用语义角色与 [ResolvedAppearance]，消除散落的 `if (theme == ...)` / `if (style == ...)`；
 * - 值相等时跳过写入，避免无谓的 `invalidate()` / `requestLayout()`；
 * - 可按组件类别独立启用或回退至旧 XML/Applier 路径。
 */
object ComponentRenderer {

    /** 按解析结果渲染卡片（圆角、描边宽度、底色、零阴影约定）。 */
    fun applyCard(card: View, appearance: ResolvedAppearance, applyBackgroundColor: Boolean = false) {
        val density = appearance.screen.effectiveDensity
        val radiusPx = appearance.cardRadiusDp.value * density
        when (card) {
            is MaterialCardView -> {
                if (card.radius != radiusPx) card.radius = radiusPx
                val strokePx = (appearance.cardStrokeDp.value * density).roundToInt()
                if (card.strokeWidth != strokePx) card.strokeWidth = strokePx
                if (applyBackgroundColor && card.cardBackgroundColor.defaultColor != appearance.cardColor.value) {
                    card.setCardBackgroundColor(appearance.cardColor.value)
                }
            }
            is CardView -> {
                if (card.radius != radiusPx) card.radius = radiusPx
                if (applyBackgroundColor && card.cardBackgroundColor.defaultColor != appearance.cardColor.value) {
                    card.setCardBackgroundColor(appearance.cardColor.value)
                }
            }
        }
    }

    /** 按解析结果渲染按钮（圆角、可选主色底与前景色）。 */
    fun applyButton(button: MaterialButton, appearance: ResolvedAppearance, isPrimary: Boolean = false) {
        val density = appearance.screen.effectiveDensity
        val radiusPx = (appearance.buttonRadiusDp.value * density).roundToInt()
        if (button.cornerRadius != radiusPx) {
            button.cornerRadius = radiusPx
        }
        if (isPrimary) {
            button.backgroundTintList = ColorStateList.valueOf(appearance.primaryColor.value)
            button.setTextColor(appearance.onPrimaryColor.value)
        }
    }

    /** 按解析结果渲染正文/标题 TextView（跳过 MaterialButton 行距，保留按钮基线对齐）。 */
    fun applyText(textView: TextView, appearance: ResolvedAppearance, isTitle: Boolean = false) {
        if (textView !is MaterialButton) {
            val mult = appearance.lineSpacingMultiplier.value
            if (textView.lineSpacingMultiplier != mult) {
                textView.setLineSpacing(0f, mult)
            }
        }
        if (isTitle) {
            val targetColor = appearance.textPrimaryColor.value
            if (textView.currentTextColor != targetColor) {
                textView.setTextColor(targetColor)
            }
        }
    }
}
