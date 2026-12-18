package com.RobinNotBad.BiliClient.ui.appearance.theme

/**
 * 为未来通用插件系统预留的四项宿主契约（`2026-12-16-theme-plugins.md` §3.2）。
 *
 * 严格边界：
 * - 在通用插件系统落地之前，主题插件只能修饰/重排页面原本已有的组件与操作；
 * - 禁止跨页引入其他页面的功能入口；
 * - 禁止隐藏必留入口（如返回键）；
 * - 不暴露 Activity 类名或 Android XML 资源 ID，全部使用稳定逻辑 ID。
 */
data class PageDescriptor(
    val pageId: String,
    val moduleId: String,
    val forceDark: Boolean = false,
    val isolatedTheme: Boolean = false,
    val allowedRegions: Set<String> = emptySet(),
    val allowedComponents: Set<String> = emptySet(),
    val requiredComponents: Set<String> = setOf("topbar_back"),
    val allowedTemplates: Set<String> = setOf("default")
)

data class ComponentDescriptor(
    val componentId: String,
    val supportedStates: Set<String> = setOf("default", "pressed", "disabled"),
    val styleableProperties: Set<String> = emptySet()
)

data class ActionDescriptor(
    val actionId: String,
    val ownerPageId: String,
    val requiredOnOwner: Boolean = false
)

data class ExtensionSlot(
    val slotId: String,
    val pageId: String,
    val regionId: String,
    val acceptedComponentIds: Set<String>,
    val requiredActionIds: Set<String> = emptySet(),
    val fallbackTemplate: String = "default"
)

/** 页面注册表：稳定 pageId 与安全约束单一真源。 */
interface PageRegistry {
    fun getPage(pageId: String): PageDescriptor?
    fun allPages(): List<PageDescriptor>
}

/** 组件注册表：声明允许主题修饰的稳定组件与属性白名单。 */
interface ComponentRegistry {
    fun getComponent(componentId: String): ComponentDescriptor?
    fun allComponents(): List<ComponentDescriptor>
}

/** 操作注册表：校验某操作是否归属目标页面，阻断跨页新增入口。 */
interface ActionRegistry {
    fun getAction(actionId: String): ActionDescriptor?
    fun isActionAllowedOnPage(pageId: String, actionId: String): Boolean
}

/** 内置默认宿主注册表（覆盖核心页面、播放器恒暗与伪装页隔离规则）。 */
object DefaultHostExtensionRegistry : PageRegistry, ComponentRegistry, ActionRegistry {

