package com.RobinNotBad.BiliClient.util

import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 表冠默认开启与三档灵敏度（详情 / 评论 / 通用，10%~150%，默认 100%）的读写/迁移契约。
 *
 * 移植自 cyq114514/Re-BiliTerminal 的 `RotarySettingsTest.java`，适配本仓无 Robolectric 环境
 * （使用共享 `FakeSharedPreferences` 替代真实 SharedPreferences）。
 */
class RotarySettingsTest {
    private var previousPrefs: SharedPreferences? = null

    @Before
    fun setup() {
        previousPrefs = SharedPreferencesUtil.sharedPreferences
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun restore() {
        SharedPreferencesUtil.sharedPreferences = previousPrefs
    }

    @Test
    fun sensitivityDefaultsByPageAndClampsTo10Through150() {
        assertEquals(3, RotaryScrollHelper.RotaryPage.values().size)
        for (page in RotaryScrollHelper.RotaryPage.values()) {
            assertEquals(page.name, 100, RotaryScrollHelper.sensitivityPercent(page))
            assertEquals(page.name, 1f, RotaryScrollHelper.scrollMultiplier(page), 0.0001f)
        }
        assertEquals(100, RotaryScrollHelper.sensitivityPercent())
        assertEquals(1f, RotaryScrollHelper.scrollMultiplier(RotaryScrollHelper.RotaryPage.GENERAL), 0.0001f)

        // 三档独立保存，互不影响
        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.DETAIL.prefKey(), 125)
        assertEquals(125, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
        assertEquals(100, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
        assertEquals(100, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.GENERAL))

        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.COMMENT.prefKey(), 95)
        assertEquals(95, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
        assertEquals(125, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))

        // 越界值夹取到 10~150
        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.GENERAL.prefKey(), 5)
        assertEquals(10, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.GENERAL))
        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.GENERAL.prefKey(), 999)
        assertEquals(150, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.GENERAL))
    }

    @Test
    fun legacyGlobalAndMultipliersRemainCompatibleFallback() {
        SharedPreferencesUtil.putInt(SharedPreferencesUtil.ROTARY_SENSITIVITY, 85)
        assertEquals(85, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
        assertEquals(85, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
        assertEquals(85, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.GENERAL))
        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.DETAIL.prefKey(), 60)
        assertEquals(60, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
        assertEquals(85, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))

        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
        SharedPreferencesUtil.putFloat("ui_rotatory_recycler", 0.5f)
        assertEquals(50, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
        SharedPreferencesUtil.putFloat("ui_rotatory_recycler", 2.0f)
        assertEquals(150, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.GENERAL))
        SharedPreferencesUtil.putFloat("ui_rotatory_recycler", 0f)
        SharedPreferencesUtil.putFloat("ui_rotatory_scroll", 1.2f)
        assertEquals(120, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
    }

    @Test
    fun legacyLowValuesStillClampTo50UntilExplicitPerPageChoice() {
        SharedPreferencesUtil.putInt(SharedPreferencesUtil.ROTARY_SENSITIVITY, 25)
        for (page in RotaryScrollHelper.RotaryPage.values()) {
            assertEquals(50, RotaryScrollHelper.sensitivityPercent(page))
        }
        SharedPreferencesUtil.putInt(RotaryScrollHelper.RotaryPage.DETAIL.prefKey(), 25)
        assertEquals(25, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
        assertEquals(50, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.COMMENT))
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
        SharedPreferencesUtil.putFloat("ui_rotatory_scroll", 0.25f)
        assertEquals(50, RotaryScrollHelper.sensitivityPercent())
        SharedPreferencesUtil.putFloat("ui_rotatory_recycler", 0.25f)
        assertEquals(50, RotaryScrollHelper.sensitivityPercent(RotaryScrollHelper.RotaryPage.DETAIL))
    }

    @Test
    fun enabledByDefaultReadsExplicitSwitch() {
        assertFalse(SharedPreferencesUtil.isSet(SettingsKeys.UI_ROTATORY_ENABLE))
        // context 为 null 时按上游实现返回 false；未设置键本身通过 isSet=false + 默认 true 表达
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROTATORY_ENABLE, false)
        assertTrue(SharedPreferencesUtil.isSet(SettingsKeys.UI_ROTATORY_ENABLE))
        assertFalse(SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_ENABLE, true))
        SharedPreferencesUtil.putBoolean(SettingsKeys.UI_ROTATORY_ENABLE, true)
        assertTrue(SharedPreferencesUtil.getBoolean(SettingsKeys.UI_ROTATORY_ENABLE, true))
    }

    @Test
    fun fractionalPixelsBelongToOneSelectedTargetDirectionAndSensitivity() {
        val carry = RotaryScrollHelper.ScrollAccumulator()
        val detailScope = Any()
        val commentsScope = Any()
        val detail = Any()
        val comments = Any()
        assertEquals(0, carry.take(detailScope, detail, 10, 0.3f))
        assertEquals(1, carry.take(detailScope, detail, 10, 0.3f))
        assertEquals(1, carry.take(commentsScope, comments, 150, 0.6f))
        assertEquals(1, carry.take(commentsScope, detail, 150, 0.6f))
        assertEquals(0, carry.take(commentsScope, detail, 150, -0.3f))
        assertEquals(-1, carry.take(commentsScope, detail, 150, -0.3f))
        assertEquals(-1, carry.take(commentsScope, detail, 10, -0.6f))
        carry.reset()
        assertEquals(0, carry.take(commentsScope, detail, 10, -0.3f))
        assertEquals(0, carry.take(commentsScope, null, 10, -0.3f))
        assertEquals(0, carry.take(commentsScope, detail, 10, -0.3f))
    }

    @Test
    fun pageResolutionCoversVendorAndDetailPages() {
        assertEquals(RotaryScrollHelper.RotaryPage.GENERAL, RotaryScrollHelper.pageOf(null))
        assertEquals(RotaryScrollHelper.RotaryPage.GENERAL, RotaryScrollHelper.pageOf(Any()))
        assertEquals(
            RotaryScrollHelper.RotaryPage.COMMENT,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.reply.ReplyInfoActivity")
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.COMMENT,
            RotaryScrollHelper.pageOfAdapterName(
                "com.RobinNotBad.BiliClient.adapter.ReplyAdapter",
                RotaryScrollHelper.RotaryPage.DETAIL
            )
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.DETAIL,
            RotaryScrollHelper.pageOfAdapterName(
                "com.RobinNotBad.BiliClient.adapter.VideoCardAdapter",
                RotaryScrollHelper.RotaryPage.DETAIL
            )
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.DETAIL,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.video.info.VideoInfoActivity")
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.DETAIL,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.dynamic.DynamicInfoActivity")
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.DETAIL,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.article.OpusInfoActivity")
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.GENERAL,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.dynamic.DynamicActivity")
        )
        assertEquals(
            RotaryScrollHelper.RotaryPage.GENERAL,
            RotaryScrollHelper.pageOfClassName("com.RobinNotBad.BiliClient.activity.player.PlayerActivity")
        )
    }

    @Test
    fun crownNameRecognizesVendorInputDevices() {
        assertTrue(RotaryScrollHelper.crownName("oplus_crown"))
        assertTrue(RotaryScrollHelper.crownName("rotary_encoder"))
        assertTrue(RotaryScrollHelper.crownName("bezel"))
        assertTrue(RotaryScrollHelper.crownName("表冠"))
        assertFalse(RotaryScrollHelper.crownName("gpio-keys"))
        assertFalse(RotaryScrollHelper.crownName(null))
    }
}
