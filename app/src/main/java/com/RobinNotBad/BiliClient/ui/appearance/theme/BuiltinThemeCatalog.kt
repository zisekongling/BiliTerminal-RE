package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle
import com.RobinNotBad.BiliClient.ui.appearance.UiStyle

/**
 * 内置主题目录：将现有 7 套配色（直接复用 [ColorScheme] 色表，零色值漂移）与 3 套基础风格
 * 表达为标准 [ThemeDefinition]，使内置主题与第三方 `.rebtheme` 共用同一套校验与解析链路。
 */
object BuiltinThemeCatalog {

    const val STYLE_M3_ID = "builtin.material3"
    const val STYLE_ENERGY_ID = "builtin.energy"
    const val STYLE_CLASSIC_ID = "builtin.classic"

    val SCHEME_KEY_TO_THEME_ID: Map<String, String> = linkedMapOf(
        ColorScheme.THEME_CLASSIC_TERMINAL to "builtin.scheme.classic_terminal",
        ColorScheme.THEME_BILIBILI_PINK to "builtin.scheme.bilibili_pink",
        ColorScheme.THEME_ZHIHU_BLUE to "builtin.scheme.zhihu_blue",
        ColorScheme.THEME_IQIYI_GREEN to "builtin.scheme.iqiyi_green",
        ColorScheme.THEME_PURPLE_FANTASY to "builtin.scheme.purple_fantasy",
        ColorScheme.THEME_RAINBOW_FANTASY to "builtin.scheme.rainbow_fantasy",
        ColorScheme.THEME_CLASSIC_GRAY to "builtin.scheme.classic_gray"
    )

    fun styleThemeId(uiStyleKey: String): String = when (UiStyle.normalize(uiStyleKey)) {
        UiStyle.ENERGY -> STYLE_ENERGY_ID
        UiStyle.CLASSIC -> STYLE_CLASSIC_ID
        else -> STYLE_M3_ID
    }

    fun schemeThemeId(schemeKey: String): String =
        SCHEME_KEY_TO_THEME_ID[schemeKey] ?: SCHEME_KEY_TO_THEME_ID.getValue(ColorScheme.THEME_DEFAULT)

