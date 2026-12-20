package com.RobinNotBad.BiliClient.ui.appearance

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.utilities.CorePalette
import com.google.android.material.color.utilities.Hct
import com.google.android.material.R as MaterialR
import kotlin.math.abs

/** 与项目的 wear_* 资源使用同一个 Material HCT 算法。每次选色只创建一套明暗色表。 */
@SuppressLint("RestrictedApi")
internal class SeedPalette(seed: Int, base: ColorScheme.ThemeColors, light: Boolean) {
    private val palette = CorePalette.of(seed)
    private val primary = palette.a1.tone(if (light) 40 else 80)
    private val onPrimary = palette.a1.tone(if (light) 100 else 20)
    private val container = palette.a1.tone(if (light) 90 else 30)
    private val onContainer = palette.a1.tone(if (light) 10 else 90)
    private val secondary = palette.a2.tone(if (light) 40 else 80)
    private val tonal = palette.a2.tone(if (light) 90 else 30)
    private val onTonal = palette.a2.tone(if (light) 10 else 90)
    private val background = palette.n1.tone(if (light) 94 else 6)
    private val card = palette.n1.tone(if (light) 98 else 17)
    private val text = palette.n1.tone(if (light) 10 else 95)
    private val high = palette.n1.tone(if (light) 90 else 22)
    val colors = ColorScheme.ThemeColors(
        PRIMARY = primary,
        PRIMARY_DARK = palette.a1.tone(30),
        PRIMARY_LIGHT = palette.a1.tone(if (light) 60 else 90),
        SECONDARY = secondary,
        SURFACE = palette.n1.tone(if (light) 96 else 10),
        CARD = card,
        CARD_WITH_ALPHA = card,
        BACKGROUND = background,
        TEXT_PRIMARY = text,
        TEXT_SECONDARY = palette.n2.tone(if (light) 30 else 80),
        TEXT_TERTIARY = palette.n2.tone(if (light) 45 else 70),
        ON_PRIMARY = onPrimary,
        ON_SURFACE = text,
        ON_CARD = text,
        ON_BACKGROUND = text,
        ON_BUTTON = onPrimary,
        LIKE_COLOR = base.LIKE_COLOR,
        COIN_COLOR = base.COIN_COLOR,
        FAV_COLOR = primary,
        SHARE_COLOR = secondary,
        SUCCESS = base.SUCCESS,
        WARNING = base.WARNING,
        ERROR = base.ERROR,
        INFO = secondary,
        PLAYER_BG = base.PLAYER_BG,
        PLAYER_CONTROL_BG = base.PLAYER_CONTROL_BG,
        PLAYER_PROGRESS_BG = base.PLAYER_PROGRESS_BG,
        PLAYER_PROGRESS_FILL = primary,
        BORDER = palette.n2.tone(if (light) 50 else 60),
        DIVIDER = palette.n2.tone(if (light) 80 else 30),
        RIPPLE = (0x1F shl 24) or (primary and 0x00FFFFFF),
        GOLD = base.GOLD,
        VIP_COLOR = container,
        STATUS_BAR_COLOR = background,
        NAV_BAR_COLOR = background,
        CORNER_RADIUS = base.CORNER_RADIUS,
        LINK = primary
    )

    fun role(attr: Int): Int? = when (attr) {
        MaterialR.attr.colorPrimary, MaterialR.attr.colorControlActivated -> primary
        MaterialR.attr.colorOnPrimary -> onPrimary
        MaterialR.attr.colorPrimaryContainer -> container
        MaterialR.attr.colorOnPrimaryContainer -> onContainer
        MaterialR.attr.colorSecondary -> secondary
        MaterialR.attr.colorSecondaryContainer -> tonal
        MaterialR.attr.colorOnSecondaryContainer -> onTonal
        MaterialR.attr.colorSurface -> colors.SURFACE
        MaterialR.attr.colorSurfaceContainer -> card
        MaterialR.attr.colorSurfaceContainerHigh, MaterialR.attr.colorSurfaceContainerHighest -> high
        MaterialR.attr.colorOnSurface -> text
        MaterialR.attr.colorOnSurfaceVariant -> colors.TEXT_SECONDARY
        MaterialR.attr.colorOutline -> colors.BORDER
        MaterialR.attr.colorOutlineVariant -> colors.DIVIDER
        MaterialR.attr.colorControlHighlight -> colors.RIPPLE
        else -> null
    }

    fun applyCard(view: MaterialCardView) {
        val original = view.cardBackgroundColor
        // 液态玻璃、透明占位及带选中态的卡片由各自的状态表处理。
        if (!original.isStateful && Color.alpha(original.defaultColor) == 255) {
            view.setCardBackgroundColor(card)
        }
    }

    fun applyButton(view: MaterialButton) {
        val fill = view.backgroundTintList ?: return
        val alpha = Color.alpha(fill.defaultColor)
        if (alpha == 0) {
            view.setTextColor(primary)
            view.iconTint = ColorStateList.valueOf(primary)
            return
        }
        if (alpha < 255) return
        val useTonal = UiStyle.current() == UiStyle.M3
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_checked),
            intArrayOf()
        )
        val disabled = text and 0xFFFFFF
        view.backgroundTintList = ColorStateList(
            states, intArrayOf(disabled or 0x1F000000, container, if (useTonal) tonal else primary)
        )
        val label = ColorStateList(
            states, intArrayOf(disabled or 0x61000000, onContainer, if (useTonal) onTonal else onPrimary)
        )
        view.setTextColor(label)
        view.iconTint = label
    }

    companion object {
        // 旧系统无法在运行时给静态 XML 注入任意颜色。用色相最接近的现有主题提供资源。
        private val hues by lazy {
            listOf(
                ColorScheme.THEME_BILIBILI_PINK to ColorScheme.BilibiliPink,
                ColorScheme.THEME_ZHIHU_BLUE to ColorScheme.ZhihuBlue,
                ColorScheme.THEME_IQIYI_GREEN to ColorScheme.IQIYIGreen,
                ColorScheme.THEME_PURPLE_FANTASY to ColorScheme.PurpleFantasy,
                ColorScheme.THEME_RAINBOW_FANTASY to ColorScheme.RainbowFantasy,
                ColorScheme.THEME_CLASSIC_GRAY to ColorScheme.ClassicGray
            ).associate { (key, colors) -> key to Hct.fromInt(colors.PRIMARY).hue }
        }

        fun nearestTheme(seed: Int): String {
            val hue = Hct.fromInt(seed).hue
            return hues.minBy { (_, candidate) ->
                val delta = abs(hue - candidate)
                minOf(delta, 360.0 - delta)
            }.key
        }
    }
}
