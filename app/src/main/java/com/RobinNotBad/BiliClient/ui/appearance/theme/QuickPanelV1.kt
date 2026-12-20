package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONArray
import org.json.JSONObject

/** 主题声明展示参数和宿主目的地；输入能力由用户单独启用。 */
data class QuickPanelV1(
    val enabledSetting: String,
    val corner: String = "upperRight",
    val actions: List<String> = DEFAULT_ACTIONS,
    val distanceDp: Int = 32,
    val safeInsetDp: Int = 6,
    val slotStepDeg: Int = 18,
    val labels: Boolean = true,
    val labelSizeSp: Int = 12,
    val edgeFade: Boolean = true,
    val crownScroll: Boolean = false
) {
    companion object {
        val DEFAULT_ACTIONS = listOf("@shortcut/menu", "@shortcut/favorites", "@shortcut/watch_later", "@shortcut/history")
        private val fields = setOf("enabledSetting", "corner", "actions", "distanceDp", "safeInsetDp",
            "slotStepDeg", "labels", "labelSizeSp", "edgeFade", "crownScroll")
        private val settingId = Regex("[A-Za-z0-9_.-]{1,64}")

        fun decode(obj: JSONObject): QuickPanelV1 {
            require(obj.keys().asSequence().all { it in fields }) { "快捷面板包含未知字段" }
            val id = obj.opt("enabledSetting") as? String
            require(id != null && settingId.matches(id)) { "快捷面板必须引用本主题的独立开关" }
            val corner = if (obj.has("corner")) obj.opt("corner") else "upperRight"
            require(corner is String && corner in setOf("upperRight", "lowerRight", "both")) { "快捷面板角落无效" }
            fun num(key: String, default: Int, range: IntRange): Int {
                if (!obj.has(key)) return default
                val v = obj.opt(key)
                require((v is Int || v is Long) && (v as Number).toLong() in range.first.toLong()..range.last.toLong()) {
                    "快捷面板 ${key} 必须为 ${range} 范围内的整数" }
                return v.toInt()
            }
            fun flag(key: String, default: Boolean): Boolean = if (!obj.has(key)) default else
                (obj.opt(key) as? Boolean ?: throw IllegalArgumentException("快捷面板 ${key} 必须为布尔值"))
            val actions = if (!obj.has("actions")) DEFAULT_ACTIONS else {
                val a = obj.opt("actions") as? JSONArray ?: throw IllegalArgumentException("快捷面板 actions 必须为数组")
                require(a.length() in 1..DEFAULT_ACTIONS.size) { "快捷面板支持 1–4 个动作" }
                (0 until a.length()).map { i ->
                    val name = a.opt(i)
                    require(name is String && name in DEFAULT_ACTIONS) { "快捷面板动作不在宿主白名单" }
                    name
                }.also { require(it.distinct().size == it.size) { "快捷面板动作不能重复" } }
            }
            return QuickPanelV1(id, corner, actions, num("distanceDp", 32, 20..64), num("safeInsetDp", 6, 0..24),
                num("slotStepDeg", 18, 14..30), flag("labels", true), num("labelSizeSp", 12, 10..20),
                flag("edgeFade", true), flag("crownScroll", false))
        }
    }

    fun toJson() = JSONObject().apply {
        put("enabledSetting", enabledSetting); put("corner", corner); put("actions", JSONArray().apply { actions.forEach { put(it) } })
        put("distanceDp", distanceDp); put("safeInsetDp", safeInsetDp); put("slotStepDeg", slotStepDeg)
        put("labels", labels); put("labelSizeSp", labelSizeSp); put("edgeFade", edgeFade); put("crownScroll", crownScroll)
    }

    fun validateSettings(settings: List<ThemeSettingDef>): List<String> {
        val s = settings.singleOrNull { it.id == enabledSetting }
        return if (s?.type == ThemeSettingType.SWITCH && s.defaultValue == "false" && s.bindTarget == null) emptyList()
        else listOf("快捷面板需引用本主题无绑定、默认关闭的 switch：${enabledSetting}")
    }

    internal fun enabled(owner: ThemeDefinition, settings: ThemeSettingsStore): Boolean =
        owner.nativeModules.quickPanel?.enabledSetting == enabledSetting && validateSettings(owner.settings).isEmpty() &&
            settings.hasPanelGrant(owner.manifest.id, enabledSetting)

    /** 只复用同一提供方已通过验证的旧触发距离设置，不借用当前子包的同名设置。 */
    internal fun userDistance(owner: ThemeDefinition, settings: ThemeSettingsStore): Float {
        val old = owner.cornerShortcuts ?: return distanceDp.toFloat()
        if (old.validate(owner).isNotEmpty()) return distanceDp.toFloat()
        val slider = owner.settings.singleOrNull { it.id == old.distanceDp } ?: return distanceDp.toFloat()
        return settings.readValidated(owner.manifest.id, slider).first.toFloatOrNull()
            ?.takeIf { it.isFinite() && it in 20f..64f } ?: distanceDp.toFloat()
    }

    internal fun handles(value: Corner): Boolean = corner == "both" ||
        (value == Corner.TOP && corner == "upperRight") || (value == Corner.BOTTOM && corner == "lowerRight")
}
