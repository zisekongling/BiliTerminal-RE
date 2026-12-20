package com.RobinNotBad.BiliClient.ui.appearance

import android.content.Context
import android.util.TypedValue

/**
 * 读主题属性的小工具。
 *
 * 播放器皮肤（`?attr/playerOnSurface` 之类）在布局里与代码里各要取一次，都从这里解析，
 * 免得每处各写一遍 `obtainStyledAttributes`。属性的默认值与经典取值见 `attrs_ui_style.xml`、
 * `themes_base.xml` 与 `themes_ui_style.xml`。
 */
object ThemeAttrs {

    /** 取颜色属性的值；属性缺失时返回 [fallback]（默认不透明黑）。 */
    fun color(context: Context, attr: Int, fallback: Int = 0xFF000000.toInt()): Int {
        ColorScheme.seedPalette(context)?.role(attr)?.let { return it }
        val value = TypedValue()
        return if (context.theme.resolveAttribute(attr, value, true)) value.data else fallback
    }

    /** 取 drawable 类属性的资源 id；属性缺失或不是引用时返回 0。 */
    fun drawableRes(context: Context, attr: Int): Int {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attr, value, true)) return 0
        return value.resourceId
    }
}
