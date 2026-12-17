package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「布局适配」输入框解析的纯逻辑单测。
 *
 * 这块错了的后果很重：旧代码直接 `toFloat()`，线上真崩过两次
 * （`For input string: "界面大小"` / `"确认设置"`），一次是点「确认设置」整页崩。
 */
class UiScaleInputTest {

    @Test
    fun parseFontScale_acceptsEndpointsAndDecimals() {
        assertEquals(0.5f, UiScaleInput.parseFontScale("0.5"))
        assertEquals(2.0f, UiScaleInput.parseFontScale("2.0"))
        assertEquals(1.25f, UiScaleInput.parseFontScale(" 1,25 "))
    }

    @Test
    fun parseFontScale_rejectsInvalidValues() {
        for (input in listOf("", "abc", "0.49", "2.01", "NaN", "Infinity", "-1")) {
            assertNull(input, UiScaleInput.parseFontScale(input))
        }
    }

    @Test
    fun parseUiSizeScale_acceptsOnlyTheInputDialogRange() {
        assertEquals(0.25f, UiScaleInput.parseUiSizeScale("0.25"))
        assertEquals(5.0f, UiScaleInput.parseUiSizeScale("5.0"))
        assertEquals(1.25f, UiScaleInput.parseUiSizeScale(" 1,25 "))
        // 布局适配页的「设置 Density」范围更大，不能拿来放宽界面大小输入弹窗。
        for (input in listOf("", "abc", "0.24", "5.01", "0.1", "10", "NaN", "Infinity", "-1", null)) {
            assertNull(input, UiScaleInput.parseUiSizeScale(input))
        }
    }

    @Test
    fun validUiSizeScale_fallsBackForCorruptPreference() {
        assertEquals(1.33f, UiScaleInput.validUiSizeScale(1.33f))
        assertEquals(1.0f, UiScaleInput.validUiSizeScale(0f))
        assertEquals(1.0f, UiScaleInput.validUiSizeScale(Float.NaN))
    }

    @Test
    fun resolveFontScale_preservesExistingBaselineAndValidatesPreference() {
        assertEquals(1.3f, UiScaleInput.resolveFontScale(1.3f, false, 1f))
        assertEquals(1f, UiScaleInput.resolveFontScale(1.3f, true, 1f))
        assertEquals(1.5f, UiScaleInput.resolveFontScale(1.2f, false, 1.25f), 0.0001f)
        assertEquals(2f, UiScaleInput.resolveFontScale(1.3f, true, 2f))
        assertEquals(1.3f, UiScaleInput.resolveFontScale(1.3f, false, Float.NaN))
    }

    // ---- 界面缩放倍数 ----

    @Test
    fun parseDpi_acceptsNumbersInRange() {
        assertEquals(1.0f, UiScaleInput.parseDpi("1.0"))
        assertEquals(1.25f, UiScaleInput.parseDpi("1.25"))
        assertEquals(0.1f, UiScaleInput.parseDpi("0.1"))
        assertEquals(10.0f, UiScaleInput.parseDpi("10"))
    }

    @Test
    fun parseDpi_acceptsSurroundingWhitespace() {
        assertEquals(1.2f, UiScaleInput.parseDpi("  1.2  "))
    }

    @Test
    fun parseDpi_rejectsNonNumericInsteadOfThrowing() {
        // 这两条就是线上真实崩过的两个值：都是页面自己的文案，疑似被粘贴进输入框
        assertNull("标签文案", UiScaleInput.parseDpi("界面大小"))
        assertNull("按钮文案", UiScaleInput.parseDpi("确认设置"))
        assertNull("字母", UiScaleInput.parseDpi("abc"))
        assertNull("混合", UiScaleInput.parseDpi("1.0x"))
    }

    @Test
    fun parseDpi_rejectsEmpty() {
        assertNull(UiScaleInput.parseDpi(""))
        assertNull(UiScaleInput.parseDpi("   "))
        assertNull("null 不能抛异常", UiScaleInput.parseDpi(null))
    }

    @Test
    fun parseDpi_rejectsOutOfRange() {
        // 与旧代码的口径一致：0.1~10 之外不写盘
        assertNull(UiScaleInput.parseDpi("0.05"))
        assertNull(UiScaleInput.parseDpi("10.1"))
        assertNull(UiScaleInput.parseDpi("-1"))
        assertNull(UiScaleInput.parseDpi("100"))
    }

