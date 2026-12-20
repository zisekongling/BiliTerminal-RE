package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 仅在当前进程内有效的试用；截止时间使用单调时钟，不受用户调整系统时间影响。 */
data class TrialState(val candidateThemeId: String, val expiresAtMs: Long)

/** 主题存储不可变配置快照（原子切换与回滚的基本单元）。 */
data class ActiveThemeConfig(
    val activeThemeId: String = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
    val lastKnownGoodThemeId: String = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
    val pageThemeOverrides: Map<String, String> = emptyMap(),
    val componentMixins: Map<String, String> = emptyMap(),
    val trial: TrialState? = null,
    val revision: Int = 0,
    val moduleChoices: Map<ThemeModuleSlot, String> = emptyMap()
) {
    /** activeThemeId 始终是已确认的持久选择；只有渲染读取候选主题。 */
    val effectiveThemeId: String get() = trial?.candidateThemeId ?: activeThemeId
}

/**
 * P6 本地主题全生命周期管理器：
 *
 * 完整支持：导入校验 → 预览（不改生效配置）→ 试用（带超时撤销与崩溃守卫）→ 原子确认 →
 * 单页主题与单页恢复 → 组件混搭 → 更新/卸载依赖清理 → 脱敏导出 → 独立一键安全恢复。
 */
