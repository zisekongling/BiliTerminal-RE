package com.RobinNotBad.BiliClient.ui.appearance.theme

/** 主题来源分类：同 ID 不同来源禁止静默覆盖。 */
enum class ThemeSource {
    BUILTIN,
    USER_LOCAL,
    IMPORTED
}

/** 开关控件呈现类型。 */
enum class SwitchWidgetKind {
    M3_MATERIAL_SWITCH,
    CLASSIC_SWITCH_MATERIAL
}

/** 主题专属设置项控件类型。 */
enum class ThemeSettingType {
    SWITCH,
    SINGLE_CHOICE,
    SLIDER,
    NUMBER,
    COLOR,
    IMAGE,
    FONT,
    SECTION
}

/** 主题元数据（对应 `manifest.json`）。 */
data class ThemeManifest(
    val schemaVersion: Int = 1,
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val minHostVersion: String? = null,
    val extendsThemeId: String? = null,
    val requires: List<String> = emptyList(),
    val optional: List<String> = emptyList(),
    val supportedScopes: Set<String> = setOf("global"),
    val source: ThemeSource = ThemeSource.BUILTIN,
    /** null 为旧包：按实际内容识别；空列表明确禁止混搭。 */
    val moduleExports: List<String>? = null
)

/** 语义化颜色令牌（全部支持六种显式语义）。 */
data class ColorTokens(
    val primary: TokenValue<Int> = TokenValue.Unspecified,
    val primaryDark: TokenValue<Int> = TokenValue.Unspecified,
    val primaryLight: TokenValue<Int> = TokenValue.Unspecified,
    val secondary: TokenValue<Int> = TokenValue.Unspecified,
    val surface: TokenValue<Int> = TokenValue.Unspecified,
    val surfaceContainerHigh: TokenValue<Int> = TokenValue.Unspecified,
    val surfaceContainerHighest: TokenValue<Int> = TokenValue.Unspecified,
    val card: TokenValue<Int> = TokenValue.Unspecified,
    val background: TokenValue<Int> = TokenValue.Unspecified,
    val textPrimary: TokenValue<Int> = TokenValue.Unspecified,
    val textSecondary: TokenValue<Int> = TokenValue.Unspecified,
    val textTertiary: TokenValue<Int> = TokenValue.Unspecified,
    val onPrimary: TokenValue<Int> = TokenValue.Unspecified,
    val onSurface: TokenValue<Int> = TokenValue.Unspecified,
    val error: TokenValue<Int> = TokenValue.Unspecified,
    val warning: TokenValue<Int> = TokenValue.Unspecified,
    val success: TokenValue<Int> = TokenValue.Unspecified,
    val outlineVariant: TokenValue<Int> = TokenValue.Unspecified,
    val link: TokenValue<Int> = TokenValue.Unspecified
)

/** 字体与排版令牌。 */
data class TypographyTokens(
    val pageTitleSp: TokenValue<Float> = TokenValue.Unspecified,
    val cardTitleSp: TokenValue<Float> = TokenValue.Unspecified,
    val bodySp: TokenValue<Float> = TokenValue.Unspecified,
    val captionSp: TokenValue<Float> = TokenValue.Unspecified,
    val lineSpacingMultiplier: TokenValue<Float> = TokenValue.Unspecified,
    val fontAssetPath: TokenValue<String> = TokenValue.Unspecified
)

/** 形状与描边令牌。 */
data class ShapeTokens(
    val cardRadiusDp: TokenValue<Float> = TokenValue.Unspecified,
    val buttonRadiusDp: TokenValue<Float> = TokenValue.Unspecified,
    val dialogRadiusDp: TokenValue<Float> = TokenValue.Unspecified,
    val cardStrokeDp: TokenValue<Float> = TokenValue.Unspecified
)

/** 间距与留白令牌。 */
data class SpacingTokens(
    val paddingHPercent: TokenValue<Int> = TokenValue.Unspecified,
    val paddingTopPercent: TokenValue<Int> = TokenValue.Unspecified,
    val paddingBottomPercent: TokenValue<Int> = TokenValue.Unspecified,
    val cardPaddingDp: TokenValue<Float> = TokenValue.Unspecified
)

/** 材质与视觉效果令牌。 */
data class EffectTokens(
    val glassEnabled: TokenValue<Boolean> = TokenValue.Unspecified,
    val glassPreset: TokenValue<String> = TokenValue.Unspecified,
    val ambientGlowEnabled: TokenValue<Boolean> = TokenValue.Unspecified,
    val ambientGlowSource: TokenValue<String> = TokenValue.Unspecified,
    val backgroundScrimPercent: TokenValue<Int> = TokenValue.Unspecified,
    val cardElevationDp: TokenValue<Float> = TokenValue.Unspecified,
    val backgroundAssetPath: TokenValue<String> = TokenValue.Unspecified
)

