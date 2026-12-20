package com.RobinNotBad.BiliClient.ui.appearance.theme

import com.RobinNotBad.BiliClient.util.SettingsKeys

/** 模块导出校验的稳定错误码；界面层负责映射到 strings.xml 中的本地化文案。 */
enum class ThemeModuleExportError(val code: String) {
    DUPLICATE("duplicate"),
    UNKNOWN("unknown"),
    MISSING_PAYLOAD("missing_payload");

    fun encode(detail: String = ""): String =
        PREFIX + code + if (detail.isEmpty()) "" else ":$detail"

    companion object {
        private const val PREFIX = "theme.module_export."

        fun decode(raw: String): Pair<ThemeModuleExportError, String>? {
            if (!raw.startsWith(PREFIX)) return null
            val body = raw.removePrefix(PREFIX)
            val separator = body.indexOf(':')
            val name = if (separator < 0) body else body.substring(0, separator)
            val error = values().firstOrNull { it.code == name } ?: return null
            return error to if (separator < 0) "" else body.substring(separator + 1)
        }
    }
}

/** 这些是宿主提供的展示位置，不是可执行插件、数据访问或包间继承。 */
enum class ThemeModuleSlot(val key: String) {
    PLAYER(SettingsKeys.PLAYER), MENU("menu"), PALETTE("palette");

    /** 只认可包内实际提供的数据；不让子主题借用父包身份“导出”一个空槽位。 */
    fun hasPayload(d: ThemeDefinition): Boolean = when (this) {
        // 独立四态画面与旧单态 HUD 都是实际可挂载的模块。
        PLAYER -> PlayerHudContract.TARGET in d.layoutOverrides ||
            (d.nativeModules.player != null && PlayerControlScene.targets.all { it in d.layoutOverrides })
        MENU -> MenuSurfaceContract.TARGET in d.layoutOverrides
        PALETTE -> d.darkTokens.colors != ColorTokens() || d.lightTokens.colors != ColorTokens()
    }

    fun offeredBy(d: ThemeDefinition): Boolean =
        hasPayload(d) && d.manifest.moduleExports?.contains(key) != false

    companion object {
        const val CAPABILITY = "theme.module_mix_v1"
        // 不可能与真实包 ID 冲突。不设键 = 跟随；选择原生与取消选择绝不等价。
        const val NATIVE = "@native"

        fun validate(d: ThemeDefinition): List<String> {
            val names = d.manifest.moduleExports ?: return emptyList()
            if (names.size != names.toSet().size) return listOf(ThemeModuleExportError.DUPLICATE.encode())
            return names.mapNotNull { name ->
                val s = values().firstOrNull { it.key == name }
                when {
                    s == null -> ThemeModuleExportError.UNKNOWN.encode(name)
                    !s.hasPayload(d) -> ThemeModuleExportError.MISSING_PAYLOAD.encode(name)
                    else -> null
                }
            }
        }
    }
}

/** 只取颜色，不从配色提供方引入布局、字体、图标或其他静态文件路径。 */
internal fun ResolvedAppearance.withPalette(p: ResolvedAppearance, selectedId: String? = null): ResolvedAppearance {
    // 原生控件会忽略普通内置主题的获胜颜色；若用户明确选了单独的色包（包括内置色包），
    // 颜色是组件混搭的显式来源。保留原始解析轨迹，且不提升宿主保护和用户覆写的优先级。
    fun chosen(v: TracedValue<Int>): TracedValue<Int> {
        if (selectedId == null || v.winner.layer == ResolutionLayer.USER_OVERRIDE ||
            v.winner.layer == ResolutionLayer.HOST_GUARD) return v
        val applied = OriginTraceEntry(ResolutionLayer.COMPONENT_MIXIN, p.scope, selectedId,
            TokenValue.Explicit(v.value), true, "所选配色模块")
        return TracedValue(v.value, applied, v.trace + applied)
    }
    return copy(
        primaryColor = chosen(p.primaryColor), secondaryColor = chosen(p.secondaryColor),
        backgroundColor = chosen(p.backgroundColor), surfaceColor = chosen(p.surfaceColor),
        cardColor = chosen(p.cardColor), textPrimaryColor = chosen(p.textPrimaryColor),
        textSecondaryColor = chosen(p.textSecondaryColor), onPrimaryColor = chosen(p.onPrimaryColor),
        errorColor = chosen(p.errorColor), linkColor = chosen(p.linkColor)
    )
}
