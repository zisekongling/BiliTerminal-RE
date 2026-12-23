package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 桌面应用图标纯函数 [AppIcon] 的单元测试。
 */
class AppIconTest {

    private var savedPrefs: android.content.SharedPreferences? = null

    @Before
    fun setUp() {
        savedPrefs = SharedPreferencesUtil.sharedPreferences
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = savedPrefs
    }

    @Test
    fun defaultFor_matchesFlavorConvention() {
        assertEquals(AppIcon.RE, AppIcon.defaultFor(isCoexist = false))
        assertEquals(AppIcon.CLASSIC, AppIcon.defaultFor(isCoexist = true))
    }

    @Test
    fun normalize_fallsBackToFlavorDefaultOnMissingOrUnknown() {
        assertEquals(AppIcon.RE, AppIcon.normalize(null, isCoexist = false))
        assertEquals(AppIcon.CLASSIC, AppIcon.normalize(null, isCoexist = true))
        assertEquals(AppIcon.RE, AppIcon.normalize("unknown", isCoexist = false))
        assertEquals(AppIcon.CLASSIC, AppIcon.normalize("unknown", isCoexist = true))
        assertEquals(AppIcon.CLASSIC, AppIcon.normalize(AppIcon.CLASSIC, isCoexist = false))
        assertEquals(AppIcon.RE, AppIcon.normalize(AppIcon.RE, isCoexist = true))
    }

    @Test
    fun current_readsFromSharedPreferences() {
        assertEquals(AppIcon.RE, AppIcon.current(isCoexist = false))
        SharedPreferencesUtil.putString(AppIcon.KEY, AppIcon.CLASSIC)
        assertEquals(AppIcon.CLASSIC, AppIcon.current(isCoexist = false))
    }

    @Test
    fun fullAliasName_usesNamespaceEvenForCoexist() {
        assertEquals(
            "com.RobinNotBad.BiliClient.activity.LauncherRe",
            AppIcon.fullAliasName(AppIcon.RE, isCoexist = true)
        )
        assertEquals(
            "com.RobinNotBad.BiliClient.activity.LauncherClassic",
            AppIcon.fullAliasName(AppIcon.CLASSIC, isCoexist = true)
        )
    }

    @Test
    fun componentChanges_enablesTargetFirstAndDisablesOthers() {
        val toClassic = AppIcon.componentChanges(AppIcon.CLASSIC, isCoexist = false)
        assertEquals(2, toClassic.size)
        assertEquals("com.RobinNotBad.BiliClient.activity.LauncherClassic" to true, toClassic[0])
        assertEquals("com.RobinNotBad.BiliClient.activity.LauncherRe" to false, toClassic[1])

        val toRe = AppIcon.componentChanges(AppIcon.RE, isCoexist = true)
        assertEquals(2, toRe.size)
        assertEquals("com.RobinNotBad.BiliClient.activity.LauncherRe" to true, toRe[0])
        assertEquals("com.RobinNotBad.BiliClient.activity.LauncherClassic" to false, toRe[1])
        assertTrue(toRe.count { it.second } == 1)
    }
}
