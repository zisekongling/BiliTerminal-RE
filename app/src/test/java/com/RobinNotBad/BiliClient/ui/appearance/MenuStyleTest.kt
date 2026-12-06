package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [MenuStyle] 的纯 JVM 单测。
 *
 * 重点钉住三件**错了不会报错、只会在屏幕上悄悄不对**的事：
 * 1. 档位存档位名与显示名必须一一对应（顺序错位会让用户点「纯文字」得到图标行）；
 * 2. 「跟随」必须真的跟着 [UiStyle] 走——经典给纯文字行、Material 3 给图标行，
 *    这正是「切回经典后菜单页没回退」的修复点；
 * 3. 显式选了某一档之后，不再被界面风格改写——否则用户选「纯文字」切到 Material 3 又变回图标行。
 */
class MenuStyleTest {

    private val fakePrefs = FakeSharedPreferences()

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = fakePrefs
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test
    fun default_isFollow() {
        assertEquals(MenuStyle.FOLLOW, MenuStyle.DEFAULT)
        assertEquals(
            "无存档时必须是「跟随界面风格」——它才复现得了原来的行为（M3 图标行、经典纯文字行）",
            MenuStyle.FOLLOW, MenuStyle.current()
        )
    }

    @Test
    fun normalize_unknownValueFallsBackToDefault() {
        assertEquals(MenuStyle.DEFAULT, MenuStyle.normalize(null))
        assertEquals(MenuStyle.DEFAULT, MenuStyle.normalize(""))
        assertEquals(MenuStyle.DEFAULT, MenuStyle.normalize("garbage"))
        // 大小写敏感：不合法值一律回落，不做模糊匹配
        assertEquals(MenuStyle.DEFAULT, MenuStyle.normalize("ICON"))
    }

    @Test
    fun normalize_keepsValidValues() {
        assertEquals(MenuStyle.FOLLOW, MenuStyle.normalize(MenuStyle.FOLLOW))
        assertEquals(MenuStyle.ICON, MenuStyle.normalize(MenuStyle.ICON))
        assertEquals(MenuStyle.TEXT, MenuStyle.normalize(MenuStyle.TEXT))
        assertEquals(MenuStyle.LINE, MenuStyle.normalize(MenuStyle.LINE))
        assertEquals(MenuStyle.GRID, MenuStyle.normalize(MenuStyle.GRID))
        assertEquals(MenuStyle.CIRCLE, MenuStyle.normalize(MenuStyle.CIRCLE))
        assertEquals(MenuStyle.FOCUS, MenuStyle.normalize(MenuStyle.FOCUS))
    }

    @Test
    fun current_reflectsSavedValue() {
        SharedPreferencesUtil.putString(MenuStyle.KEY, MenuStyle.TEXT)
        assertEquals(MenuStyle.TEXT, MenuStyle.current())

        SharedPreferencesUtil.putString(MenuStyle.KEY, MenuStyle.ICON)
        assertEquals(MenuStyle.ICON, MenuStyle.current())
    }

    @Test
    fun current_unknownSavedValueFallsBackToDefault() {
        SharedPreferencesUtil.putString(MenuStyle.KEY, "some_removed_option")
        assertEquals(MenuStyle.DEFAULT, MenuStyle.current())
    }

    @Test
    fun valuesAndDisplayNames_areParallel() {
        assertEquals(
            "候选值与显示名必须逐项对应，错位会让用户选「纯文字」却得到图标行",
            MenuStyle.VALUES.size, MenuStyle.DISPLAY_NAMES.size
        )
        assertEquals(MenuStyle.VALUES.size, MenuStyle.VALUES.distinct().size)
        assertEquals(MenuStyle.DISPLAY_NAMES.size, MenuStyle.DISPLAY_NAMES.distinct().size)
        assertEquals(
            listOf(
                MenuStyle.FOLLOW, MenuStyle.ICON,
                MenuStyle.LINE, MenuStyle.GRID, MenuStyle.CIRCLE, MenuStyle.FOCUS,
                MenuStyle.TEXT
            ),
            MenuStyle.VALUES
        )
        assertEquals("默认档必须排第一，列表里它才是预选项", MenuStyle.DEFAULT, MenuStyle.VALUES.first())
    }

