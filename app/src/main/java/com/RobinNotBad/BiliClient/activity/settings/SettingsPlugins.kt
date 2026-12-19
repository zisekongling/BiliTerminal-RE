package com.RobinNotBad.BiliClient.activity.settings

import android.app.Activity

/** 首页和搜索共用同一处能力判断。安装器接入前不显示空入口。 */
internal object SettingsPlugins {
    interface Management {
        val canImport: Boolean
        /** 包含已停用或不兼容但仍可管理的对象。 */
        val hasManageableItems: Boolean
        fun open(activity: Activity)
    }

    /** 通用插件管理器在应用初始化时提供快照，不能持有页面实例。 */
    @Volatile
    var provider: (() -> Management?)? = null

    fun managementOrNull(): Management? = provider?.invoke()?.takeIf {
        it.canImport || it.hasManageableItems
    }
}