    // ---- 边距百分比 ----

    @Test
    fun parsePadding_acceptsNumbersUpToLimit() {
        assertEquals(0, UiScaleInput.parsePadding("0"))
        assertEquals(30, UiScaleInput.parsePadding("30"))
        assertEquals(5, UiScaleInput.parsePadding("  5 "))
    }

    @Test
    fun parsePadding_rejectsOverLimit() {
        assertNull(UiScaleInput.parsePadding("31"))
        assertNull(UiScaleInput.parsePadding("999"))
    }

    @Test
    fun parsePadding_rejectsNonNumeric() {
        assertNull(UiScaleInput.parsePadding("界面大小"))
        assertNull(UiScaleInput.parsePadding("10%"))
        assertNull(UiScaleInput.parsePadding(""))
        assertNull(UiScaleInput.parsePadding(null))
    }

    @Test
    fun parsePadding_keepsOldNegativeBehaviour() {
        // 旧代码只卡上限（`paddingH <= 30`），负数会被放行。这里刻意保持不动：
        // 顺手收紧会改掉既有行为，属于另一件事。
        assertEquals(-1, UiScaleInput.parsePadding("-1"))
    }

    // ---- 设置Density（绝对 DPI）：-1 是「恢复默认」的哨兵值 ----

    @Test
    fun parseDensity_acceptsUnsetSentinel() {
        // 这个框的默认值本身就是 -1（`AppearanceTree` 的 default），它必须是合法输入，
        // 否则用户照着默认值输一遍就等于什么都没干（线上反馈「默认是-1，可是设置不回去了」）。
        assertEquals(UiScaleInput.DENSITY_UNSET, UiScaleInput.parseDensity("-1"))
        assertEquals(UiScaleInput.DENSITY_UNSET, UiScaleInput.parseDensity("  -1 "))
    }

    @Test
    fun parseDensity_acceptsAbsoluteDensity() {
        assertEquals(400, UiScaleInput.parseDensity("400"))
        assertEquals(189, UiScaleInput.parseDensity("189"))
        assertEquals(220, UiScaleInput.parseDensity("  220  "))
        // 边界值本身必须生效，与读侧 `resolveDensityDpi` 的 `>= DENSITY_MIN` 同口径
        assertEquals(UiScaleInput.DENSITY_MIN, UiScaleInput.parseDensity(UiScaleInput.DENSITY_MIN.toString()))
    }

    @Test
    fun parseDensity_rejectsBelowsFloorExceptSentinel() {
        // 71 / 0 / -2 既不是哨兵也不到下限：跳过写盘，存档保持原值（与改造前一致）
        assertNull(UiScaleInput.parseDensity("71"))
        assertNull(UiScaleInput.parseDensity("0"))
        assertNull(UiScaleInput.parseDensity("-2"))
        assertNull(UiScaleInput.parseDensity("-100"))
    }

    @Test
    fun parseDensity_rejectsNonNumericInsteadOfThrowing() {
        assertNull(UiScaleInput.parseDensity("设置Density"))
        assertNull(UiScaleInput.parseDensity("400px"))
        assertNull(UiScaleInput.parseDensity("400.0"))
        assertNull(UiScaleInput.parseDensity(""))
        assertNull(UiScaleInput.parseDensity("   "))
        assertNull(UiScaleInput.parseDensity(null))
    }

    @Test
    fun parseDensity_resetToUnsetReachesDefaultDensity() {
        // 整条回归链（反馈：默认是 -1 却改不回去）：
        // 写侧放行 -1 → 读侧回落到「基线 × 界面大小」，界面回到默认密度。
        val stored = UiScaleInput.parseDensity("-1")!!
        assertEquals(UiScaleInput.DENSITY_UNSET, stored)
        assertEquals(189, UiScaleInput.resolveDensityDpi(189, stored, 1.0f))
        // 对照：改之前那个值（400）确实是绝对覆盖
        val override = UiScaleInput.parseDensity("400")!!
        assertEquals(400, UiScaleInput.resolveDensityDpi(189, override, 1.0f))
    }
}