class ThemeStore(
    val registry: ThemeRegistry = ThemeRegistry(),
    val settingsStore: ThemeSettingsStore = ThemeSettingsStore(),
    // 固定「使用原生」只看已确认的内置配色，不受另一个主题的临时预览干扰。
    private val nativePaletteId: () -> String = {
        BuiltinThemeCatalog.schemeThemeId(SharedPreferencesUtil.getString(ColorScheme.PREF_KEY_THEME, ColorScheme.THEME_DEFAULT))
    }
) {
    private val defaultBuiltinId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT)
    @Volatile private var config: ActiveThemeConfig = ActiveThemeConfig(
        activeThemeId = defaultBuiltinId,
        lastKnownGoodThemeId = defaultBuiltinId
    )
    private val resolver = ThemeResolver(registry)

    fun currentConfig(): ActiveThemeConfig = config

    /** 只恢复已确认的主题；进程重启绝不恢复临时试用。 */
    internal fun restoreConfig(activeThemeId: String, lastKnownGoodThemeId: String) {
        val safeLastGood = if (registry.unavailableReason(lastKnownGoodThemeId) == null) lastKnownGoodThemeId else defaultBuiltinId
        config = config.copy(
            activeThemeId = activeThemeId.takeIf { registry.unavailableReason(it) == null } ?: safeLastGood,
            lastKnownGoodThemeId = safeLastGood,
            trial = null,
            revision = config.revision + 1
        )
    }

    /** 导入 `.rebtheme` 字节包：校验失败原样保留当前配置；升级时自动校验专属设置并回退越界项。 */
    @Synchronized
    fun importPackage(zipBytes: ByteArray): ThemeImportResult {
        val decoded = ThemePackageCodec.decodeZipBytes(
            bytes = zipBytes,
            source = ThemeSource.IMPORTED,
            lookupTheme = { id -> registry.get(id) }
        )
        if (!decoded.isSuccess) return decoded
        val def = decoded.definition!!
        val regRes = registry.register(def, allowSameSourceReplace = true)
        if (!regRes.isValid) {
            return ThemeImportResult(null, regRes)
        }
        // 原提供方升级后撤去槽位：锁在原生，不改绑其他包，后续重装也不自动接管。
        replaceMissingModules()
        settingsStore.migrateAfterUpdate(def.manifest.id, def.settings)
        settingsStore.reconcilePanelBinding(def)
        recoverUnavailable()
        return ThemeImportResult(def, regRes)
    }

    /** 预览候选主题：仅生成解析快照，绝不修改当前生效配置（同时应用该主题的专属设置绑定）。 */
    fun preview(
        candidateThemeId: String,
        scope: AppearanceScope = AppearanceScope.Global,
        isLightMode: Boolean = false,
        screen: ScreenProfile = ScreenProfile.defaultRoundWatch(),
        previewSettings: ThemeSettingsStore = settingsStore
    ): ResolvedAppearance {
        val candidateDef = registry.get(candidateThemeId)
        val settingTokens = if (candidateDef != null) {
            previewSettings.buildBoundTokens(candidateThemeId, candidateDef.settings)
        } else {
            DesignTokens()
        }
        return resolver.resolve(
            ThemeResolveRequest(
                activeThemeId = candidateThemeId,
                isLightMode = isLightMode,
                scope = scope,
                themeSettingsOverrides = settingTokens,
                screen = screen
            )
        )
    }

    /** 替换进程内的预览层，不碰原主题、单页覆盖或任何旧外观偏好。 */
    @Synchronized
    fun startTrial(candidateThemeId: String, nowMs: Long, durationMs: Long = 15_000L): Boolean {
        if (registry.unavailableReason(candidateThemeId) != null) return false
        config = config.copy(
            trial = TrialState(candidateThemeId, nowMs + durationMs.coerceAtLeast(1_000L)),
            revision = config.revision + 1
        )
        return true
    }

    /** 确认必须仍在有效期内，即使主线程繁忙、定时回调还未获得执行机会。 */
    @Synchronized
    fun confirmTrial(nowMs: Long): Boolean {
        val t = config.trial ?: return false
        if (nowMs >= t.expiresAtMs || registry.unavailableReason(t.candidateThemeId) != null) {
            cancelTrial()
            return false
        }
        config = config.copy(
            activeThemeId = t.candidateThemeId,
            lastKnownGoodThemeId = t.candidateThemeId,
            trial = null,
            revision = config.revision + 1
        )
        return true
    }

    /** 取消/超时只丢弃覆盖层，没有试用时不回写，更不会覆盖试用期间其他用户操作。 */
    @Synchronized
    fun cancelTrial(): Boolean {
        if (config.trial == null) return false
        config = config.copy(trial = null, revision = config.revision + 1)
        return true
    }

    @Synchronized
    fun expireTrial(nowMs: Long): Boolean {
        val t = config.trial ?: return false
        return nowMs >= t.expiresAtMs && cancelTrial()
    }

    /** 独立安全恢复入口（即使外部主题损坏或文字不可见，也能一键回到内置默认并清空局部覆盖）。 */
    @Synchronized
    fun safeRecoverToBuiltinDefault() {
        config = ActiveThemeConfig(
            activeThemeId = defaultBuiltinId,
            lastKnownGoodThemeId = defaultBuiltinId,
            pageThemeOverrides = emptyMap(),
            componentMixins = emptyMap(),
            trial = null,
            revision = config.revision + 1
        )
    }

    /** 为单个页面指定独立主题（不修改全局 activeThemeId）；传入 null 表示该页恢复跟随全局。 */
    @Synchronized
    fun setPageTheme(pageId: String, themeId: String?): Boolean {
        if (themeId != null && registry.unavailableReason(themeId) != null) return false
        val next = LinkedHashMap(config.pageThemeOverrides)
        if (themeId == null) next.remove(pageId) else next[pageId] = themeId
        config = config.copy(pageThemeOverrides = next, revision = config.revision + 1)
        return true
    }

    /** 组件级混搭：将某组件（如 `card`）指向另一套主题，传入 null 恢复跟随基础主题。 */
    @Synchronized
    fun setComponentMixin(componentId: String, themeId: String?): Boolean {
        if (themeId != null && registry.unavailableReason(themeId) != null) return false
        val next = LinkedHashMap(config.componentMixins)
        if (themeId == null) next.remove(componentId) else next[componentId] = themeId
        config = config.copy(componentMixins = next, revision = config.revision + 1)
        return true
    }

    /**
     * 卸载已安装主题：
     * - 内置主题不可卸载；
     * - 清理失效的单页覆盖和组件混搭，保留其他无关页面的独立设置；
     * - 若当前基础主题被卸载则自动回退到上一可用或内置默认主题。
     */
    @Synchronized
    fun uninstall(themeId: String): Pair<Boolean, List<String>> {
        val (removed, dependents) = registry.unregister(themeId)
        if (!removed) return false to emptyList()
        settingsStore.clearTheme(themeId)
        recoverUnavailable()
        return true to dependents
    }

    /** 父包卸载或更新依赖均重新检验，不重启已失效的试用，不删除子主题或子主题设置。 */
    @Synchronized
    private fun recoverUnavailable() {
        val nextPages = config.pageThemeOverrides.filterValues { registry.unavailableReason(it) == null }
        val nextMixins = config.componentMixins.filterValues { registry.unavailableReason(it) == null }
        val nextLastGood = config.lastKnownGoodThemeId.takeIf { registry.unavailableReason(it) == null } ?: defaultBuiltinId
        val nextActive = config.activeThemeId.takeIf { registry.unavailableReason(it) == null } ?: nextLastGood
        val nextTrial = config.trial?.takeIf { registry.unavailableReason(it.candidateThemeId) == null }
        config = config.copy(
            activeThemeId = nextActive,
            lastKnownGoodThemeId = nextLastGood,
            pageThemeOverrides = nextPages,
            componentMixins = nextMixins,
            moduleChoices = config.moduleChoices.mapValues { (_, id) ->
                if (id != ThemeModuleSlot.NATIVE && registry.unavailableReason(id) != null) ThemeModuleSlot.NATIVE else id
            },
            trial = nextTrial,
            revision = config.revision + 1
        )
    }

    /** 用户在宿主内逐槽选择，不会激活包或写回主题作者的设置。 */
    @Synchronized
    fun selectModule(slot: ThemeModuleSlot, id: String?): Boolean = selectModule(slot, id) { }

    /** 先写快照再发布；持久化失败不短暂套用、也不丢失原选择。 */
    @Synchronized internal fun selectModule(
        slot: ThemeModuleSlot, id: String?, beforeCommit: (ActiveThemeConfig) -> Unit
    ): Boolean {
        if (config.trial != null) return false
        if (id != null && id != ThemeModuleSlot.NATIVE && registry.get(id)?.let(slot::offeredBy) != true) return false
        val choices = config.moduleChoices.toMutableMap()
        if (id == null) choices.remove(slot) else choices[slot] = id
        if (choices == config.moduleChoices) return true
        val next = config.copy(moduleChoices = choices, revision = config.revision + 1)
        try { beforeCommit(next) } catch (_: java.io.IOException) { return false }
        config = next
        return true
    }

    @Synchronized private fun replaceMissingModules() {
        val next = config.moduleChoices.mapValues { (slot, id) ->
            if (id != ThemeModuleSlot.NATIVE && registry.get(id)?.let(slot::offeredBy) != true) ThemeModuleSlot.NATIVE else id
        }
        if (next != config.moduleChoices) config = config.copy(moduleChoices = next, revision = config.revision + 1)
    }

    /** 仅供相应原生表面查找自己的来源。资源和设置沿这个提供方解析，颜色仍取用户的配色槽。 */
    fun surfaceAppearance(slot: ThemeModuleSlot, base: ResolvedAppearance): ResolvedAppearance? {
        val expectedPage = when (slot) {
            ThemeModuleSlot.PLAYER -> "player.main"
            ThemeModuleSlot.MENU -> "menu.main"
            ThemeModuleSlot.PALETTE -> return null
        }
        if (base.scope != AppearanceScope.Page(expectedPage) || base.watchComfort.nativeLayout) return null
        val id = config.moduleChoices[slot] ?: return base
        val d = registry.get(id)?.takeIf(slot::offeredBy) ?: return null
        val donor = preview(d.manifest.id, base.scope, base.isLightMode, base.screen)
        // A protected donor can be picked even while the global theme is built-in and therefore
        // has no comfort flags. Never reinsert the raw donor layouts after its resolver cleared them.
        if (donor.watchComfort.nativeLayout) return null
        val ownLayouts = d.layoutOverrides.filterKeys { key ->
            if (slot == ThemeModuleSlot.MENU) key == MenuSurfaceContract.TARGET
            else key == PlayerHudContract.TARGET || key.startsWith("player.controls.")
        }
        // 只保留提供方自己声明或配置的文件路径。继承得到的路径即使在本包有同名文件也不借用。
        val owner = d.manifest.id
        fun ownFile(file: TracedValue<String>): TracedValue<String> {
            val src = file.winner.sourceId
            return if (file.value.isEmpty() || src == owner || src == "theme_settings:$owner" ||
                src.startsWith("$owner#")) file else file.copy(value = "")
        }
        return donor.withPalette(base).copy(
            nativeModules = NativeThemeModules(player = d.nativeModules.player.takeIf { slot == ThemeModuleSlot.PLAYER },
                menu = d.nativeModules.menu.takeIf { slot == ThemeModuleSlot.MENU }),
            layoutOverrides = ownLayouts, iconOverrides = d.iconOverrides, cardSvg = null,
            fontAssetPath = ownFile(donor.fontAssetPath), backgroundAssetPath = ownFile(donor.backgroundAssetPath)
        )
    }

    /** 兼容单态 HUD 与四态控制层；原生/缺包时不提供任何插件布局。 */
    internal fun playerModuleAppearance(screen: ScreenProfile, appearanceVersion: Int): ResolvedAppearance {
        val base = resolveCurrent(AppearanceScope.Page("player.main"), false, screen, appearanceVersion = appearanceVersion)
        return surfaceAppearance(ThemeModuleSlot.PLAYER, base)
            ?: base.copy(layoutOverrides = emptyMap(), layoutOwners = emptyMap(), iconOverrides = emptyMap(),
                iconOwners = emptyMap(), nativeModules = NativeThemeModules(), cardSvg = null,
                pageLayout = ResolvedPageLayout(), fontAssetPath = base.fontAssetPath.copy(value = ""),
                backgroundAssetPath = base.backgroundAssetPath.copy(value = ""))
    }

    /** 导出主题为可移植 `.rebtheme` 字节包（内置脱敏校验，不含隐私/账号/本机路径）。 */
    fun exportPackage(themeId: String, extraFiles: Map<String, ByteArray> = emptyMap()): ByteArray {
        val def = registry.get(themeId) ?: throw IllegalArgumentException("主题不存在：$themeId")
        return ThemePackageCodec.encodeZip(def, extraFiles)
    }

    /** 通知主题专属设置发生变更，递增 revision 触发页面缓存失效。 */
    @Synchronized
    fun notifySettingsChanged() {
        config = config.copy(revision = config.revision + 1)
    }

    /** 使用当前配置解析指定页面与屏幕下的最终外观（走 [PageAppearanceContext] 缓存）。 */
    fun resolveCurrent(
        scope: AppearanceScope = AppearanceScope.Global,
        isLightMode: Boolean = false,
        screen: ScreenProfile = ScreenProfile.defaultRoundWatch(),
        userOverrides: DesignTokens = DesignTokens(),
        appearanceVersion: Int = 0
    ): ResolvedAppearance {
        val current = config
        val pageId = when (scope) {
            is AppearanceScope.Page -> scope.pageId
            is AppearanceScope.Region -> scope.pageId
            is AppearanceScope.Component -> scope.pageId
            else -> null
        }
        val effectiveThemeId = if (pageId != null && current.pageThemeOverrides.containsKey(pageId)) {
            current.pageThemeOverrides.getValue(pageId)
        } else {
            current.effectiveThemeId
        }
        val effectiveDef = registry.get(effectiveThemeId)
        val settingTokens = if (effectiveDef != null) {
            settingsStore.buildBoundTokens(effectiveThemeId, effectiveDef.settings)
        } else {
            DesignTokens()
        }
        val req = ThemeResolveRequest(
            activeThemeId = current.effectiveThemeId,
            styleThemeId = null,
            isLightMode = isLightMode,
            scope = scope,
            pageThemeOverrides = current.pageThemeOverrides,
            componentMixins = current.componentMixins,
            userOverrides = userOverrides,
            themeSettingsOverrides = settingTokens,
            screen = screen
        )
        val choice = current.moduleChoices[ThemeModuleSlot.PALETTE]
        val isolated = pageId != null && DefaultHostExtensionRegistry.getPage(pageId)?.isolatedTheme == true
        val donor = if (choice == null || isolated) null else {
            val id = if (choice == ThemeModuleSlot.NATIVE) nativePaletteId() else choice
            registry.get(id)?.takeIf { ThemeModuleSlot.PALETTE.offeredBy(it) }
                ?: registry.get(nativePaletteId()) ?: registry.get(defaultBuiltinId)
        }
        val paletteRequest = donor?.let { d ->
            ThemeResolveRequest(
                activeThemeId = d.manifest.id, styleThemeId = null, isLightMode = isLightMode, screen = screen, scope = scope,
                themeSettingsOverrides = settingsStore.buildBoundTokens(d.manifest.id, d.settings), userOverrides = userOverrides
            )
        }
        // 混搭后的整张快照也进缓存；列表滚动不反复复制颜色与溯源链。
        return PageAppearanceContext.resolveCached(resolver, req, appearanceVersion, current.revision, paletteRequest,
            choice?.takeIf { it == donor?.manifest?.id })
    }
}