/** 动效开关令牌。 */
data class MotionTokens(
    val loadTransitionEnabled: TokenValue<Boolean> = TokenValue.Unspecified,
    val pageMotionEnabled: TokenValue<Boolean> = TokenValue.Unspecified,
    val emoteAnimationEnabled: TokenValue<Boolean> = TokenValue.Unspecified
)

/** 组件行为/形态令牌。 */
data class ComponentStyleTokens(
    val switchWidgetKind: TokenValue<SwitchWidgetKind> = TokenValue.Unspecified,
    val menuStyle: TokenValue<String> = TokenValue.Unspecified,
    val videoCardStyle: TokenValue<String> = TokenValue.Unspecified
)

/** 组合设计令牌包。 */
data class DesignTokens(
    val colors: ColorTokens = ColorTokens(),
    val typography: TypographyTokens = TypographyTokens(),
    val shapes: ShapeTokens = ShapeTokens(),
    val spacing: SpacingTokens = SpacingTokens(),
    val effects: EffectTokens = EffectTokens(),
    val motion: MotionTokens = MotionTokens(),
    val components: ComponentStyleTokens = ComponentStyleTokens()
)

/** 主题专属声明式设置项定义。 */
data class ThemeSettingDef(
    val id: String,
    val title: String,
    val type: ThemeSettingType,
    val defaultValue: String,
    val min: Float? = null,
    val max: Float? = null,
    val options: List<String> = emptyList(),
    val unit: String? = null,
    val bindTarget: String? = null,
    /** 仅供原生设置表单分组，不赋予新的令牌或权限。 */
    val scope: String? = null,
    val orderGroup: String? = null
)

/** 屏幕/环境条件适配规则。 */
data class ThemeScreenRule(
    val id: String,
    val whenShape: ScreenShape? = null,
    val maxWidthDp: Float? = null,
    val minWidthDp: Float? = null,
    val minFontScale: Float? = null,
    val maxApiLevel: Int? = null,
    val lowPowerOnly: Boolean = false,
    val applyTokens: DesignTokens
) {
    fun matches(screen: ScreenProfile): Boolean {
        if (whenShape != null && screen.shape != whenShape) return false
        if (maxWidthDp != null && screen.availableWidthDp > maxWidthDp) return false
        if (minWidthDp != null && screen.availableWidthDp < minWidthDp) return false
        if (minFontScale != null && screen.fontScale < minFontScale) return false
        if (maxApiLevel != null && screen.apiLevel > maxApiLevel) return false
        if (lowPowerOnly && !screen.lowPowerMode) return false
        return true
    }
}

/** 卡片 SVG 装饰图层定义（可给任意无 SVG 的卡片叠加角标/暗纹矢量图层）。 */
data class CardSvgDecoration(
    val assetPath: String,
    val gravity: String = "top_end",
    val sizeDp: Float = 28f,
    val alpha: Float = 0.30f,
    val tintMode: String = "primary"
)

/** 局部页面/区域/组件覆盖定义。 */
data class PageOverrideDef(
    val pageId: String,
    val regionId: String? = null,
    val componentId: String? = null,
    val layoutTemplate: String? = null,
    val reorderedComponents: List<String> = emptyList(),
    val hiddenComponents: Set<String> = emptySet(),
    val requestedActions: List<String> = emptyList(),
    val tokens: DesignTokens = DesignTokens(),
    val cardSvg: CardSvgDecoration? = null
) {
    fun scope(): AppearanceScope = when {
        componentId != null && regionId != null -> AppearanceScope.Component(pageId, regionId, componentId)
        regionId != null -> AppearanceScope.Region(pageId, regionId)
        else -> AppearanceScope.Page(pageId)
    }
}

