package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.view.View
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.cardview.widget.CardView
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlin.math.roundToInt

/**
 * P4 组件策略渲染器：将不可变 [ResolvedAppearance] 精确应用到真实 Android View。
 *
 * 设计原则：
 * - 业务页面只引用语义角色与 [ResolvedAppearance]，消除散落的 `if (theme == ...)` / `if (style == ...)`；
 * - 值相等时跳过写入，避免无谓的 `invalidate()` / `requestLayout()`；
 * - 可按组件类别独立启用或回退至旧 XML/Applier 路径；
 * - 语义色解析入口在无插件/单页覆盖时零开销直返 [ColorScheme] 现值。
 */
object ComponentRenderer {

    private fun activeAppearanceOrNull(context: Context?): ResolvedAppearance? {
        if (context == null) return null
        val filesDir = try {
            context.filesDir
        } catch (_: Throwable) {
            return null
        } ?: return null
        if (!AppThemeStore.hasActivePluginOverrides(filesDir)) return null
        var ctx: Context? = context
        var hops = 0
        while (ctx != null && hops < 12) {
            if (ctx is BaseActivity) return ctx.resolvedAppearance()
            ctx = (ctx as? ContextWrapper)?.baseContext
            hops++
        }
        return null
    }

    /** 仅在存在生效插件/单页覆盖时返回主色，供弹窗等保留 attr 回退链路的组件使用。 */
    @JvmStatic
    fun resolveOverridePrimaryOrNull(context: Context?): Int? =
        activeAppearanceOrNull(context)?.primaryColor?.value

    /** 仅在存在生效插件/单页覆盖时返回主文字色。 */
    @JvmStatic
    fun resolveOverrideTextPrimaryOrNull(context: Context?): Int? =
        activeAppearanceOrNull(context)?.textPrimaryColor?.value

    /** 仅在存在生效插件/单页覆盖时返回次文字色。 */
    @JvmStatic
    fun resolveOverrideTextSecondaryOrNull(context: Context?): Int? =
        activeAppearanceOrNull(context)?.textSecondaryColor?.value

    /** 解析当前页面上下文主色（无外部/单页覆盖时零开销回退 [ColorScheme.PRIMARY]）。 */
    @JvmStatic
    @ColorInt
    fun resolvePrimaryColor(context: Context?): Int =
        activeAppearanceOrNull(context)?.primaryColor?.value ?: ColorScheme.PRIMARY

    /** 解析当前页面上下文辅助色（无覆盖时回退 [ColorScheme.PRIMARY_LIGHT]）。 */
    @JvmStatic
    @ColorInt
    fun resolvePrimaryLightColor(context: Context?): Int {
        val resolved = activeAppearanceOrNull(context) ?: return ColorScheme.PRIMARY_LIGHT
        return if (resolved.secondaryColor.winner.layer != ResolutionLayer.HOST_DEFAULT) {
            resolved.secondaryColor.value
        } else {
            resolved.primaryColor.value
        }
    }

    /** 解析当前页面上下文主文字色（无覆盖时回退 [ColorScheme.TEXT_PRIMARY]）。 */
    @JvmStatic
    @ColorInt
    fun resolveTextPrimaryColor(context: Context?): Int =
        activeAppearanceOrNull(context)?.textPrimaryColor?.value ?: ColorScheme.TEXT_PRIMARY

    /** 解析当前页面上下文次文字色（无覆盖时回退 [ColorScheme.TEXT_SECONDARY]）。 */
    @JvmStatic
    @ColorInt
    fun resolveTextSecondaryColor(context: Context?): Int =
        activeAppearanceOrNull(context)?.textSecondaryColor?.value ?: ColorScheme.TEXT_SECONDARY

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
