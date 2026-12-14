package com.RobinNotBad.BiliClient.util

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 玩具页「禁用右划返回」开关的门面读值（反馈 #452）。
 *
 * 锁两件事：**没写过偏好时必须默认禁用**（新装用户不需要自己去开），
 * 以及**偏好写成 false 时门面真的返回 false**——设置页那行写的默认值也是 "true"，
 * 两边不一致就会出现「界面显示开、实际按关走」的老坑（见 IMAGE_NO_LOAD_ONSCROLL 那次）。
 */
class OptionalFeaturesToySwipeTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test
    fun `没写过偏好时默认禁用右划`() {
        assertTrue(OptionalFeatures.toySwipeBackDisabled())
    }

    @Test
    fun `关掉开关后返回 false`() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.TOY_NO_SWIPE, false)
        assertFalse(OptionalFeatures.toySwipeBackDisabled())
    }

    @Test
    fun `重新打开又回到 true`() {
        SharedPreferencesUtil.putBoolean(SettingsKeys.TOY_NO_SWIPE, false)
        assertFalse(OptionalFeatures.toySwipeBackDisabled())
        SharedPreferencesUtil.putBoolean(SettingsKeys.TOY_NO_SWIPE, true)
        assertTrue(OptionalFeatures.toySwipeBackDisabled())
    }
}
