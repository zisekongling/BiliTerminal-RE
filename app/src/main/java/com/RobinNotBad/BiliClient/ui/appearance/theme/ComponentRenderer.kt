package com.RobinNotBad.BiliClient.ui.appearance.theme

import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.appcompat.widget.SwitchCompat
import androidx.cardview.widget.CardView
import androidx.core.widget.CompoundButtonCompat
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.io.File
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

    internal fun activeAppearanceOrNull(context: Context?): ResolvedAppearance? {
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

    /** 判断该令牌是否由外部主题包、组件混搭或主题专属设置显式覆写（内置主题/宿主默认返回 false）。 */
    @JvmStatic
    fun isExplicitPluginOverride(traced: TracedValue<*>): Boolean {
        val w = traced.winner
        if (w.layer == ResolutionLayer.HOST_DEFAULT) return false
        if (w.layer == ResolutionLayer.COMPONENT_MIXIN) return true
        return !w.sourceId.startsWith("builtin.")
    }

    /** 根据背景亮度计算高对比度前景色（防止外部主题只改主色漏配 onPrimary 导致文字不可读）。 */
    @JvmStatic
    @ColorInt
    fun contrastOnColor(@ColorInt bgColor: Int): Int {
        val r = (bgColor shr 16) and 0xFF
        val g = (bgColor shr 8) and 0xFF
        val b = bgColor and 0xFF
        val luma = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luma > 165.0) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
    }

    /** 按解析结果渲染卡片（圆角、描边宽度、底色、主色描边与零阴影约定）。 */
    fun applyCard(card: View, appearance: ResolvedAppearance, applyBackgroundColor: Boolean = false) {
        if (card.getTag(R.id.tag_dsl_owned_view) == true) return
        val density = appearance.screen.effectiveDensity
        val radiusPx = appearance.cardRadiusDp.value * density
        val explicitBg = applyBackgroundColor && isExplicitPluginOverride(appearance.cardColor)
        val explicitStroke = isExplicitPluginOverride(appearance.cardStrokeDp)
        val explicitPrimary = isExplicitPluginOverride(appearance.primaryColor)
        when (card) {
            is MaterialCardView -> {
                if (card.radius != radiusPx) card.radius = radiusPx
                if (explicitStroke) {
                    val strokePx = (appearance.cardStrokeDp.value * density).roundToInt()
                    if (card.strokeWidth != strokePx) card.strokeWidth = strokePx
                }
                if (explicitPrimary && card.strokeWidth > 0) {
                    val strokeColor = (appearance.primaryColor.value and 0x00FFFFFF) or 0x73000000
                    if (card.strokeColor != strokeColor) card.strokeColor = strokeColor
                }
                if (explicitBg && card.cardBackgroundColor.defaultColor != appearance.cardColor.value) {
                    card.setCardBackgroundColor(appearance.cardColor.value)
                }
            }
            is CardView -> {
                if (card.radius != radiusPx) card.radius = radiusPx
                if (explicitBg && card.cardBackgroundColor.defaultColor != appearance.cardColor.value) {
                    card.setCardBackgroundColor(appearance.cardColor.value)
                }
            }
        }
        applyCardSvgDecoration(card, appearance)
    }

    /** 给卡片叠加主题包声明的 SVG 装饰图层（基于 ViewOverlay，不增删子 View、不破坏布局约束、复用幂等）。 */
    fun applyCardSvgDecoration(card: View, appearance: ResolvedAppearance) {
        val prevDrawable = card.getTag(R.id.tag_theme_card_svg) as? CardSvgOverlayDrawable
        val prevListener = card.getTag(R.id.tag_theme_card_svg_listener) as? View.OnLayoutChangeListener
        val dec = appearance.cardSvg
        if (dec == null) {
            if (prevDrawable != null) {
                card.overlay.remove(prevDrawable)
                card.setTag(R.id.tag_theme_card_svg, null)
            }
            if (prevListener != null) {
                card.removeOnLayoutChangeListener(prevListener)
                card.setTag(R.id.tag_theme_card_svg_listener, null)
            }
            return
        }
        val filesDir = try { card.context?.filesDir } catch (_: Throwable) { null } ?: return
        val overrideTint = when (dec.tintMode) {
            "primary" -> appearance.primaryColor.value
            "secondary" -> appearance.secondaryColor.value
            "textPrimary" -> appearance.textPrimaryColor.value
            "original" -> null
            else -> MiniSvgParser.parseHexColorOrNull(dec.tintMode)
        }
        val inner = ThemeAssetManager.loadIconDrawable(
            resources = card.resources,
            filesDir = filesDir,
            themeId = appearance.cardSvgOwner,
            relativePath = dec.assetPath,
            primaryColor = appearance.primaryColor.value,
            secondaryColor = appearance.secondaryColor.value,
            textPrimaryColor = appearance.textPrimaryColor.value,
            overrideTint = overrideTint,
            alpha = dec.alpha
        ) ?: return

        if (prevDrawable != null) card.overlay.remove(prevDrawable)
        if (prevListener != null) card.removeOnLayoutChangeListener(prevListener)

        val density = appearance.screen.effectiveDensity
        val sizePx = (dec.sizeDp * density).roundToInt().coerceAtLeast(8)
        val marginPx = (4f * density).roundToInt()
        val overlayDrawable = CardSvgOverlayDrawable(inner, dec.gravity, sizePx, marginPx)
        if (card.width > 0 && card.height > 0) {
            overlayDrawable.updateHostBounds(card.width, card.height)
        }
        val listener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            overlayDrawable.updateHostBounds(v.width, v.height)
        }
        card.overlay.add(overlayDrawable)
        card.addOnLayoutChangeListener(listener)
        card.setTag(R.id.tag_theme_card_svg, overlayDrawable)
        card.setTag(R.id.tag_theme_card_svg_listener, listener)
    }

    /** 按解析结果渲染按钮（圆角、实心主按钮主色填充与自动高对比文字色）。 */
    fun applyButton(button: MaterialButton, appearance: ResolvedAppearance, isPrimary: Boolean = false) {
        val density = appearance.screen.effectiveDensity
        val radiusPx = (appearance.buttonRadiusDp.value * density).roundToInt()
        if (button.cornerRadius != radiusPx) {
            button.cornerRadius = radiusPx
        }
        val explicitPrimary = isExplicitPluginOverride(appearance.primaryColor)
        val tintColor = button.backgroundTintList?.defaultColor
        // 识别实心主按钮：排除透明底按钮，以及底色本身偏向中灰/表面色的次要按钮
        val looksFilledPrimary = isPrimary || (
            explicitPrimary &&
                tintColor != null &&
                Color.alpha(tintColor) >= 200 &&
                !isNeutralSurfaceTint(tintColor)
            )
        if (looksFilledPrimary) {
            val targetBg = appearance.primaryColor.value
            val targetFg = if (isExplicitPluginOverride(appearance.onPrimaryColor)) {
                appearance.onPrimaryColor.value
            } else {
                contrastOnColor(targetBg)
            }
            if (tintColor != targetBg) {
                button.backgroundTintList = ColorStateList.valueOf(targetBg)
            }
            if (button.currentTextColor != targetFg) {
                button.setTextColor(targetFg)
            }
        }
    }

    private fun isNeutralSurfaceTint(@ColorInt color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        // 极低饱和度的深灰/浅灰按钮（如 secondaryButtonTint）保持原次要语义，不涂成主色
        return (maxC - minC) <= 18
    }

    /** 按解析结果渲染单选/复选/开关控件的选中态主色。 */
    fun applyCompoundButton(button: CompoundButton, appearance: ResolvedAppearance) {
        if (!isExplicitPluginOverride(appearance.primaryColor)) return
        val checkedColor = appearance.primaryColor.value
        val uncheckedColor = appearance.textSecondaryColor.value
        val states = arrayOf(
            intArrayOf(android.R.attr.state_checked),
            intArrayOf(-android.R.attr.state_checked)
        )
        val csl = ColorStateList(states, intArrayOf(checkedColor, uncheckedColor))
        if (button is SwitchCompat) {
            button.thumbTintList = csl
            val trackChecked = (checkedColor and 0x00FFFFFF) or 0x66000000
            val trackUnchecked = (uncheckedColor and 0x00FFFFFF) or 0x44000000
            button.trackTintList = ColorStateList(states, intArrayOf(trackChecked, trackUnchecked))
        } else {
            CompoundButtonCompat.setButtonTintList(button, csl)
        }
    }

    /** 按解析结果渲染正文/标题/副文 TextView（跳过 MaterialButton 行距与字色）。 */
    fun applyText(textView: TextView, appearance: ResolvedAppearance, isTitle: Boolean = false) {
        if (textView.getTag(R.id.tag_dsl_owned_view) == true) return
        if (textView is MaterialButton) return
        val mult = appearance.lineSpacingMultiplier.value
        if (textView.lineSpacingMultiplier != mult) {
            textView.setLineSpacing(0f, mult)
        }
        val isSecondaryRole = textView.id == R.id.timeText || textView.alpha < 0.85f
        if (isSecondaryRole) {
            if (isExplicitPluginOverride(appearance.textSecondaryColor)) {
                val sec = appearance.textSecondaryColor.value
                if (textView.currentTextColor != sec) textView.setTextColor(sec)
            }
            return
        }
        if (textView.id == R.id.pageName && isExplicitPluginOverride(appearance.primaryColor)) {
            val accent = appearance.primaryColor.value
            if (textView.currentTextColor != accent) textView.setTextColor(accent)
            return
        }
        if (isTitle || isExplicitPluginOverride(appearance.textPrimaryColor)) {
            val targetColor = appearance.textPrimaryColor.value
            if (textView.currentTextColor != targetColor) {
                textView.setTextColor(targetColor)
            }
        }
    }

    /** 按主题包 `icons` 映射直装包内自定义 SVG/PNG 图标（支持 tag `theme_icon:<key>`、控件 ID 资源名与通配 `*`）。 */
    fun applyIconOverride(imageView: ImageView, appearance: ResolvedAppearance, filesDir: File) {
        if (imageView.getTag(R.id.tag_dsl_owned_view) == true) return
        if (appearance.iconOverrides.isEmpty()) return
        val key = resolveIconLookupKey(imageView) ?: return
        val slot = if (key in appearance.iconOverrides) key else "*"
        val relPath = appearance.iconOverrides[slot] ?: return
        ThemeAssetManager.loadIconDrawable(
            resources = imageView.resources,
            filesDir = filesDir,
            themeId = appearance.iconOwner(slot),
            relativePath = relPath,
            primaryColor = appearance.primaryColor.value,
            secondaryColor = appearance.secondaryColor.value,
            textPrimaryColor = appearance.textPrimaryColor.value
        )?.let { imageView.setImageDrawable(it) }
    }

    /** 按主题包 `icons` 映射覆盖带图标的 MaterialButton（如主菜单项、设置分组图标）。 */
    fun applyButtonIconOverride(button: MaterialButton, appearance: ResolvedAppearance, filesDir: File) {
        if (appearance.iconOverrides.isEmpty() || button.icon == null) return
        val key = resolveIconLookupKey(button)
        val slot = listOfNotNull(key, "button_icon", "*").firstOrNull { it in appearance.iconOverrides } ?: return
        val relPath = appearance.iconOverrides.getValue(slot)
        ThemeAssetManager.loadIconDrawable(
            resources = button.resources,
            filesDir = filesDir,
            themeId = appearance.iconOwner(slot),
            relativePath = relPath,
            primaryColor = appearance.primaryColor.value,
            secondaryColor = appearance.secondaryColor.value,
            textPrimaryColor = appearance.textPrimaryColor.value
        )?.let { button.icon = it }
    }

    private fun resolveIconLookupKey(view: View): String? = when {
        view.tag is String && (view.tag as String).startsWith("theme_icon:") ->
            (view.tag as String).removePrefix("theme_icon:")
        view.id != View.NO_ID -> try {
            view.resources.getResourceEntryName(view.id)
        } catch (_: Throwable) {
            null
        }
        else -> null
    }
}