    @Test
    fun key_isTheSettingsKeysConstant() {
        assertEquals(SettingsKeys.MENU_STYLE, MenuStyle.KEY)
    }

    // ==================== 档位 → 行结构（真正让档位生效的那一步） ====================

    @Test
    fun resolve_followTakesUiStyle() {
        assertEquals(
            "跟随 + 经典 = 纯文字行，这就是「切回经典后菜单页回退」",
            MenuStyle.TEXT, MenuStyle.resolve(MenuStyle.FOLLOW, UiStyle.CLASSIC)
        )
        assertEquals(
            "跟随 + Material 3 = 带图标的图标行",
            MenuStyle.ICON, MenuStyle.resolve(MenuStyle.FOLLOW, UiStyle.M3)
        )
    }

    @Test
    fun resolve_explicitIconWinsOverClassic() {
        assertEquals(
            "显式选图标行后，切回经典也不该被改回纯文字——否则等于用户的选择被吞掉",
            MenuStyle.ICON, MenuStyle.resolve(MenuStyle.ICON, UiStyle.CLASSIC)
        )
    }

    @Test
    fun resolve_explicitTextWinsOverMaterial3() {
        assertEquals(
            "显式选纯文字后，切到 Material 3 也得保持纯文字",
            MenuStyle.TEXT, MenuStyle.resolve(MenuStyle.TEXT, UiStyle.M3)
        )
    }

    @Test
    fun resolve_neverReturnsFollow() {
        // 「跟随」必须落到两种具体形态之一；其余档位各自原样返回
        val resolved = MenuStyle.VALUES.flatMap { style ->
            UiStyle.VALUES.map { uiStyle -> MenuStyle.resolve(style, uiStyle) }
        }
        assertFalse("不允许把「没决定」交给页面", resolved.contains(MenuStyle.FOLLOW))
        MenuStyle.VALUES.filter { it != MenuStyle.FOLLOW }.forEach { style ->
            assertTrue(
                "显式档位 $style 必须原样返回，不能被界面风格改写",
                UiStyle.VALUES.all { uiStyle -> MenuStyle.resolve(style, uiStyle) == style }
            )
        }
        // 覆盖页面上真正用到的那个判断入口
        assertTrue(MenuStyle.showsIcon(MenuStyle.ICON, UiStyle.CLASSIC))
        assertFalse(MenuStyle.showsIcon(MenuStyle.TEXT, UiStyle.M3))
        assertFalse(MenuStyle.showsIcon(MenuStyle.FOLLOW, UiStyle.CLASSIC))
        assertTrue(MenuStyle.showsIcon(MenuStyle.FOLLOW, UiStyle.M3))
        // 26.12.06 新增的四档自己造行（素列/宫格/相切/聚焦），不走图标行布局
        assertFalse(MenuStyle.showsIcon(MenuStyle.LINE, UiStyle.M3))
        assertFalse(MenuStyle.showsIcon(MenuStyle.GRID, UiStyle.M3))
        assertFalse(MenuStyle.showsIcon(MenuStyle.CIRCLE, UiStyle.M3))
        assertFalse(MenuStyle.showsIcon(MenuStyle.FOCUS, UiStyle.M3))
    }

    @Test
    fun resolve_defaultsToCurrentPreferences() {
        SharedPreferencesUtil.putString(MenuStyle.KEY, MenuStyle.FOLLOW)
        SharedPreferencesUtil.putString(UiStyle.KEY, UiStyle.CLASSIC)
        assertEquals(
            "无参调用应同时跟随「菜单样式」与「界面风格」两个存档",
            MenuStyle.TEXT, MenuStyle.resolve()
        )
        assertFalse(MenuStyle.showsIcon())

        SharedPreferencesUtil.putString(UiStyle.KEY, UiStyle.M3)
        assertEquals(MenuStyle.ICON, MenuStyle.resolve())
        assertTrue(MenuStyle.showsIcon())
    }
}
