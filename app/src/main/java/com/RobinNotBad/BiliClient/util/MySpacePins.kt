package com.RobinNotBad.BiliClient.util

/** 我的快捷入口和主菜单共用 menu_enabled 的顺序；只存路由名，不存账号或 Intent。 */
object MySpacePins {
    private const val PREFIX = "myspace:"
    fun isShortcut(key: String) = key.startsWith(PREFIX)
    fun sourceKey(key: String): String? = if (isShortcut(key)) key.removePrefix(PREFIX) else null

    /** 仅复用确实相同的目的地；主菜单的「关注」是视频流，不是我的关注列表。 */
    fun menuKey(source: String): String =
        if (source == MenuConfig.WATCH_LATER) source else PREFIX + source

    /** 当前构建提供的入口才可从配置还原；不能新增到默认列表或「更多」折叠区。 */
    fun knownShortcuts(sources: List<String> = MySpaceConfig.allItems()): List<String> =
        (sources + MySpaceConfig.KEY_MORE_BUTTON + MySpaceConfig.KEY_LOGOUT)
            .filter { it.isNotBlank() && ';' !in it && it != MenuConfig.WATCH_LATER }
            .map(::menuKey)

    /** 重复添加不改变原位置。 */
    fun append(enabled: List<String>, source: String): List<String> {
        val key = menuKey(source)
        return if (key in enabled) enabled else enabled + key
    }
}
