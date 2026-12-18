package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.R

/**
 * 统一主题注册表：管理内置主题、用户主题与导入主题。
 *
 * 规则：
 * - 同 ID 不同来源禁止静默覆盖（防止第三方主题冒充或劫持 `builtin.*`）；
 * - 注册前强制过 [ThemeValidator.validateDefinition]；
 * - 卸载时返回依赖该主题的子主题列表，由上层提示或安全回退。
 */
class ThemeRegistry(
    private val pageRegistry: PageRegistry = DefaultHostExtensionRegistry,
    private val actionRegistry: ActionRegistry = DefaultHostExtensionRegistry
) {
    private val themes = LinkedHashMap<String, ThemeDefinition>()

    init {
        for (def in BuiltinThemeCatalog.buildAll()) {
            themes[def.manifest.id] = def
        }
    }

    fun get(id: String): ThemeDefinition? = themes[id]

    /** 旧包继续按 v1 解析；显式要求局部覆盖的包必须拥有完整父链才能生效。 */
    fun unavailableReason(id: String): ThemeMessage? {
        val root = get(id) ?: return ThemeMessage(R.string.msg_theme_unavailable_missing, listOf(id))
        if (ThemeValidator.PARTIAL_CAPABILITY !in root.manifest.requires) return null
        val seen = linkedSetOf(id)
        var parent = root.manifest.extendsThemeId
        while (parent != null) {
            if (!seen.add(parent)) {
                return ThemeMessage(R.string.msg_theme_unavailable_cycle, listOf("${seen.joinToString(" -> ")} -> $parent"))
            }
            val next = get(parent) ?: return ThemeMessage(
                R.string.msg_theme_unavailable_dependency,
                listOf(seen.joinToString(" -> "))
            )
            parent = next.manifest.extendsThemeId
        }
        return null
    }

    fun all(): List<ThemeDefinition> = themes.values.toList()

    fun register(definition: ThemeDefinition, allowSameSourceReplace: Boolean = true): ThemeValidationResult {
        val id = definition.manifest.id
        val existing = themes[id]
        if (existing != null) {
            if (existing.manifest.source != definition.manifest.source) {
                return ThemeValidationResult(
                    errors = listOf("同 ID 不同来源冲突：$id 已有来源 ${existing.manifest.source}，拒绝被 ${definition.manifest.source} 覆盖"),
                    warnings = emptyList()
                )
            }
            if (!allowSameSourceReplace) {
                return ThemeValidationResult(
                    errors = listOf("主题 ID 已存在：$id"),
                    warnings = emptyList()
                )
            }
        }
        val validation = ThemeValidator.validateDefinition(
            definition = definition,
            lookupTheme = { lookupId -> if (lookupId == id) definition else themes[lookupId] },
            pageRegistry = pageRegistry,
            actionRegistry = actionRegistry
        )
        if (validation.isValid) {
            // 后装（或升级）父包也不能让原本合法的子链越过深度上限。先检查，再原子替换。
            for (childId in dependentsOf(id)) {
                val child = themes.getValue(childId)
                val checked = ThemeValidator.validateDefinition(child,
                    { key -> if (key == id) definition else themes[key] }, pageRegistry, actionRegistry)
                if (!checked.isValid) return checked
            }
            themes[id] = definition
        }
        return validation
    }

    /** 列出直接或间接继承 [themeId] 的所有主题 ID。 */
    fun dependentsOf(themeId: String): List<String> {
        val out = LinkedHashSet<String>()
        val queue = ArrayList<String>()
        queue.add(themeId)
        var cursor = 0
        while (cursor < queue.size) {
            val parentId = queue[cursor++]
            for (def in themes.values) {
                val id = def.manifest.id
                if (def.manifest.extendsThemeId == parentId && id != themeId && out.add(id)) {
                    queue.add(id)
                }
            }
        }
        return out.toList()
    }

    /** 卸载非内置主题；内置主题不可卸载。返回受影响的子主题列表。 */
    fun unregister(themeId: String): Pair<Boolean, List<String>> {
        val existing = themes[themeId] ?: return false to emptyList()
        if (existing.manifest.source == ThemeSource.BUILTIN) {
            return false to emptyList()
        }
        val deps = dependentsOf(themeId)
        themes.remove(themeId)
        return true to deps
    }
}
