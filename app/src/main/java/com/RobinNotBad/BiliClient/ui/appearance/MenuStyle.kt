package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import com.RobinNotBad.BiliClient.util.UiText

/**
 * 外观模块：**菜单样式**——菜单页每一行长什么样。
 *
 * ## 为什么要单独一项
 * 界面风格（[UiStyle]）做的是「把整套控件的样式引用换掉」：它只替换 `materialButtonStyle`、
 * `materialCardViewStyle` 这类主题属性，形状与配色跟着换。但 PR #48 给菜单行加的左侧图标与
 * `TextAppearance.Material3.LabelLarge` 是**布局里的字面量**（`item_menu_destination.xml`），
 * 主题覆盖层碰不到它们，于是「切回经典」时菜单页看起来没有回退——这不是覆盖层写漏了，
 * 而是行结构本来就不归样式引用管，只能由页面代码决定。
 *
 * 所以给它单独一档，并允许「跟随界面风格」：跟随时经典=纯文字行、Material 3=图标行，
 * 用户不必在两个设置项之间来回改两次。
 *
 * ## 只决定结构，不决定长相
 * 本对象只管「这一行长什么样」；[ICON] / [TEXT] 两档的形状、配色、字号仍由界面风格覆盖层
 * 与配色主题给——纯文字行在经典下自然拿到经典按钮样式（PR #48 之前菜单页就是整行文字按钮）。
 *
 * 26.12.06 起加了四档**自带长相**的：[LINE] 素列、[GRID] 宫格、[CIRCLE] 相切、[FOCUS] 聚焦。
 * 它们的行是 `MenuActivity` 现造的（不是 MaterialButton），所以形状和配色写在页面里，
 * 颜色一律取主题属性（`colorOnSurface` / `colorPrimary` …），深浅色与各套换肤主题都能跟上。
 */
object MenuStyle {
    const val KEY = SettingsKeys.MENU_STYLE

    /** 跟随 [UiStyle]：经典=纯文字行，Material 3=图标行。 */
    const val FOLLOW = "follow"

    /** 恒定图标行。 */
    const val ICON = "icon"

    /** 恒定纯文字行（无图标）。 */
    const val TEXT = "text"

    /**
     * 素列（26.12.06 新增）：去掉按钮填充，只剩一行字、一枚图标和一根 1px 分隔线。
     *
     * 和 [ICON] 的区别不是「有没有图标」，而是**有没有块**：图标行还是 MaterialButton，
     * 底色由主题的 `materialButtonStyle` 给；素列自己造行，默认态透明，只有按下去才浮一层粉。
     */
    const val LINE = "line"

    /** 宫格（26.12.06 新增）：两列格子，左图标右文字竖排，一屏能看见 8 项。 */
    const val GRID = "grid"

    /** 相切（26.12.06 新增）：3×3 纯图标，圆挨着圆相切，不放文字。 */
    const val CIRCLE = "circle"

    /** 聚焦（26.12.06 新增）：滚动停下后把最靠近中线的那一项放大，上下项缩小并淡出。 */
    const val FOCUS = "focus"

    const val DEFAULT = FOLLOW

    val VALUES = listOf(FOLLOW, ICON, LINE, GRID, CIRCLE, FOCUS, TEXT)

    val DISPLAY_NAMES = listOf(
        UiText.of("跟随界面风格"),
        UiText.of("图标行"),
        UiText.of("素列"),
        UiText.of("宫格"),
        UiText.of("相切"),
        UiText.of("聚焦"),
        UiText.of("纯文字")
    )

    /** 把存档值规整到合法档位；未知值一律回落默认档。 */
    fun normalize(value: String?): String = if (value != null && value in VALUES) value else DEFAULT

    fun current(): String = normalize(SharedPreferencesUtil.getString(KEY, DEFAULT))

    /**
     * 解析成**实际生效的样式**：永远不会返回 [FOLLOW]。
     *
     * 跟随时以界面风格为准——经典行的按钮本来就没有图标（PR #48 之前就是整行文字），
     * Material 3 则是带图标的导航行。显式选了某一档就不再理会界面风格。
     */
    fun resolve(style: String = current(), uiStyle: String = UiStyle.current()): String =
        when (val value = normalize(style)) {
            FOLLOW -> if (UiStyle.isClassic(uiStyle)) TEXT else ICON
            else -> value
        }

    /** 当前该不该给菜单行画图标（即用不用图标行布局）。 */
    fun showsIcon(style: String = current(), uiStyle: String = UiStyle.current()): Boolean =
        resolve(style, uiStyle) == ICON
}
