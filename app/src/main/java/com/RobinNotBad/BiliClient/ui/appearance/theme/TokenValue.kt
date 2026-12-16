package com.RobinNotBad.BiliClient.ui.appearance.theme

/**
 * 主题属性值的六种显式语义（另含用户撤回覆盖的 [ResetToDefault]）。
 *
 * 严禁用 `null` 或 `0` 混淆「未指定 / 继承 / 跟随主题 / 显式关闭 / 显式零值」：
 * 例如「卡片圆角未指定」应继续继承父主题，而「卡片圆角显式设为 0dp」必须覆盖父主题为直角。
 */
sealed class TokenValue<out T> {
    /** 未指定：不覆盖下层来源。 */
    object Unspecified : TokenValue<Nothing>() {
        override fun toString(): String = "Unspecified"
    }

    /** 显式继承父主题或外层作用域。 */
    object Inherit : TokenValue<Nothing>() {
        override fun toString(): String = "Inherit"
    }

    /** 显式跟随当前基础主题。 */
    object FollowTheme : TokenValue<Nothing>() {
        override fun toString(): String = "FollowTheme"
    }

    /** 显式关闭（优先级高于下层开启态，如在局部页面关闭玻璃或光晕）。 */
    object ExplicitOff : TokenValue<Nothing>() {
        override fun toString(): String = "ExplicitOff"
    }

    /** 显式零值（如显式 `0dp` 圆角或 `0dp` 描边，区分于未指定）。 */
    object ExplicitZero : TokenValue<Nothing>() {
        override fun toString(): String = "ExplicitZero"
    }

    /** 显式撤回用户覆盖，恢复为下层最新生效值。 */
    object ResetToDefault : TokenValue<Nothing>() {
        override fun toString(): String = "ResetToDefault"
    }

    /** 显式声明的具体取值。 */
    data class Explicit<T>(val value: T) : TokenValue<T>()

    fun isSpecified(): Boolean = this !is Unspecified
}

/**
 * 主题来源合并优先级（由低到高，ordinal 越大优先级越高）。
 */
enum class ResolutionLayer {
    HOST_DEFAULT,
    PARENT_THEME,
    CURRENT_THEME,
    COMPONENT_MIXIN,
    SCREEN_RULE,
    USER_OVERRIDE,
    HOST_GUARD
}

/**
 * 五级外观作用域：全局 → 模块 → 页面 → 区域 → 组件。
 * 同一来源层内，[specificity] 越大优先级越高。
 */
sealed class AppearanceScope(val specificity: Int) {
    abstract val stableKey: String

    object Global : AppearanceScope(0) {
        override val stableKey: String = "global"
    }

    data class Module(val moduleId: String) : AppearanceScope(1) {
        override val stableKey: String get() = "module:$moduleId"
    }

    data class Page(val pageId: String) : AppearanceScope(2) {
        override val stableKey: String get() = "page:$pageId"
    }

    data class Region(val pageId: String, val regionId: String) : AppearanceScope(3) {
        override val stableKey: String get() = "region:$pageId/$regionId"
    }

    data class Component(val pageId: String, val regionId: String, val componentId: String) : AppearanceScope(4) {
        override val stableKey: String get() = "component:$pageId/$regionId/$componentId"
    }

    /** 判断本作用域是否命中目标上下文。 */
    fun matches(target: AppearanceScope): Boolean = when (this) {
        is Global -> true
        is Module -> target is Module && target.moduleId == moduleId
        is Page -> when (target) {
            is Page -> target.pageId == pageId
            is Region -> target.pageId == pageId
            is Component -> target.pageId == pageId
            else -> false
        }
        is Region -> when (target) {
            is Region -> target.pageId == pageId && target.regionId == regionId
            is Component -> target.pageId == pageId && target.regionId == regionId
            else -> false
        }
        is Component -> target is Component &&
            target.pageId == pageId &&
            target.regionId == regionId &&
            target.componentId == componentId
    }
}

/** 属性解析链路中的单步记录（用于 Debug 审计与覆盖溯源）。 */
data class OriginTraceEntry(
    val layer: ResolutionLayer,
    val scope: AppearanceScope,
    val sourceId: String,
    val rawValue: TokenValue<*>,
    val accepted: Boolean,
    val note: String
)

/** 带完整来源追踪的已解析属性值。 */
data class TracedValue<T>(
    val value: T,
    val winner: OriginTraceEntry,
    val trace: List<OriginTraceEntry>
)