    private val pages = linkedMapOf(
        "home.recommend" to PageDescriptor(
            pageId = "home.recommend",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact", "grid")
        ),
        "video.detail" to PageDescriptor(
            pageId = "video.detail",
            moduleId = "video",
            allowedRegions = setOf("topbar", "header", "actions", "tabs", "comments"),
            allowedComponents = setOf("video_header", "action_bar", "segmented_bar", "reply_card"),
            requiredComponents = setOf("topbar_back", "action_play"),
            allowedTemplates = setOf("default", "compact")
        ),
        "downloads.list" to PageDescriptor(
            pageId = "downloads.list",
            moduleId = "local",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "download_card", "action_bar"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "settings.appearance" to PageDescriptor(
            pageId = "settings.appearance",
            moduleId = "settings",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "setting_switch", "setting_choice", "setting_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "menu.main" to PageDescriptor(
            pageId = "menu.main",
            moduleId = "navigation",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "user.history" to PageDescriptor(
            pageId = "user.history",
            moduleId = "user",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "video_card", "action_bar"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "favorite.videos" to PageDescriptor(
            pageId = "favorite.videos",
            moduleId = "user",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "video_card", "segmented_bar", "action_bar"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "message.center" to PageDescriptor(
            pageId = "message.center",
            moduleId = "message",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "card", "user_row"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "search.main" to PageDescriptor(
            pageId = "search.main",
            moduleId = "search",
            allowedRegions = setOf("topbar", "search_bar", "tabs", "list"),
            allowedComponents = setOf("topbar_title", "video_card", "segmented_bar", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "dynamic.feed" to PageDescriptor(
            pageId = "dynamic.feed",
            moduleId = "dynamic",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "card", "button", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "reply.detail" to PageDescriptor(
            pageId = "reply.detail",
            moduleId = "reply",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "user.profile" to PageDescriptor(
            pageId = "user.profile",
            moduleId = "user",
            allowedRegions = setOf("topbar", "tabs", "list"),
            allowedComponents = setOf("topbar_title", "card", "segmented_bar", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "user.myspace" to PageDescriptor(
            pageId = "user.myspace",
            moduleId = "user",
            allowedRegions = setOf("topbar", "header", "list"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "home.popular" to PageDescriptor(
            pageId = "home.popular",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.ranking" to PageDescriptor(
            pageId = "home.ranking",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.precious" to PageDescriptor(
            pageId = "home.precious",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.hotsearch" to PageDescriptor(
            pageId = "home.hotsearch",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.live" to PageDescriptor(
            pageId = "home.live",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.bangumi" to PageDescriptor(
            pageId = "home.bangumi",
            moduleId = "home",
            allowedRegions = setOf("topbar", "tabs", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "segmented_bar"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.follow" to PageDescriptor(
            pageId = "home.follow",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.watch_later" to PageDescriptor(
            pageId = "home.watch_later",
            moduleId = "user",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("video_card", "topbar_title", "topbar_clock"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "home.timeline" to PageDescriptor(
            pageId = "home.timeline",
            moduleId = "home",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "card", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "settings.main" to PageDescriptor(
            pageId = "settings.main",
            moduleId = "settings",
            allowedRegions = setOf("topbar", "search_bar", "list"),
            allowedComponents = setOf("topbar_title", "setting_card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "favorite.folders" to PageDescriptor(
            pageId = "favorite.folders",
            moduleId = "user",
            allowedRegions = setOf("topbar", "list"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "article.detail" to PageDescriptor(
            pageId = "article.detail",
            moduleId = "article",
            allowedRegions = setOf("topbar", "tabs", "comments"),
            allowedComponents = setOf("topbar_title", "card", "reply_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "dynamic.detail" to PageDescriptor(
            pageId = "dynamic.detail",
            moduleId = "dynamic",
            allowedRegions = setOf("topbar", "tabs", "comments"),
            allowedComponents = setOf("topbar_title", "card", "reply_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "message.private" to PageDescriptor(
            pageId = "message.private",
            moduleId = "message",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "live.detail" to PageDescriptor(
            pageId = "live.detail",
            moduleId = "live",
            allowedRegions = setOf("topbar", "header", "list"),
            allowedComponents = setOf("topbar_title", "card", "button"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default")
        ),
        "page.primary" to PageDescriptor(
            pageId = "page.primary",
            moduleId = "generic",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "card", "button", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "page.secondary" to PageDescriptor(
            pageId = "page.secondary",
            moduleId = "generic",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "card", "button", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "page.default" to PageDescriptor(
            pageId = "page.default",
            moduleId = "generic",
            allowedRegions = setOf("topbar", "list", "bottom_bar"),
            allowedComponents = setOf("topbar_title", "card", "button", "video_card"),
            requiredComponents = setOf("topbar_back"),
            allowedTemplates = setOf("default", "compact")
        ),
        "player.main" to PageDescriptor(
            pageId = "player.main",
            moduleId = "playback",
            forceDark = true,
            allowedRegions = setOf("controls_top", "controls_bottom", "controls_right", "overlay"),
            allowedComponents = setOf("player_controls", "player_panel"),
            requiredComponents = setOf("topbar_back", "action_play_pause"),
            allowedTemplates = setOf("default")
        ),
        "disguise.calculator" to PageDescriptor(
            pageId = "disguise.calculator",
            moduleId = "disguise",
            isolatedTheme = true,
            allowedRegions = emptySet(),
            allowedComponents = emptySet(),
            requiredComponents = emptySet(),
            allowedTemplates = setOf("default")
        ),
        "disguise.bluetooth" to PageDescriptor(
            pageId = "disguise.bluetooth",
            moduleId = "disguise",
            isolatedTheme = true,
            allowedRegions = emptySet(),
            allowedComponents = emptySet(),
            requiredComponents = emptySet(),
            allowedTemplates = setOf("default")
        )
    )

    private val components = linkedMapOf(
        "card" to ComponentDescriptor(
            componentId = "card",
            supportedStates = setOf("default", "pressed", "selected", "disabled"),
            styleableProperties = setOf("cardColor", "cardRadiusDp", "cardStrokeDp", "cardElevationDp")
        ),
        "button" to ComponentDescriptor(
            componentId = "button",
            supportedStates = setOf("default", "pressed", "disabled"),
            styleableProperties = setOf("primaryColor", "onPrimaryColor", "buttonRadiusDp")
        ),
        "switch" to ComponentDescriptor(
            componentId = "switch",
            supportedStates = setOf("checked", "unchecked", "disabled"),
            styleableProperties = setOf("switchWidgetKind", "primaryColor")
        ),
        "video_card" to ComponentDescriptor(
            componentId = "video_card",
            supportedStates = setOf("default", "pressed"),
            styleableProperties = setOf("videoCardStyle", "cardRadiusDp", "cardStrokeDp", "cardTitleSp")
        ),
        "segmented_bar" to ComponentDescriptor(
            componentId = "segmented_bar",
            supportedStates = setOf("selected", "unselected", "pressed"),
            styleableProperties = setOf("primaryColor", "textPrimaryColor", "textSecondaryColor")
        ),
        "dialog" to ComponentDescriptor(
            componentId = "dialog",
            supportedStates = setOf("default"),
            styleableProperties = setOf("surfaceColor", "onSurfaceColor", "errorColor", "dialogRadiusDp")
        )
    )

    private val actions = linkedMapOf(
        "action_back" to ActionDescriptor("action_back", "global", requiredOnOwner = true),
        "action_play" to ActionDescriptor("action_play", "video.detail", requiredOnOwner = true),
        "action_like" to ActionDescriptor("action_like", "video.detail"),
        "action_coin" to ActionDescriptor("action_coin", "video.detail"),
        "action_favorite" to ActionDescriptor("action_favorite", "video.detail"),
        "action_watch_later" to ActionDescriptor("action_watch_later", "video.detail"),
        "action_refresh" to ActionDescriptor("action_refresh", "home.recommend"),
        "action_play_pause" to ActionDescriptor("action_play_pause", "player.main", requiredOnOwner = true)
    )

    val extensionSlots: List<ExtensionSlot> = listOf(
        ExtensionSlot(
            slotId = "video.detail.actions",
            pageId = "video.detail",
            regionId = "actions",
            acceptedComponentIds = setOf("button", "card"),
            requiredActionIds = setOf("action_play")
        ),
        ExtensionSlot(
            slotId = "home.recommend.list",
            pageId = "home.recommend",
            regionId = "list",
            acceptedComponentIds = setOf("video_card")
        )
    )

    override fun getPage(pageId: String): PageDescriptor? = pages[pageId]
    override fun allPages(): List<PageDescriptor> = pages.values.toList()
    override fun getComponent(componentId: String): ComponentDescriptor? = components[componentId]
    override fun allComponents(): List<ComponentDescriptor> = components.values.toList()
    override fun getAction(actionId: String): ActionDescriptor? = actions[actionId]

    /** 仅公开注册表中的稳定动作 ID，不含实现类或运行时状态。 */
    fun allActionIds(): Set<String> = actions.keys.toSet()

    override fun isActionAllowedOnPage(pageId: String, actionId: String): Boolean {
        val action = actions[actionId] ?: return false
        return action.ownerPageId == "global" || action.ownerPageId == pageId
    }
}
