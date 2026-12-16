package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme

/** 试用态持久化记录：用于在超时或启动崩溃后自动回滚到上次已知可用配置。 */
data class TrialState(
    val candidateThemeId: String,
    val previousThemeId: String,
    val startedAtMs: Long,
    val expiresAtMs: Long,
    val crashGuardArmed: Boolean
)

/** 主题存储不可变配置快照（原子切换与回滚的基本单元）。 */
data class ActiveThemeConfig(
    val activeThemeId: String = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
    val lastKnownGoodThemeId: String = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT),
    val pageThemeOverrides: Map<String, String> = emptyMap(),
    val componentMixins: Map<String, String> = emptyMap(),
    val trial: TrialState? = null,
    val revision: Int = 0
)

/**
 * P6 本地主题全生命周期管理器：
 *
 * 完整支持：导入校验 → 预览（不改生效配置）→ 试用（带超时撤销与崩溃守卫）→ 原子确认 →
 * 单页主题与单页恢复 → 组件混搭 → 更新/卸载依赖清理 → 脱敏导出 → 独立一键安全恢复。
 */
class ThemeStore(
    val registry: ThemeRegistry = ThemeRegistry(),
    val settingsStore: ThemeSettingsStore = ThemeSettingsStore()
) {
    private val defaultBuiltinId = BuiltinThemeCatalog.schemeThemeId(ColorScheme.THEME_DEFAULT)
    private var config: ActiveThemeConfig = ActiveThemeConfig(
        activeThemeId = defaultBuiltinId,
        lastKnownGoodThemeId = defaultBuiltinId
    )
    private val resolver = ThemeResolver(registry)

    fun currentConfig(): ActiveThemeConfig = config

    /**
     * 从持久化记录原样恢复生效主题、上次可用主题与试用态，不通过「试用 + 确认」绕路改写 `lastKnownGoodThemeId`。
     * 已丢失的候选主题会被丢弃，缺失的 active 回落到上次可用主题或内置默认。
     */
    internal fun restoreConfig(activeThemeId: String, lastKnownGoodThemeId: String, trial: TrialState?) {
        val safeLastGood = if (registry.get(lastKnownGoodThemeId) != null) lastKnownGoodThemeId else defaultBuiltinId
        val safeTrial = trial?.takeIf { registry.get(it.candidateThemeId) != null }
        val safeActive = when {
            safeTrial != null -> safeTrial.candidateThemeId
            registry.get(activeThemeId) != null -> activeThemeId
            else -> safeLastGood
        }
        config = config.copy(
            activeThemeId = safeActive,
            lastKnownGoodThemeId = safeLastGood,
            trial = safeTrial,
            revision = config.revision + 1
        )
    }

    /** 导入 `.rebtheme` 字节包：校验失败原样保留当前配置；升级时自动校验专属设置并回退越界项。 */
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
        settingsStore.migrateAfterUpdate(def.manifest.id, def.settings)
        config = config.copy(revision = config.revision + 1)
        return ThemeImportResult(def, regRes)
    }

    /** 预览候选主题：仅生成解析快照，绝不修改当前生效配置（同时应用该主题的专属设置绑定）。 */
    fun preview(
        candidateThemeId: String,
        scope: AppearanceScope = AppearanceScope.Global,
        isLightMode: Boolean = false,
        screen: ScreenProfile = ScreenProfile.defaultRoundWatch()
    ): ResolvedAppearance {
        val candidateDef = registry.get(candidateThemeId)
        val settingTokens = if (candidateDef != null) {
            settingsStore.buildBoundTokens(candidateThemeId, candidateDef.settings)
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

    /**
     * 开始试用主题：先锁定 `lastKnownGoodThemeId` 与 `crashGuardArmed = true`，
     * 再切换至候选主题；超时未确认或下次启动时崩溃守卫仍开启则自动撤销。
     */
    fun startTrial(candidateThemeId: String, nowMs: Long, durationMs: Long = 15_000L): Boolean {
        if (registry.get(candidateThemeId) == null) return false
        val safePrev = if (config.trial != null) {
            config.trial!!.previousThemeId
        } else {
            config.activeThemeId
        }
        val trial = TrialState(
            candidateThemeId = candidateThemeId,
            previousThemeId = safePrev,
            startedAtMs = nowMs,
            expiresAtMs = nowMs + durationMs.coerceAtLeast(1_000L),
            crashGuardArmed = true
        )
        config = config.copy(
            activeThemeId = candidateThemeId,
            lastKnownGoodThemeId = safePrev,
            trial = trial,
            revision = config.revision + 1
        )
        return true
    }

    /** 用户确认试用：原子化晋升候选主题为正式生效与最新可用配置，解除崩溃守卫。 */
    fun confirmTrial(): Boolean {
        val t = config.trial ?: return false
        if (registry.get(t.candidateThemeId) == null) {
            return rollbackToLastKnownGood()
        }
        config = config.copy(
            activeThemeId = t.candidateThemeId,
            lastKnownGoodThemeId = t.candidateThemeId,
            trial = null,
            revision = config.revision + 1
        )
        return true
    }

    /** 用户手动取消试用或试用超时/崩溃自动回滚。 */
    fun rollbackToLastKnownGood(): Boolean {
        val fallback = if (registry.get(config.lastKnownGoodThemeId) != null) {
            config.lastKnownGoodThemeId
        } else {
            defaultBuiltinId
        }
        config = config.copy(
            activeThemeId = fallback,
            trial = null,
            revision = config.revision + 1
        )
        return true
    }

    /**
     * 启动/定时巡检：
     * - [isColdStart] 为 true 且存在 `crashGuardArmed` 试用态，说明上次试用期间异常退出 → 立即自动回滚；
     * - 若当前时间已超过 `expiresAtMs` → 试用超时自动撤销。
     * 返回是否触发了自动恢复。
     */
    fun checkAutoRecovery(nowMs: Long, isColdStart: Boolean = false): Boolean {
        val t = config.trial ?: return false
        if ((isColdStart && t.crashGuardArmed) || nowMs >= t.expiresAtMs) {
            rollbackToLastKnownGood()
            return true
        }
        return false
    }

    /** 独立安全恢复入口（即使外部主题损坏或文字不可见，也能一键回到内置默认并清空局部覆盖）。 */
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
    fun setPageTheme(pageId: String, themeId: String?): Boolean {
        if (themeId != null && registry.get(themeId) == null) return false
        val next = LinkedHashMap(config.pageThemeOverrides)
        if (themeId == null) next.remove(pageId) else next[pageId] = themeId
        config = config.copy(pageThemeOverrides = next, revision = config.revision + 1)
        return true
    }

    /** 组件级混搭：将某组件（如 `card`）指向另一套主题，传入 null 恢复跟随基础主题。 */
    fun setComponentMixin(componentId: String, themeId: String?): Boolean {
        if (themeId != null && registry.get(themeId) == null) return false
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
    fun uninstall(themeId: String): Pair<Boolean, List<String>> {
        val (removed, dependents) = registry.unregister(themeId)
        if (!removed) return false to emptyList()
        settingsStore.clearTheme(themeId)
        val nextPages = config.pageThemeOverrides.filterValues { it != themeId }
        val nextMixins = config.componentMixins.filterValues { it != themeId }
        val nextLastGood = if (config.lastKnownGoodThemeId == themeId) defaultBuiltinId else config.lastKnownGoodThemeId
        val nextActive = if (config.activeThemeId == themeId) nextLastGood else config.activeThemeId
        val nextTrial = config.trial?.takeIf { it.candidateThemeId != themeId }
        config = config.copy(
            activeThemeId = nextActive,
            lastKnownGoodThemeId = nextLastGood,
            pageThemeOverrides = nextPages,
            componentMixins = nextMixins,
            trial = nextTrial,
            revision = config.revision + 1
        )
        return true to dependents
    }

    /** 导出主题为可移植 `.rebtheme` 字节包（内置脱敏校验，不含隐私/账号/本机路径）。 */
    fun exportPackage(themeId: String, extraFiles: Map<String, ByteArray> = emptyMap()): ByteArray {
        val def = registry.get(themeId) ?: throw IllegalArgumentException("主题不存在：$themeId")
        return ThemePackageCodec.encodeZip(def, extraFiles)
    }

    /** 通知主题专属设置发生变更，递增 revision 触发页面缓存失效。 */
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
        val pageId = when (scope) {
            is AppearanceScope.Page -> scope.pageId
            is AppearanceScope.Region -> scope.pageId
            is AppearanceScope.Component -> scope.pageId
            else -> null
        }
        val effectiveThemeId = if (pageId != null && config.pageThemeOverrides.containsKey(pageId)) {
            config.pageThemeOverrides.getValue(pageId)
        } else {
            config.activeThemeId
        }
        val effectiveDef = registry.get(effectiveThemeId)
        val settingTokens = if (effectiveDef != null) {
            settingsStore.buildBoundTokens(effectiveThemeId, effectiveDef.settings)
        } else {
            DesignTokens()
        }
        val req = ThemeResolveRequest(
            activeThemeId = config.activeThemeId,
            styleThemeId = null,
            isLightMode = isLightMode,
            scope = scope,
            pageThemeOverrides = config.pageThemeOverrides,
            componentMixins = config.componentMixins,
            userOverrides = userOverrides,
            themeSettingsOverrides = settingTokens,
            screen = screen
        )
        return PageAppearanceContext.resolveCached(
            resolver = resolver,
            request = req,
            appearanceVersion = appearanceVersion,
            storeRevision = config.revision
        )
    }
}
