package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.CardStyle
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.ui.appearance.GlassPreset
import com.RobinNotBad.BiliClient.ui.appearance.MenuStyle

/**
 * 主题解析输入参数：完整描述「谁在什么页面、什么屏幕、什么混搭与用户设置下」请求外观快照。
 */
data class ThemeResolveRequest(
    /** 当前生效的基础主题 ID（如 `builtin.scheme.bilibili_pink` 或第三方 `org.example.ocean`）。 */
    val activeThemeId: String = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
    /** 可选叠加风格主题 ID（如 `builtin.material3` / `builtin.classic`）。 */
    val styleThemeId: String? = BuiltinThemeCatalog.STYLE_M3_ID,
    /** 全局明暗模式。 */
    val isLightMode: Boolean = false,
    /** 请求作用域（全局 / 模块 / 页面 / 区域 / 组件）。 */
    val scope: AppearanceScope = AppearanceScope.Global,
    /** 按页面 ID 绑定的独立主题来源（单页主题不污染全局）。 */
    val pageThemeOverrides: Map<String, String> = emptyMap(),
    /** 独立组件混搭来源：componentId -> themeId（仅引入该组件相关令牌）。 */
    val componentMixins: Map<String, String> = emptyMap(),
    /** 用户显式设置覆盖（支持 `ResetToDefault` 撤回并恢复下层生效值）。 */
    val userOverrides: DesignTokens = DesignTokens(),
    /** 主题专属设置（bindTarget）推导出的令牌覆写，位于主题层末尾、用户全局显式覆盖之下。 */
    val themeSettingsOverrides: DesignTokens = DesignTokens(),
    /** 当前屏幕与设备性能配置。 */
    val screen: ScreenProfile = ScreenProfile.defaultRoundWatch(),
    /** 旧版回放模式（P2 并行比对期间用于核对与旧系统差异）。 */
    val legacyParityMode: Boolean = false
)

/**
 * 统一主题解析引擎（P2 核心）：
 *
 * 严格按以下 7 层由低到高合并，每项属性均生成 [TracedValue] 来源链：
 * 1. [ResolutionLayer.HOST_DEFAULT] 宿主基础默认
 * 2. [ResolutionLayer.PARENT_THEME] 父主题继承链（根 → 父）
 * 3. [ResolutionLayer.CURRENT_THEME] 当前主题（含风格叠加与单页主题作用域）
 * 4. [ResolutionLayer.COMPONENT_MIXIN] 组件级混搭来源
 * 5. [ResolutionLayer.SCREEN_RULE] 屏幕适配规则（按有效窗口 dp / 形状 / API / 低功耗匹配）
 * 6. [ResolutionLayer.USER_OVERRIDE] 用户显式设置（区分 `ExplicitZero` / `ExplicitOff` / `ResetToDefault`）
 * 7. [ResolutionLayer.HOST_GUARD] 宿主强制安全约束（播放器恒暗、伪装页独立、低功耗效果降级）
 */
