package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [TextLineSpacing] 的纯 JVM 单测。
 *
 * 重点钉住三件错了不会报错、但用户能直接看出来不对的事：
 * 1. **未知存档值必须回落到「标准」**——否则 [TextLineSpacing.needsRuntimeOverride] 会把陌生值
 *    当成「紧凑」，用户根本没选过、行距却被悄悄收掉；
 * 2. **只有「紧凑」触发运行时覆盖**：默认档必须完全不进遍历，免得每次绘制都白跑一趟；
 * 3. **倍数落在 0.8~1.0**：小于 0.8 会把 11sp 的小字（顶栏时钟、分段条）压到裁字，大于 1 则「紧凑」比标准还松。
 */
class TextLineSpacingTest {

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
    fun default_isStandard() {
        assertEquals(TextLineSpacing.STANDARD, TextLineSpacing.DEFAULT)
        assertEquals("没设过就应该是「标准」——它等于现状，不给任何人带来意外变化",
            TextLineSpacing.STANDARD, TextLineSpacing.current())
    }

    @Test
    fun unknownValue_fallsBackToDefault() {
        assertEquals(TextLineSpacing.DEFAULT, TextLineSpacing.normalize(null))
        assertEquals("空串与陌生值都不能被当成「紧凑」", TextLineSpacing.DEFAULT, TextLineSpacing.normalize(""))
        assertEquals(TextLineSpacing.DEFAULT, TextLineSpacing.normalize("loose"))
        assertEquals("大小写敏感：Compact 不是合法值", TextLineSpacing.DEFAULT, TextLineSpacing.normalize("Compact"))
        assertEquals("合法值必须原样保留", TextLineSpacing.COMPACT, TextLineSpacing.normalize(TextLineSpacing.COMPACT))
    }

    @Test
    fun onlyCompactNeedsRuntimeOverride() {
        assertFalse("「标准」= XML 现值，不该进内容视图遍历",
            TextLineSpacing.needsRuntimeOverride(TextLineSpacing.STANDARD))
        assertTrue(TextLineSpacing.needsRuntimeOverride(TextLineSpacing.COMPACT))
        assertFalse("未知值回落标准，同样不该覆盖", TextLineSpacing.needsRuntimeOverride("loose"))
    }

    @Test
    fun multiplier_isStandardOneAndCompactSlightlyTighter() {
        assertEquals(1f, TextLineSpacing.multiplier(TextLineSpacing.STANDARD), 0.0001f)
        assertEquals(1f, TextLineSpacing.multiplier("loose"), 0.0001f)
        val compact = TextLineSpacing.multiplier(TextLineSpacing.COMPACT)
        assertEquals(TextLineSpacing.COMPACT_MULTIPLIER, compact, 0.0001f)
        assertTrue("小于 0.8 会把 11sp 小字压到裁字：$compact", compact >= 0.8f)
        assertTrue("大于 1 就不是「紧凑」而是「更松」了：$compact", compact <= 1f)
    }

    @Test
    fun valuesAndDisplayNames_matchOneToOne() {
        assertEquals("候选值与显示名必须一一对应，错位会让用户选「标准」实际得到「紧凑」",
            TextLineSpacing.VALUES.size, TextLineSpacing.DISPLAY_NAMES.size)
        assertEquals(TextLineSpacing.DISPLAY_NAMES.size, TextLineSpacing.DISPLAY_NAMES.distinct().size)
        assertTrue("默认档必须是候选值之一", TextLineSpacing.DEFAULT in TextLineSpacing.VALUES)
    }

    @Test
    fun current_readsSavedValue() {
        SharedPreferencesUtil.putStringSync(TextLineSpacing.KEY, TextLineSpacing.COMPACT)
        assertEquals(TextLineSpacing.COMPACT, TextLineSpacing.current())
        assertTrue("存档真是「紧凑」时才该覆盖", TextLineSpacing.needsRuntimeOverride())
    }
}
