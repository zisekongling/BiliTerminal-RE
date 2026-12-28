package com.RobinNotBad.BiliClient.adapter

import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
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

/** 只在严格档创建行时调用。根页与子页复用同一组 Wear 标签、图标与触控尺寸。 */
internal object WearSettingRows {
    private fun TextView.sizeFrom(dimen: Int) {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(dimen))
    }

    // 字号缩小时，卡片的最小触控高度仍要保留；内层 wrap_content 不应靠上留出整段底部空白。
    // 只改严格档现有卡片的垂直重力，横向边距、字号以及多行自然高度原样保留。
    private fun centerCardBody(content: View) {
        val lp = content.layoutParams as? FrameLayout.LayoutParams ?: return
        val horizontal = if (lp.gravity == -1) Gravity.START else lp.gravity and Gravity.VERTICAL_GRAVITY_MASK.inv()
        lp.gravity = horizontal or Gravity.CENTER_VERTICAL
        content.layoutParams = lp
    }

    fun navigation(card: MaterialCardView, icon: ImageView, title: TextView, caption: TextView, arrow: ImageView) {
        val res = card.resources
        val side = res.getDimensionPixelSize(R.dimen.strict_padding_horizontal)
        val vertical = res.getDimensionPixelSize(R.dimen.strict_padding_vertical)
        card.minimumHeight = res.getDimensionPixelSize(R.dimen.strict_button_height)
        centerCardBody(title.parent as View)
        // 图标已带 8dp 起始边距，标题和说明原有的 10dp 上下边距会撑高窄屏行。
        val iconMargin = (icon.layoutParams as ViewGroup.MarginLayoutParams).marginStart
        card.setContentPadding((side - iconMargin).coerceAtLeast(0), 0, side, 0)
        (title.layoutParams as ViewGroup.MarginLayoutParams).topMargin = vertical
        (caption.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = vertical
        arrow.visibility = View.GONE
        icon.layoutParams = icon.layoutParams.apply {
            width = res.getDimensionPixelSize(R.dimen.strict_icon_size)
            height = width
        }
        icon.setColorFilter(ThemeAttrs.color(card.context, MaterialR.attr.colorPrimary))
        title.sizeFrom(R.dimen.strict_label_medium)
        title.minLines = 1
        title.maxLines = 2
        caption.sizeFrom(R.dimen.strict_label_small)
    }

    fun form(card: MaterialCardView, title: TextView, vararg fields: TextView) {
        val padding = card.resources.getDimensionPixelSize(R.dimen.strict_padding_vertical)
        card.setContentPadding(padding, padding, padding, padding)
        title.sizeFrom(R.dimen.strict_label_medium)
        fields.forEach { field ->
            field.minHeight = field.resources.getDimensionPixelSize(R.dimen.strict_control_size)
            field.minimumHeight = field.minHeight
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
        centerCardBody(title.parent as View)
        val side = card.resources.getDimensionPixelSize(R.dimen.strict_padding_horizontal)
        val vertical = card.resources.getDimensionPixelSize(R.dimen.strict_padding_vertical)
        card.setContentPadding(0, 0, 0, 0)
        (title.parent as View).setPaddingRelative(side, vertical, side, vertical)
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
