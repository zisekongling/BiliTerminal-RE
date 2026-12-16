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
        "theme_setting.$themeId.$settingId"

    /** 读取经过校验的主题专属设置值；若值缺失或非法则回落默认值并标注是否发生回退。 */
    fun readValidated(themeId: String, def: ThemeSettingDef): Pair<String, Boolean> {
        val raw = backing[storageKey(themeId, def.id)] ?: return def.defaultValue to false
        return if (isValidValue(def, raw)) {
            raw to false
        } else {
            backing[storageKey(themeId, def.id)] = def.defaultValue
            def.defaultValue to true
        }
    }

    /** 写入主题专属设置；非法值被拒绝并返回错误信息。 */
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
        return null
    }

    /** 将指定主题的所有专属设置恢复为默认值。 */
    fun resetTheme(themeId: String, defs: List<ThemeSettingDef>) {
        for (def in defs) {
            backing[storageKey(themeId, def.id)] = def.defaultValue
        }
    }

    /** 清理指定主题的持久化设置（卸载时调用）。 */
    fun clearTheme(themeId: String) {
        val prefix = "theme_setting.$themeId."
        val toRemove = backing.keys.filter { it.startsWith(prefix) }
        for (k in toRemove) backing.remove(k)
    }

    /** 主题升级迁移：按新定义逐项核验已存值，越界项自动重置默认并返回被重置的 settingId 列表。 */
    fun migrateAfterUpdate(themeId: String, newDefs: List<ThemeSettingDef>): List<String> {
        val resetIds = ArrayList<String>()
        for (def in newDefs) {
            val key = storageKey(themeId, def.id)
            val existing = backing[key] ?: continue
            if (!isValidValue(def, existing)) {
                backing[key] = def.defaultValue
                resetIds.add(def.id)
            }
        }
        return resetIds
    }

    private fun isValidValue(def: ThemeSettingDef, raw: String): Boolean = when (def.type) {
        ThemeSettingType.SWITCH -> raw == "true" || raw == "false"
        ThemeSettingType.SINGLE_CHOICE -> def.options.isEmpty() || raw in def.options
        ThemeSettingType.SLIDER, ThemeSettingType.NUMBER -> {
            val n = raw.toFloatOrNull() ?: return false
            val lo = def.min
            val hi = def.max
            !n.isNaN() && (lo == null || n >= lo) && (hi == null || n <= hi)
        }
        ThemeSettingType.COLOR -> Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$").matches(raw)
        ThemeSettingType.IMAGE, ThemeSettingType.FONT ->
            !raw.contains("..") && !raw.startsWith("/storage/") && !raw.startsWith("/data/user/")
        ThemeSettingType.SECTION -> true
    }
}
