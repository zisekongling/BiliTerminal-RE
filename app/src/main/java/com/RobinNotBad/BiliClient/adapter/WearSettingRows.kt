package com.RobinNotBad.BiliClient.adapter

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.RadioButton
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.widget.CompoundButtonCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.ThemeAttrs
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.R as MaterialR
import kotlin.math.roundToInt

/** 只在严格档创建行时调用。根页与子页复用同一组 Wear 标签、图标与触控尺寸。 */
internal object WearSettingRows {
    private fun View.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun TextView.sizeFrom(dimen: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(dimen))
    }

    fun navigation(card: MaterialCardView, icon: ImageView, title: TextView, caption: TextView, arrow: ImageView) {
        card.minimumHeight = card.resources.getDimensionPixelSize(R.dimen.strict_button_height)
        card.setContentPadding(card.dp(6), 0, card.dp(14), 0)
        // 图标原有 8dp 起始边距。隐藏末端装饰箭头，把横向空间留给长标题。
        arrow.visibility = View.GONE
        icon.layoutParams = icon.layoutParams.apply {
            width = card.dp(24)
            height = width
        }
        icon.setColorFilter(ThemeAttrs.color(card.context, MaterialR.attr.colorPrimary))
        title.sizeFrom(R.dimen.strict_label_medium)
        title.minLines = 1
        title.maxLines = 2
        caption.sizeFrom(R.dimen.strict_label_small)
    }

    fun form(card: MaterialCardView, title: TextView, vararg fields: TextView) {
        card.setContentPadding(card.dp(6), card.dp(6), card.dp(6), card.dp(6))
        title.sizeFrom(R.dimen.strict_label_medium)
        fields.forEach { field ->
            field.minHeight = field.resources.getDimensionPixelSize(R.dimen.touch_min)
            if (field is RadioButton) {
                field.sizeFrom(R.dimen.strict_label_medium)
                CompoundButtonCompat.setButtonTintList(field, stateColors(field, MaterialR.attr.colorPrimary, MaterialR.attr.colorOutline))
            } else {
                field.sizeFrom(R.dimen.strict_body_medium)
            }
        }
    }

    fun choice(card: MaterialCardView, title: TextView, value: TextView) {
        card.minimumHeight = card.resources.getDimensionPixelSize(R.dimen.strict_button_height)
        card.setContentPadding(card.dp(8), card.dp(1), card.dp(8), card.dp(1))
        title.sizeFrom(R.dimen.strict_label_medium)
        value.sizeFrom(R.dimen.strict_label_small)
        value.setTextColor(ThemeAttrs.color(card.context, MaterialR.attr.colorPrimary))
    }

    fun toggle(card: MaterialCardView, control: MaterialSwitch, caption: TextView) {
        // 保留状态表，搜索高亮的淡出动画还原整张表后，仍按这一行最新的开关值取色。
        if (UiStyle.isLiquid()) {
            card.setCardBackgroundColor(AppCompatResources.getColorStateList(card.context, R.color.liquid_container))
        } else {
            card.setCardBackgroundColor(activatedColors(card, MaterialR.attr.colorPrimaryContainer, MaterialR.attr.colorSurfaceContainer))
        }
        control.sizeFrom(R.dimen.strict_label_medium)
        caption.sizeFrom(R.dimen.strict_label_small)
        caption.setTextColor(activatedColors(card, MaterialR.attr.colorOnPrimaryContainer, MaterialR.attr.colorOnSurfaceVariant))
        // 所有点击仍交给开关本身，沿用其可用态、监听器和无障碍语义。
        card.isFocusable = false
        card.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        card.setOnClickListener { if (control.isEnabled) control.performClick() }
    }

    private fun activatedColors(view: View, active: Int, normal: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf()),
        intArrayOf(ThemeAttrs.color(view.context, active), ThemeAttrs.color(view.context, normal))
    )

    private fun stateColors(view: View, checkedAttr: Int, uncheckedAttr: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(
            ThemeAttrs.color(view.context, checkedAttr),
            ThemeAttrs.color(view.context, uncheckedAttr)
        )
    )
}