class ThemeResolver(
    private val registry: ThemeRegistry = ThemeRegistry(),
    private val pageRegistry: PageRegistry = DefaultHostExtensionRegistry
) {

    fun resolve(request: ThemeResolveRequest): ResolvedAppearance {
        val pageId = extractPageId(request.scope)
        val pageDesc = if (pageId != null) pageRegistry.getPage(pageId) else null

        // 1. 宿主安全前置：播放器恒暗；伪装页独立隔离回退到内置默认
        val effectiveLight = if (pageDesc?.forceDark == true) false else request.isLightMode
        val degradedReasons = ArrayList<String>()
        if (pageDesc?.forceDark == true && request.isLightMode) {
            degradedReasons.add("HOST_GUARD: 页面 ${pageDesc.pageId} 强制恒暗")
        }

        val resolvedThemeId = when {
            pageDesc?.isolatedTheme == true -> BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT)
            pageId != null && request.pageThemeOverrides.containsKey(pageId) ->
                request.pageThemeOverrides.getValue(pageId)
            else -> request.activeThemeId
        }
        val unavailable = registry.unavailableReason(resolvedThemeId)
        val activeTheme = resolvedThemeId.takeIf { unavailable == null }?.let(registry::get)
            ?: registry.get(BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT))!!

        // 收集候选层列表：(layer, scope, sourceId, tokens)
        val layers = ArrayList<LayerCandidate>()

        // L1: HOST_DEFAULT
        val hostDefaultPalette = ColorScheme.paletteOf(ColorScheme.THEME_CLASSIC_TERMINAL, effectiveLight)
        layers.add(
            LayerCandidate(
                layer = ResolutionLayer.HOST_DEFAULT,
                scope = AppearanceScope.Global,
                sourceId = "host.default",
                tokens = hostDefaultTokens(hostDefaultPalette)
            )
        )

        // L2: PARENT_THEME（根 -> 直接父级）
        val chain = inheritanceChain(activeTheme)
        val partial = ThemeValidator.PARTIAL_CAPABILITY in activeTheme.manifest.requires
        fun pages(def: ThemeDefinition) = def.pageOverrides.filter { it.scope().matches(request.scope) }
            .sortedBy { it.scope().specificity }
        for (i in 0 until chain.size - 1) {
            val ancestor = chain[i]
            layers.add(
                LayerCandidate(
                    layer = ResolutionLayer.PARENT_THEME,
                    scope = AppearanceScope.Global,
                    sourceId = ancestor.manifest.id,
                    ownerId = ancestor.manifest.id, tokens = ancestor.tokensForMode(effectiveLight)
                )
            )
            if (partial) for (ov in pages(ancestor)) {
                layers.add(LayerCandidate(ResolutionLayer.PARENT_THEME, ov.scope(),
                    "${ancestor.manifest.id}#${ov.scope().stableKey}", ov.tokens, ancestor.manifest.id))
            }
        }

        // 若有独立风格叠加（如 M3/经典与配色正交组合），放入 CURRENT_THEME 下层
        val styleDef = if (pageDesc?.isolatedTheme == true) null else request.styleThemeId?.let { registry.get(it) }
        if (styleDef != null && styleDef.manifest.id != activeTheme.manifest.id &&
            (!partial || chain.none { it.manifest.id == styleDef.manifest.id })) {
            val style = LayerCandidate(
                layer = if (partial) ResolutionLayer.PARENT_THEME else ResolutionLayer.CURRENT_THEME,
                scope = AppearanceScope.Global, sourceId = styleDef.manifest.id,
                ownerId = styleDef.manifest.id, tokens = styleDef.tokensForMode(effectiveLight)
            )
            // 局部覆盖选择了明确的父包，不能用隐式 M3 风格覆盖父包的字体等字段。
            if (partial) layers.add(1, style) else layers.add(style)
        }

        // L3: CURRENT_THEME（全局 → 全局主题专属设置 → 更精确的局部页面/区域/组件覆盖）
        layers.add(
            LayerCandidate(
                layer = ResolutionLayer.CURRENT_THEME,
                scope = if (pageId != null && request.pageThemeOverrides.containsKey(pageId)) {
                    AppearanceScope.Page(pageId)
                } else {
                    AppearanceScope.Global
                },
                sourceId = activeTheme.manifest.id,
                ownerId = activeTheme.manifest.id, tokens = activeTheme.tokensForMode(effectiveLight)
            )
        )
        if (unavailable == null && pageDesc?.isolatedTheme != true && request.themeSettingsOverrides != DesignTokens()) {
            layers.add(
                LayerCandidate(
                    layer = ResolutionLayer.CURRENT_THEME,
                    scope = AppearanceScope.Global,
                    sourceId = "theme_settings:${activeTheme.manifest.id}",
                    ownerId = activeTheme.manifest.id, tokens = request.themeSettingsOverrides
                )
            )
        }
        val matchingPageOverrides = pages(activeTheme)
        for (ov in matchingPageOverrides) {
            layers.add(
                LayerCandidate(
                    layer = ResolutionLayer.CURRENT_THEME,
                    scope = ov.scope(),
                    sourceId = "${activeTheme.manifest.id}#${ov.scope().stableKey}",
                    ownerId = activeTheme.manifest.id, tokens = ov.tokens
                )
            )
        }

        // L4: COMPONENT_MIXIN（只引入对应组件相关字段，不污染全局配色/菜单）
        if (pageDesc?.isolatedTheme != true) {
            for ((compId, mixinThemeId) in request.componentMixins) {
                val mixinDef = registry.get(mixinThemeId) ?: continue
                val scopedTokens = filterComponentMixinTokens(compId, mixinDef.tokensForMode(effectiveLight))
                layers.add(
                    LayerCandidate(
                        layer = ResolutionLayer.COMPONENT_MIXIN,
                        scope = AppearanceScope.Global,
                        sourceId = "mixin:$compId@$mixinThemeId",
                        ownerId = mixinThemeId, tokens = scopedTokens
                    )
                )
            }
        }

        // L5: SCREEN_RULE（按继承链从父到子、按声明顺序匹配）
        for (themeInChain in chain) {
            for (rule in themeInChain.screenRules) {
                if (rule.matches(request.screen)) {
                    layers.add(
                        LayerCandidate(
                            layer = ResolutionLayer.SCREEN_RULE,
                            scope = AppearanceScope.Global,
                            sourceId = "${themeInChain.manifest.id}#rule:${rule.id}",
                            ownerId = themeInChain.manifest.id, tokens = rule.applyTokens
                        )
                    )
                }
            }
        }

        // L6: USER_OVERRIDE
        if (pageDesc?.isolatedTheme != true) {
            layers.add(
                LayerCandidate(
                    layer = ResolutionLayer.USER_OVERRIDE,
                    scope = request.scope,
                    sourceId = "user.override",
                    tokens = request.userOverrides
                )
            )
        }

        // L7: 只改变有外部覆盖的页面。混搭/风格包也不能绕开系统可读性保护。
        fun isExternal(def: ThemeDefinition?): Boolean = def != null && def.manifest.source != ThemeSource.BUILTIN
        val comfort = if (pageDesc?.isolatedTheme == true) WatchComfortPlan() else WatchComfortPlan.resolve(
            chain.lastOrNull { it.watchComfort != null }?.watchComfort, request.screen,
            isExternal(activeTheme) || isExternal(styleDef) || request.componentMixins.values.any { isExternal(registry.get(it)) }
        )
        if (comfort.highContrast) {
            val background = TokenValue.Explicit(if (effectiveLight) -1 else 0xff000000.toInt())
            val foreground = TokenValue.Explicit(if (effectiveLight) 0xff000000.toInt() else -1)
            val colors = ColorTokens(
                primary = foreground, primaryDark = foreground, primaryLight = foreground, secondary = foreground,
                background = background, card = background, surface = background, surfaceContainerHigh = background,
                surfaceContainerHighest = background, textPrimary = foreground, textSecondary = foreground,
                textTertiary = foreground, onPrimary = background, onSurface = foreground, link = foreground,
                error = foreground, warning = foreground, success = foreground, outlineVariant = foreground
            )
            // 字符串令牌不支持 ExplicitOff，以空路径明确撤下主题图片/字体。
            layers.add(LayerCandidate(ResolutionLayer.HOST_GUARD, AppearanceScope.Global, "host.guard.contrast",
                DesignTokens(colors = colors, effects = EffectTokens(backgroundAssetPath = TokenValue.Explicit("")))))
        }
        if (comfort.nativeLayout) {
            degradedReasons.add("HOST_GUARD: 可读性优先，使用原生布局与操作入口")
            layers.add(LayerCandidate(ResolutionLayer.HOST_GUARD, AppearanceScope.Global, "host.guard.type",
                DesignTokens(typography = TypographyTokens(fontAssetPath = TokenValue.Explicit("")))))
        }
        if (request.screen.shouldDegradeEffects || comfort.staticEffects || comfort.highContrast) {
            degradedReasons.add("HOST_GUARD: 低性能/低功耗或减弱动态、对比保护，关闭玻璃与氛围光")
            layers.add(
                LayerCandidate(
                    layer = ResolutionLayer.HOST_GUARD,
                    scope = AppearanceScope.Global,
                    sourceId = "host.guard.low_power",
                    tokens = DesignTokens(
                        effects = EffectTokens(
                            glassEnabled = TokenValue.ExplicitOff,
                            ambientGlowEnabled = TokenValue.ExplicitOff
                        )
                    )
                )
            )
        }

        // 逐令牌执行合并与溯源
        val primary = resolveInt(layers, hostDefaultPalette.PRIMARY) { it.colors.primary }
        val secondary = resolveInt(layers, hostDefaultPalette.SECONDARY) { it.colors.secondary }
        val background = resolveInt(layers, hostDefaultPalette.BACKGROUND) { it.colors.background }
        val surface = resolveInt(layers, hostDefaultPalette.SURFACE) { it.colors.surface }
        val card = resolveInt(layers, hostDefaultPalette.CARD) { it.colors.card }
        val textPrimary = resolveInt(layers, hostDefaultPalette.TEXT_PRIMARY) { it.colors.textPrimary }
        val textSecondary = resolveInt(layers, hostDefaultPalette.TEXT_SECONDARY) { it.colors.textSecondary }
        val onPrimary = resolveInt(layers, hostDefaultPalette.ON_PRIMARY) { it.colors.onPrimary }
        val error = resolveInt(layers, hostDefaultPalette.ERROR) { it.colors.error }
        val link = resolveInt(layers, hostDefaultPalette.LINK) { it.colors.link }

        val pageTitleSp = resolveFloat(layers, 14f) { it.typography.pageTitleSp }
        val cardTitleSp = resolveFloat(layers, 13f) { it.typography.cardTitleSp }
        val lineSpacing = resolveFloat(layers, 1.0f) { it.typography.lineSpacingMultiplier }
        val cardRadius = resolveFloat(layers, 6f) { it.shapes.cardRadiusDp }
        val buttonRadius = resolveFloat(layers, 6f) { it.shapes.buttonRadiusDp }
        val cardStroke = resolveFloat(layers, 0f) { it.shapes.cardStrokeDp }

        val glassEnabled = resolveBoolean(layers, false) { it.effects.glassEnabled }
        val glassPreset = resolveString(layers, GlassPreset.BALANCED) { it.effects.glassPreset }
        val ambientGlow = resolveBoolean(layers, false) { it.effects.ambientGlowEnabled }

        val switchKind = resolveSwitch(layers, SwitchWidgetKind.M3_MATERIAL_SWITCH) { it.components.switchWidgetKind }
        val menuStyle = resolveString(layers, MenuStyle.ICON) { it.components.menuStyle }
        val videoCardStyle = resolveString(layers, CardStyle.DEFAULT) { it.components.videoCardStyle }
        val fontAssetPath = resolveString(layers, "") { it.typography.fontAssetPath }
        val backgroundAssetPath = resolveString(layers, "") { it.effects.backgroundAssetPath }

        val mergedIcons = LinkedHashMap<String, String>()
        val mergedLayouts = LinkedHashMap<String, String>()
        val iconOwners = LinkedHashMap<String, String>()
        val layoutOwners = LinkedHashMap<String, String>()
        var cardSvgOwner = activeTheme.manifest.id
        var resolvedCardSvg: CardSvgDecoration? = null
        var resolvedLayout = ResolvedPageLayout()
        if (pageDesc?.isolatedTheme != true) {
            var tpl: String? = null
            val hidden = LinkedHashSet<String>()
            var order: List<String> = emptyList()
            for (ancestor in chain) {
                val owner = ancestor.manifest.id
                mergedIcons.putAll(ancestor.iconOverrides)
                for (key in ancestor.iconOverrides.keys) iconOwners[key] = owner
                mergedLayouts.putAll(ancestor.layoutOverrides)
                for (key in ancestor.layoutOverrides.keys) layoutOwners[key] = owner
                ancestor.cardSvg?.let { resolvedCardSvg = it; cardSvgOwner = owner }
                if (partial || ancestor === activeTheme) for (ov in pages(ancestor)) {
                    if (!ov.layoutTemplate.isNullOrBlank()) tpl = ov.layoutTemplate
                    hidden.addAll(ov.hiddenComponents)
                    if (ov.reorderedComponents.isNotEmpty()) order = ov.reorderedComponents
                    ov.cardSvg?.let { resolvedCardSvg = it; cardSvgOwner = owner }
                }
            }
            resolvedLayout = DeclarativeLayoutApplier.computeSafeLayoutPlan(
                pageDesc = pageDesc,
                rawHidden = hidden,
                rawOrder = order,
                rawTemplate = tpl
            )
        }

        fun assetOwner(value: TracedValue<String>): String = layers.lastOrNull {
            it.layer == value.winner.layer && it.sourceId == value.winner.sourceId && it.scope == value.winner.scope
        }?.ownerId ?: activeTheme.manifest.id
        fun inset(pick: (DesignTokens) -> TokenValue<Int>): Int? {
            if (!partial || pageDesc?.isolatedTheme == true) return null
            val result = resolveInt(layers, 0, pick)
            return result.value.takeIf { result.winner.layer != ResolutionLayer.HOST_DEFAULT }?.coerceIn(0, 30)
        }
        return ResolvedAppearance(
            themeId = activeTheme.manifest.id,
            scope = request.scope,
            isLightMode = effectiveLight,
            screen = request.screen,
            primaryColor = primary,
            secondaryColor = secondary,
            backgroundColor = background,
            surfaceColor = surface,
            cardColor = card,
            textPrimaryColor = textPrimary,
            textSecondaryColor = textSecondary,
            onPrimaryColor = onPrimary,
            errorColor = error,
            linkColor = link,
            pageTitleSp = pageTitleSp,
            cardTitleSp = cardTitleSp,
            lineSpacingMultiplier = lineSpacing,
            cardRadiusDp = cardRadius,
            buttonRadiusDp = buttonRadius,
            cardStrokeDp = cardStroke,
            glassEnabled = glassEnabled,
            glassPreset = glassPreset,
            ambientGlowEnabled = ambientGlow,
            switchWidgetKind = switchKind,
            menuStyle = menuStyle,
            videoCardStyle = videoCardStyle,
            fontAssetPath = fontAssetPath,
            backgroundAssetPath = backgroundAssetPath,
            iconOverrides = if (comfort.nativeLayout) emptyMap() else mergedIcons,
            layoutOverrides = if (comfort.nativeLayout) emptyMap() else mergedLayouts,
            cardSvg = if (comfort.nativeLayout || comfort.staticEffects) null else resolvedCardSvg,
            pageLayout = if (comfort.nativeLayout) ResolvedPageLayout() else resolvedLayout,
            watchComfort = comfort,
            // Only host code consumes these typed values; isolated/unknown pages and native accessibility
            // fallback must not acquire theme interactions. Inheritance is per module, not field-by-field.
            nativeModules = if (pageDesc == null || pageDesc.isolatedTheme || comfort.nativeLayout || unavailable != null)
                NativeThemeModules() else chain.fold(NativeThemeModules()) { parent, def ->
                    parent.overlay(def.nativeModules, def.manifest.id)
                }.let { modules -> modules.copy(player = modules.player.takeIf { pageId == "player.main" },
                    menu = modules.menu.takeIf { pageId == "menu.main" }) },
            degradedReasons = degradedReasons,
            fallbackReason = unavailable,
            layoutOwners = layoutOwners, iconOwners = iconOwners, cardSvgOwner = cardSvgOwner,
            fontOwner = assetOwner(fontAssetPath), backgroundOwner = assetOwner(backgroundAssetPath),
            paddingHPercent = inset { it.spacing.paddingHPercent },
            paddingTopPercent = inset { it.spacing.paddingTopPercent },
            paddingBottomPercent = inset { it.spacing.paddingBottomPercent }
        )
    }

    private data class LayerCandidate(
        val layer: ResolutionLayer,
        val scope: AppearanceScope,
        val sourceId: String,
        val tokens: DesignTokens,
        val ownerId: String? = null
    )

    private fun extractPageId(scope: AppearanceScope): String? = when (scope) {
        is AppearanceScope.Page -> scope.pageId
        is AppearanceScope.Region -> scope.pageId
        is AppearanceScope.Component -> scope.pageId
        else -> null
    }

    /** 返回继承链（从最顶层根祖先到 [theme] 本身）。 */
    private fun inheritanceChain(theme: ThemeDefinition): List<ThemeDefinition> {
        val rev = ArrayList<ThemeDefinition>()
        val seen = HashSet<String>()
        var cur: ThemeDefinition? = theme
        while (cur != null && seen.add(cur.manifest.id)) {
            rev.add(cur)
            val parentId = cur.manifest.extendsThemeId
            cur = if (parentId != null) registry.get(parentId) else null
        }
        rev.reverse()
        return rev
    }

    /** 组件混搭严格隔离：例如混入 card 包时只抽取卡片形状/描边/底色，不污染按钮或全局菜单。 */
    private fun filterComponentMixinTokens(componentId: String, src: DesignTokens): DesignTokens =
        when (componentId) {
            "card" -> DesignTokens(
                colors = ColorTokens(card = src.colors.card),
                shapes = ShapeTokens(
                    cardRadiusDp = src.shapes.cardRadiusDp,
                    cardStrokeDp = src.shapes.cardStrokeDp
                )
            )
            "button" -> DesignTokens(
                shapes = ShapeTokens(buttonRadiusDp = src.shapes.buttonRadiusDp)
            )
            "switch" -> DesignTokens(
                components = ComponentStyleTokens(switchWidgetKind = src.components.switchWidgetKind)
            )
            "video_card" -> DesignTokens(
                components = ComponentStyleTokens(videoCardStyle = src.components.videoCardStyle),
                typography = TypographyTokens(cardTitleSp = src.typography.cardTitleSp)
            )
            else -> DesignTokens()
        }

    private fun hostDefaultTokens(c: ColorScheme.ThemeColors): DesignTokens = DesignTokens(
        colors = ColorTokens(
            primary = TokenValue.Explicit(c.PRIMARY),
            secondary = TokenValue.Explicit(c.SECONDARY),
            background = TokenValue.Explicit(c.BACKGROUND),
            surface = TokenValue.Explicit(c.SURFACE),
            card = TokenValue.Explicit(c.CARD),
            textPrimary = TokenValue.Explicit(c.TEXT_PRIMARY),
            textSecondary = TokenValue.Explicit(c.TEXT_SECONDARY),
            onPrimary = TokenValue.Explicit(c.ON_PRIMARY),
            error = TokenValue.Explicit(c.ERROR),
            link = TokenValue.Explicit(c.LINK)
        ),
        typography = TypographyTokens(
            pageTitleSp = TokenValue.Explicit(14f),
            cardTitleSp = TokenValue.Explicit(13f),
            lineSpacingMultiplier = TokenValue.Explicit(1.0f)
        ),
        shapes = ShapeTokens(
            cardRadiusDp = TokenValue.Explicit(6f),
            buttonRadiusDp = TokenValue.Explicit(6f),
            cardStrokeDp = TokenValue.ExplicitZero
        ),
        effects = EffectTokens(
            glassEnabled = TokenValue.ExplicitOff,
            glassPreset = TokenValue.Explicit(GlassPreset.BALANCED),
            ambientGlowEnabled = TokenValue.ExplicitOff
        ),
        components = ComponentStyleTokens(
            switchWidgetKind = TokenValue.Explicit(SwitchWidgetKind.M3_MATERIAL_SWITCH),
            menuStyle = TokenValue.Explicit(MenuStyle.ICON),
            videoCardStyle = TokenValue.Explicit(CardStyle.DEFAULT)
        )
    )

    private fun resolveFloat(
        layers: List<LayerCandidate>,
        fallback: Float,
        selector: (DesignTokens) -> TokenValue<Float>
    ): TracedValue<Float> = resolveGeneric(layers, fallback, 0f, null, selector)

    private fun resolveInt(
        layers: List<LayerCandidate>,
        fallback: Int,
        selector: (DesignTokens) -> TokenValue<Int>
    ): TracedValue<Int> = resolveGeneric(layers, fallback, 0, null, selector)

    private fun resolveBoolean(
        layers: List<LayerCandidate>,
        fallback: Boolean,
        selector: (DesignTokens) -> TokenValue<Boolean>
    ): TracedValue<Boolean> = resolveGeneric(layers, fallback, false, false, selector)

    private fun resolveString(
        layers: List<LayerCandidate>,
        fallback: String,
        selector: (DesignTokens) -> TokenValue<String>
    ): TracedValue<String> = resolveGeneric(layers, fallback, "", null, selector)

    private fun resolveSwitch(
        layers: List<LayerCandidate>,
        fallback: SwitchWidgetKind,
        selector: (DesignTokens) -> TokenValue<SwitchWidgetKind>
    ): TracedValue<SwitchWidgetKind> = resolveGeneric(layers, fallback, fallback, null, selector)

    private fun <T> resolveGeneric(
        layers: List<LayerCandidate>,
        fallback: T,
        zeroValue: T,
        offValue: T?,
        selector: (DesignTokens) -> TokenValue<T>
    ): TracedValue<T> {
        var current = fallback
        var winner = OriginTraceEntry(
            layer = ResolutionLayer.HOST_DEFAULT,
            scope = AppearanceScope.Global,
            sourceId = "host.fallback",
            rawValue = TokenValue.Explicit(fallback),
            accepted = true,
            note = "宿主兜底默认值"
        )
        val trace = ArrayList<OriginTraceEntry>()
        for (cand in layers) {
            val token = selector(cand.tokens)
            when (token) {
                TokenValue.Unspecified -> continue
                TokenValue.Inherit -> {
                    trace.add(OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, false, "显式继承上层值"))
                }
                TokenValue.FollowTheme -> {
                    trace.add(OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, false, "跟随当前基础主题"))
                }
                TokenValue.ResetToDefault -> {
                    trace.add(OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, false, "用户重置为默认，保留下层生效值"))
                }
                TokenValue.ExplicitOff -> {
                    if (offValue != null) {
                        current = offValue
                        val entry = OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, true, "显式关闭")
                        winner = entry
                        trace.add(entry)
                    }
                }
                TokenValue.ExplicitZero -> {
                    current = zeroValue
                    val entry = OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, true, "显式零值")
                    winner = entry
                    trace.add(entry)
                }
                is TokenValue.Explicit<T> -> {
                    current = token.value
                    val entry = OriginTraceEntry(cand.layer, cand.scope, cand.sourceId, token, true, "显式覆盖为 ${token.value}")
                    winner = entry
                    trace.add(entry)
                }
            }
        }
        return TracedValue(value = current, winner = winner, trace = trace)
    }
}