    /** 构造全部内置主题（3 套风格基座 + 7 套配色定义）。 */
    fun buildAll(): List<ThemeDefinition> {
        val list = ArrayList<ThemeDefinition>(10)

        // 1. 三套基础风格
        list.add(
            ThemeDefinition(
                manifest = ThemeManifest(
                    id = STYLE_M3_ID,
                    name = "Material 3",
                    author = "ReBiliClient",
                    version = "1.0.0",
                    supportedScopes = setOf("global"),
                    source = ThemeSource.BUILTIN
                ),
                darkTokens = DesignTokens(
                    typography = TypographyTokens(
                        pageTitleSp = TokenValue.Explicit(14f),
                        cardTitleSp = TokenValue.Explicit(13f),
                        bodySp = TokenValue.Explicit(13f),
                        captionSp = TokenValue.Explicit(11f),
                        lineSpacingMultiplier = TokenValue.Explicit(1.0f)
                    ),
                    shapes = ShapeTokens(
                        cardRadiusDp = TokenValue.Explicit(6f),
                        buttonRadiusDp = TokenValue.Explicit(6f),
                        dialogRadiusDp = TokenValue.Explicit(6f),
                        cardStrokeDp = TokenValue.ExplicitZero
                    ),
                    effects = EffectTokens(
                        glassEnabled = TokenValue.ExplicitOff,
                        glassPreset = TokenValue.Explicit(GlassPreset.BALANCED),
                        ambientGlowEnabled = TokenValue.ExplicitOff,
                        cardElevationDp = TokenValue.ExplicitZero
                    ),
                    components = ComponentStyleTokens(
                        switchWidgetKind = TokenValue.Explicit(SwitchWidgetKind.M3_MATERIAL_SWITCH),
                        menuStyle = TokenValue.Explicit(MenuStyle.ICON),
                        videoCardStyle = TokenValue.Explicit(CardStyle.DEFAULT)
                    )
                ),
                lightTokens = DesignTokens(
                    typography = TypographyTokens(
                        pageTitleSp = TokenValue.Explicit(14f),
                        cardTitleSp = TokenValue.Explicit(13f),
                        bodySp = TokenValue.Explicit(13f),
                        captionSp = TokenValue.Explicit(11f),
                        lineSpacingMultiplier = TokenValue.Explicit(1.0f)
                    ),
                    shapes = ShapeTokens(
                        cardRadiusDp = TokenValue.Explicit(6f),
                        buttonRadiusDp = TokenValue.Explicit(6f),
                        dialogRadiusDp = TokenValue.Explicit(6f),
                        cardStrokeDp = TokenValue.ExplicitZero
                    ),
                    effects = EffectTokens(
                        glassEnabled = TokenValue.ExplicitOff,
                        glassPreset = TokenValue.Explicit(GlassPreset.BALANCED),
                        ambientGlowEnabled = TokenValue.ExplicitOff,
                        cardElevationDp = TokenValue.ExplicitZero
                    ),
                    components = ComponentStyleTokens(
                        switchWidgetKind = TokenValue.Explicit(SwitchWidgetKind.M3_MATERIAL_SWITCH),
                        menuStyle = TokenValue.Explicit(MenuStyle.ICON),
                        videoCardStyle = TokenValue.Explicit(CardStyle.DEFAULT)
                    )
                ),
                legacyUiStyleKey = UiStyle.M3
            )
        )

        val energyTokens = DesignTokens(
            typography = TypographyTokens(
                pageTitleSp = TokenValue.Explicit(13f),
                cardTitleSp = TokenValue.Explicit(12f)
            ),
            shapes = ShapeTokens(
                buttonRadiusDp = TokenValue.Explicit(999f),
                cardStrokeDp = TokenValue.Explicit(1f)
            )
        )
        list.add(
            ThemeDefinition(
                manifest = ThemeManifest(
                    id = STYLE_ENERGY_ID,
                    name = "能量",
                    author = "ReBiliClient",
                    version = "1.0.0",
                    extendsThemeId = STYLE_M3_ID,
                    supportedScopes = setOf("global"),
                    source = ThemeSource.BUILTIN
                ),
                darkTokens = energyTokens,
                lightTokens = energyTokens,
                legacyUiStyleKey = UiStyle.ENERGY
            )
        )

        val classicTokens = DesignTokens(
            shapes = ShapeTokens(cardStrokeDp = TokenValue.Explicit(1f)),
            components = ComponentStyleTokens(
                switchWidgetKind = TokenValue.Explicit(SwitchWidgetKind.CLASSIC_SWITCH_MATERIAL),
                menuStyle = TokenValue.Explicit(MenuStyle.TEXT)
            )
        )
        list.add(
            ThemeDefinition(
                manifest = ThemeManifest(
                    id = STYLE_CLASSIC_ID,
                    name = "经典",
                    author = "ReBiliClient",
                    version = "1.0.0",
                    extendsThemeId = STYLE_M3_ID,
                    supportedScopes = setOf("global"),
                    source = ThemeSource.BUILTIN
                ),
                darkTokens = classicTokens,
                lightTokens = classicTokens,
                legacyUiStyleKey = UiStyle.CLASSIC
            )
        )

        // 2. 七套内置配色（直接读 ColorScheme.paletteOf，保证暗色与亮色色表 100% 一致）
        val schemeEntries = listOf(
            ColorScheme.THEME_CLASSIC_TERMINAL to "经典终端",
            ColorScheme.THEME_BILIBILI_PINK to "B站粉",
            ColorScheme.THEME_ZHIHU_BLUE to "知乎蓝",
            ColorScheme.THEME_IQIYI_GREEN to "爱奇艺绿",
            ColorScheme.THEME_PURPLE_FANTASY to "紫色空灵",
            ColorScheme.THEME_RAINBOW_FANTASY to "彩虹幻境",
            ColorScheme.THEME_CLASSIC_GRAY to "经典灰"
        )
        for ((schemeKey, displayName) in schemeEntries) {
            list.add(
                ThemeDefinition(
                    manifest = ThemeManifest(
                        id = schemeThemeId(schemeKey),
                        name = displayName,
                        author = "ReBiliClient",
                        version = "1.0.0",
                        extendsThemeId = STYLE_M3_ID,
                        supportedScopes = setOf("global", "page"),
                        source = ThemeSource.BUILTIN
                    ),
                    darkTokens = DesignTokens(colors = colorTokensFrom(ColorScheme.paletteOf(schemeKey, isLight = false))),
                    lightTokens = DesignTokens(colors = colorTokensFrom(ColorScheme.paletteOf(schemeKey, isLight = true))),
                    legacySchemeKey = schemeKey
                )
            )
        }
        return list
    }

    private fun colorTokensFrom(c: ColorScheme.ThemeColors): ColorTokens = ColorTokens(
        primary = TokenValue.Explicit(c.PRIMARY),
        primaryDark = TokenValue.Explicit(c.PRIMARY_DARK),
        primaryLight = TokenValue.Explicit(c.PRIMARY_LIGHT),
        secondary = TokenValue.Explicit(c.SECONDARY),
        surface = TokenValue.Explicit(c.SURFACE),
        card = TokenValue.Explicit(c.CARD),
        background = TokenValue.Explicit(c.BACKGROUND),
        textPrimary = TokenValue.Explicit(c.TEXT_PRIMARY),
        textSecondary = TokenValue.Explicit(c.TEXT_SECONDARY),
        textTertiary = TokenValue.Explicit(c.TEXT_TERTIARY),
        onPrimary = TokenValue.Explicit(c.ON_PRIMARY),
        onSurface = TokenValue.Explicit(c.ON_SURFACE),
        error = TokenValue.Explicit(c.ERROR),
        warning = TokenValue.Explicit(c.WARNING),
        success = TokenValue.Explicit(c.SUCCESS),
        outlineVariant = TokenValue.Explicit(c.BORDER),
        link = TokenValue.Explicit(c.LINK)
    )
}