/** 主题原始定义（内置主题与第三方 `.rebtheme` 共用同一模型）。 */
data class ThemeDefinition(
    val manifest: ThemeManifest,
    val darkTokens: DesignTokens = DesignTokens(),
    val lightTokens: DesignTokens = DesignTokens(),
    val pageOverrides: List<PageOverrideDef> = emptyList(),
    val screenRules: List<ThemeScreenRule> = emptyList(),
    val settings: List<ThemeSettingDef> = emptyList(),
    val iconOverrides: Map<String, String> = emptyMap(),
    val layoutOverrides: Map<String, String> = emptyMap(),
    val cardSvg: CardSvgDecoration? = null,
    val legacySchemeKey: String? = null,
    val legacyUiStyleKey: String? = null,
    val cornerShortcuts: CornerShortcuts? = null,
    val noticePresentation: InAppNoticePresentation? = null,
    val dialogPresentation: DialogPresentation? = null,
    val messageComposer: MessageComposerSpec? = null,
    val scrollOverlay: ScrollOverlaySpec? = null,
    val hardwareInput: ThemeHardwareSpec? = null,
    val watchComfort: WatchComfort? = null,
    val dashboard: DashboardLayout? = null,
    val nativeModules: NativeThemeModules = NativeThemeModules()
) {
    fun tokensForMode(isLight: Boolean): DesignTokens = if (isLight) lightTokens else darkTokens
}

/** 已解析的页面声明式布局指令（模板 / 非必要组件显隐 / 同容器组件重排）。 */
data class ResolvedPageLayout(
    val layoutTemplate: String? = null,
    val hiddenComponents: Set<String> = emptySet(),
    val reorderedComponents: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = layoutTemplate == null && hiddenComponents.isEmpty() && reorderedComponents.isEmpty()
}

/**
 * 解析后的不可变最终外观快照。
 * 每个核心属性都带 [TracedValue]，可独立测试、缓存并追溯完整覆盖链路。
 */
data class ResolvedAppearance(
    val themeId: String,
    val scope: AppearanceScope,
    val isLightMode: Boolean,
    val screen: ScreenProfile,
    val primaryColor: TracedValue<Int>,
    val secondaryColor: TracedValue<Int>,
    val backgroundColor: TracedValue<Int>,
    val surfaceColor: TracedValue<Int>,
    val cardColor: TracedValue<Int>,
    val textPrimaryColor: TracedValue<Int>,
    val textSecondaryColor: TracedValue<Int>,
    val onPrimaryColor: TracedValue<Int>,
    val errorColor: TracedValue<Int>,
    val linkColor: TracedValue<Int>,
    val pageTitleSp: TracedValue<Float>,
    val cardTitleSp: TracedValue<Float>,
    val lineSpacingMultiplier: TracedValue<Float>,
    val cardRadiusDp: TracedValue<Float>,
    val buttonRadiusDp: TracedValue<Float>,
    val cardStrokeDp: TracedValue<Float>,
    val glassEnabled: TracedValue<Boolean>,
    val glassPreset: TracedValue<String>,
    val ambientGlowEnabled: TracedValue<Boolean>,
    val switchWidgetKind: TracedValue<SwitchWidgetKind>,
    val menuStyle: TracedValue<String>,
    val videoCardStyle: TracedValue<String>,
    val fontAssetPath: TracedValue<String> = TracedValue(
        "",
        OriginTraceEntry(ResolutionLayer.HOST_DEFAULT, AppearanceScope.Global, "host.default", TokenValue.Unspecified, true, "默认无包内字体"),
        emptyList()
    ),
    val backgroundAssetPath: TracedValue<String> = TracedValue(
        "",
        OriginTraceEntry(ResolutionLayer.HOST_DEFAULT, AppearanceScope.Global, "host.default", TokenValue.Unspecified, true, "默认无包内背景图"),
        emptyList()
    ),
    val iconOverrides: Map<String, String> = emptyMap(),
    val layoutOverrides: Map<String, String> = emptyMap(),
    val cardSvg: CardSvgDecoration? = null,
    val pageLayout: ResolvedPageLayout = ResolvedPageLayout(),
    val degradedReasons: List<String> = emptyList(),
    val watchComfort: WatchComfortPlan = WatchComfortPlan(),
    /** 主题不可用而回退内置主题时的资源化原因；由界面层格式化，纯解析层不读取资源。 */
    val fallbackReason: ThemeMessage? = null,
    /** 文件路径必须和声明它的已安装主题一起使用；映射不是由包内自报的。 */
    val layoutOwners: Map<String, String> = emptyMap(),
    val iconOwners: Map<String, String> = emptyMap(),
    val fontOwner: String = themeId,
    val backgroundOwner: String = themeId,
    val cardSvgOwner: String = themeId,
    /** 未参与覆盖时为 null，显式 0 与未配置不能混淆。 */
    val paddingHPercent: Int? = null,
    val paddingTopPercent: Int? = null,
    val paddingBottomPercent: Int? = null,
    val nativeModules: NativeThemeModules = NativeThemeModules()
) {
    fun layoutOwner(key: String) = layoutOwners[key] ?: themeId
    fun iconOwner(key: String) = iconOwners[key] ?: themeId
}
