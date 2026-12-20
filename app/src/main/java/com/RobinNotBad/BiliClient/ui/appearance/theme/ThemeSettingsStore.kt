package com.RobinNotBad.BiliClient.ui.appearance.theme

/**
 * 主题专属设置隔离存储（P6）：
 * - 按 `themeId` 独立命名空间持久化，绝不触碰应用全局偏好键；
 * - 读写前按 [ThemeSettingDef] 执行类型与范围校验，非法值或升级后越界自动回落默认值并返回告警；
 * - 支持单主题恢复默认与主题卸载清理。
 */
class ThemeSettingsStore(
    private val backing: MutableMap<String, String> = LinkedHashMap()
) {
    private fun storageKey(themeId: String, settingId: String): String =
        "theme_setting:$themeId:$settingId"

    // Host-only provenance; no theme setting ID (including a deliberately similar one)
    // can produce this storage key. The boolean setting alone is never sufficient.
    private val panelPrefix = "host_panel_consent:"
    private fun panelMarker(themeId: String) = panelPrefix + themeId

    @Synchronized
    internal fun hasPanelGrant(themeId: String, settingId: String): Boolean =
        backing[panelMarker(themeId)] == "$settingId:on" && backing[storageKey(themeId, settingId)] == "true"

    /** Different purpose or binding => revoke and remove any ordinary value under the new ID. */
    @Synchronized
    internal fun reconcilePanelBinding(def: ThemeDefinition, revoke: Boolean = false): Boolean {
        val id = def.manifest.id
        val marker = panelMarker(id)
        val previous = backing[marker]
        val key = def.nativeModules.quickPanel?.takeIf { it.validateSettings(def.settings).isEmpty() }?.enabledSetting
        if (key != null && !revoke && (previous == "$key:on" || previous == "$key:off")) {
            if (previous == "$key:on" && backing[storageKey(id, key)] == "true") return false
            val stale = backing.remove(storageKey(id, key)) != null
            backing[marker] = "$key:off"
            return stale || previous != "$key:off"
        }
        if (previous == null && key == null) return false
        previous?.substringBeforeLast(':')?.let { backing.remove(storageKey(id, it)) }
        if (key == null) backing.remove(marker) else {
            backing.remove(storageKey(id, key))
            backing[marker] = "$key:off"
        }
        return true
    }

    @Synchronized
    internal fun reconcilePanelBindings(definitions: List<ThemeDefinition>, revoke: Boolean = false): Boolean {
        var changed = false
        val installed = definitions.mapTo(HashSet()) { it.manifest.id }
        // Package files and state are written separately. Never revive a grant from a missing or invalid package.
        for (marker in backing.keys.filter { it.startsWith(panelPrefix) && it.removePrefix(panelPrefix) !in installed }) {
            val owner = marker.removePrefix(panelPrefix)
            backing.remove(marker)?.substringBeforeLast(':')?.let { backing.remove(storageKey(owner, it)) }
            changed = true
        }
        for (def in definitions) if (reconcilePanelBinding(def, revoke)) changed = true
        return changed
    }

    @Synchronized
    internal fun explicit(themeId: String, id: String): String? = backing[storageKey(themeId, id)]

    @Synchronized
    fun resetOne(themeId: String, def: ThemeSettingDef) {
        backing.remove(storageKey(themeId, def.id))
        val marker = panelMarker(themeId)
        if (backing[marker] == "${def.id}:on") backing[marker] = "${def.id}:off"
    }

    /** 点分隔的旧键可能有多种拆法；只能识别唯一归属时迁移，否则使用包默认。 */
    @Synchronized
    internal fun migrateLegacy(definitions: List<ThemeDefinition>) {
        val owners = mutableMapOf<String, MutableList<String>>()
        for (theme in definitions) for (setting in theme.settings) {
            val id = theme.manifest.id
            owners.getOrPut("theme_setting.$id.${setting.id}") { mutableListOf() }.add(storageKey(id, setting.id))
        }
        for (old in backing.keys.filter { it.startsWith("theme_setting.") }) {
            val value = backing.remove(old) ?: continue
            val target = owners[old]?.singleOrNull() ?: continue
            if (target !in backing) backing[target] = value
        }
    }

    /** 读取经过校验的主题专属设置值；若值缺失或非法则回落默认值并标注是否发生回退。 */
    @Synchronized
    fun readValidated(themeId: String, def: ThemeSettingDef): Pair<String, Boolean> {
        val raw = backing[storageKey(themeId, def.id)] ?: return def.defaultValue to false
        return if (isValidValue(def, raw)) {
            raw to false
        } else {
            def.defaultValue to true
        }
    }

    /** 写入主题专属设置；非法值被拒绝并返回错误信息。 */
    @Synchronized
    fun write(themeId: String, def: ThemeSettingDef, value: String): String? {
        if (def.bindTarget != null &&
            (def.bindTarget.startsWith("global.") || def.bindTarget.startsWith("prefs."))
        ) {
            return "禁止主题设置修改宿主全局偏好：${def.bindTarget}"
        }
        if (!isValidValue(def, value)) {
            return "设置项 ${def.id} 的取值非法：$value"
        }
        backing[storageKey(themeId, def.id)] = value
        val marker = panelMarker(themeId)
        if (backing[marker] == "${def.id}:off" || backing[marker] == "${def.id}:on") {
            val grant = def.type == ThemeSettingType.SWITCH && def.defaultValue == "false" && def.bindTarget == null && value == "true"
            backing[marker] = def.id + if (grant) ":on" else ":off"
        }
        return null
    }

    /** 将指定主题的所有专属设置恢复为默认值。 */
    @Synchronized
    fun resetTheme(themeId: String, defs: List<ThemeSettingDef>) {
        for (def in defs) {
            resetOne(themeId, def)
        }
    }

    /** 清理指定主题的持久化设置（卸载时调用）。 */
    @Synchronized
    fun clearTheme(themeId: String) {
        val prefix = "theme_setting:$themeId:"
        val toRemove = backing.keys.filter { it.startsWith(prefix) }
        for (k in toRemove) backing.remove(k)
        backing.remove(panelMarker(themeId))
    }

    /** 主题升级迁移：按新定义逐项核验已存值，越界项自动重置默认并返回被重置的 settingId 列表。 */
    @Synchronized
    fun migrateAfterUpdate(themeId: String, newDefs: List<ThemeSettingDef>): List<String> {
        val resetIds = ArrayList<String>()
        for (def in newDefs) {
            val key = storageKey(themeId, def.id)
            val existing = backing[key] ?: continue
            if (!isValidValue(def, existing)) {
                backing.remove(key)
                resetIds.add(def.id)
            }
        }
        return resetIds
    }

    /** 导出全部已保存的主题专属设置快照，供原子持久化落盘使用。 */
    @Synchronized
    fun exportAll(): Map<String, String> = LinkedHashMap(backing)

    /**
     * 将指定主题的所有声明式设置项按 `bindTarget` 转换为 [DesignTokens]，供 [ThemeResolver] 实时生效。
     * 仅允许绑定白名单内的视觉令牌，越权目标（如 `global.*` / `prefs.*`）静默忽略。
     */
    @Synchronized
    fun buildBoundTokens(themeId: String, defs: List<ThemeSettingDef>): DesignTokens {
        if (defs.isEmpty()) return DesignTokens()
        var colors = ColorTokens()
        var typography = TypographyTokens()
        var shapes = ShapeTokens()
        var effects = EffectTokens()
        var components = ComponentStyleTokens()
        var changed = false

        for (def in defs) {
            val target = def.bindTarget?.trim().orEmpty()
            if (target.isEmpty() || target.startsWith("global.") || target.startsWith("prefs.")) continue
            // 关键修复：仅当用户显式写入过该设置项时才产出覆写，
            // 未修改的默认项不强制覆盖主题内更精确的 pages[pageId] 单页规则！
            if (!backing.containsKey(storageKey(themeId, def.id))) continue
            val (value, invalid) = readValidated(themeId, def)
            if (invalid) continue
            when (target) {
                "colors.primary" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(primary = TokenValue.Explicit(it)); changed = true
                }
                "colors.secondary" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(secondary = TokenValue.Explicit(it)); changed = true
                }
                "colors.background" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(background = TokenValue.Explicit(it)); changed = true
                }
                "colors.surface" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(surface = TokenValue.Explicit(it)); changed = true
                }
                "colors.card" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(card = TokenValue.Explicit(it)); changed = true
                }
                "colors.textPrimary" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(textPrimary = TokenValue.Explicit(it)); changed = true
                }
                "colors.textSecondary" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(textSecondary = TokenValue.Explicit(it)); changed = true
                }
                "colors.link" -> parseHexColorOrNull(value)?.let {
                    colors = colors.copy(link = TokenValue.Explicit(it)); changed = true
                }
                "shapes.cardRadiusDp" -> value.toFloatOrNull()?.let { n ->
                    shapes = shapes.copy(cardRadiusDp = if (n == 0f) TokenValue.ExplicitZero else TokenValue.Explicit(n))
                    changed = true
                }
                "shapes.buttonRadiusDp" -> value.toFloatOrNull()?.let { n ->
                    shapes = shapes.copy(buttonRadiusDp = if (n == 0f) TokenValue.ExplicitZero else TokenValue.Explicit(n))
                    changed = true
                }
                "shapes.cardStrokeDp" -> value.toFloatOrNull()?.let { n ->
                    shapes = shapes.copy(cardStrokeDp = if (n == 0f) TokenValue.ExplicitZero else TokenValue.Explicit(n))
                    changed = true
                }
                "typography.pageTitleSp" -> value.toFloatOrNull()?.let { n ->
                    typography = typography.copy(pageTitleSp = TokenValue.Explicit(n)); changed = true
                }
                "typography.cardTitleSp" -> value.toFloatOrNull()?.let { n ->
                    typography = typography.copy(cardTitleSp = TokenValue.Explicit(n)); changed = true
                }
                "typography.lineSpacingMultiplier" -> value.toFloatOrNull()?.let { n ->
                    typography = typography.copy(lineSpacingMultiplier = TokenValue.Explicit(n)); changed = true
                }
                "typography.fontAsset" -> {
                    typography = typography.copy(fontAssetPath = TokenValue.Explicit(value)); changed = true
                }
                "effects.glassEnabled" -> {
                    effects = effects.copy(glassEnabled = if (value == "true") TokenValue.Explicit(true) else TokenValue.ExplicitOff)
                    changed = true
                }
                "effects.ambientGlowEnabled" -> {
                    effects = effects.copy(ambientGlowEnabled = if (value == "true") TokenValue.Explicit(true) else TokenValue.ExplicitOff)
                    changed = true
                }
                "effects.backgroundAsset" -> {
                    effects = effects.copy(backgroundAssetPath = TokenValue.Explicit(value)); changed = true
                }
                "components.menuStyle" -> {
                    components = components.copy(menuStyle = TokenValue.Explicit(value)); changed = true
                }
                "components.videoCardStyle" -> {
                    components = components.copy(videoCardStyle = TokenValue.Explicit(value)); changed = true
                }
            }
        }
        return if (changed) {
            DesignTokens(colors = colors, typography = typography, shapes = shapes, effects = effects, components = components)
        } else {
            DesignTokens()
        }
    }

    private fun parseHexColorOrNull(raw: String): Int? {
        val clean = raw.trim().removePrefix("#")
        return when (clean.length) {
            6 -> ("FF$clean").toLongOrNull(16)?.toInt()
            8 -> clean.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    private fun isValidValue(def: ThemeSettingDef, raw: String): Boolean {
        return when (def.type) {
            ThemeSettingType.SWITCH -> raw == "true" || raw == "false"
            ThemeSettingType.SINGLE_CHOICE -> def.options.isEmpty() || raw in def.options
            ThemeSettingType.SLIDER, ThemeSettingType.NUMBER -> {
                val n = raw.toFloatOrNull() ?: return false
                val lo = def.min
                val hi = def.max
                n.isFinite() && (lo == null || n >= lo) && (hi == null || n <= hi)
            }
            ThemeSettingType.COLOR -> Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$").matches(raw)
            ThemeSettingType.IMAGE, ThemeSettingType.FONT ->
                !raw.contains("..") && !raw.startsWith("/storage/") && !raw.startsWith("/data/user/")
            ThemeSettingType.SECTION -> true
        }
    }
}
