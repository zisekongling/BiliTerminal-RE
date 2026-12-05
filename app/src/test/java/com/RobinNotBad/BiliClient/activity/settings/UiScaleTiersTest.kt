package com.RobinNotBad.BiliClient.activity.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「界面缩放」档位换算的纯函数单测。
 *
 * 覆盖三种存量用户：只调过「界面大小」（DPI）的、只调过「设置Density」的、两个都没动过的，
 * 合并成一个档位选择后界面上必须显示成正确的档位，不能出现「显示标准其实是别的」。
 */
class UiScaleTiersTest {

    @Test
    fun `四档各有固定倍率且自定义没有`() {
        assertEquals(0.85f, UiScaleTiers.dpiOf(UiScaleTiers.SMALL))
        assertEquals(1.0f, UiScaleTiers.dpiOf(UiScaleTiers.STANDARD))
        assertEquals(1.15f, UiScaleTiers.dpiOf(UiScaleTiers.LARGE))
        assertEquals(1.3f, UiScaleTiers.dpiOf(UiScaleTiers.XLARGE))
        assertNull(UiScaleTiers.dpiOf(UiScaleTiers.CUSTOM))
        assertNull(UiScaleTiers.dpiOf("不存在的档位"))
    }

    @Test
    fun `档位顺序即选项顺序且自定义在最后`() {
        assertEquals(
            listOf(
                UiScaleTiers.SMALL,
                UiScaleTiers.STANDARD,
                UiScaleTiers.LARGE,
                UiScaleTiers.XLARGE,
                UiScaleTiers.CUSTOM
            ),
            UiScaleTiers.ALL
        )
        assertEquals(UiScaleTiers.STANDARD, UiScaleTiers.DEFAULT)
    }

    @Test
    fun `倍率反推档位带容差`() {
        assertEquals(UiScaleTiers.SMALL, UiScaleTiers.tierOf(0.85f))
        assertEquals(UiScaleTiers.STANDARD, UiScaleTiers.tierOf(1.0f))
        // 手表上 float 存取会有极小误差，容差内仍算同一档
        assertEquals(UiScaleTiers.LARGE, UiScaleTiers.tierOf(1.151f))
        assertEquals(UiScaleTiers.XLARGE, UiScaleTiers.tierOf(1.298f))
        // 不在任何档位上 → 老用户手调过的值
        assertNull(UiScaleTiers.tierOf(1.07f))
        assertNull(UiScaleTiers.tierOf(2.0f))
    }

    @Test
    fun `全新用户与只调过界面大小的老用户按倍率显示档位`() {
        // 什么都没动过
        assertEquals(
            UiScaleTiers.STANDARD,
            UiScaleTiers.resolve(null, UiScaleTiers.DEFAULT_DPI, UiScaleTiers.DEFAULT_DENSITY)
        )
        // 老用户只把「界面大小」调成 1.15
        assertEquals(
            UiScaleTiers.LARGE,
            UiScaleTiers.resolve(null, 1.15f, UiScaleTiers.DEFAULT_DENSITY)
        )
        // 调成了档位之外的值 → 自定义
        assertEquals(
            UiScaleTiers.CUSTOM,
            UiScaleTiers.resolve(null, 1.07f, UiScaleTiers.DEFAULT_DENSITY)
        )
    }

    @Test
    fun `只调过 Density 的老用户显示为自定义`() {
        // 没存过档位、但 DENSITY 不是「跟随系统」：不能显示成「标准」，否则显示与实际不符
        assertEquals(UiScaleTiers.CUSTOM, UiScaleTiers.resolve(null, 1.0f, 320))
        // 存过档位后 Density 已被归位，不再影响结果
        assertEquals(UiScaleTiers.STANDARD, UiScaleTiers.resolve(UiScaleTiers.STANDARD, 1.0f, 320))
    }

    @Test
    fun `存过自定义就尊重用户选择`() {
        // 倍率碰巧等于某档，但用户明确选了「自定义」：仍显示自定义，否则「自定义倍率」那一行会消失
        assertEquals(UiScaleTiers.CUSTOM, UiScaleTiers.resolve(UiScaleTiers.CUSTOM, 1.0f, UiScaleTiers.DEFAULT_DENSITY))
    }

    @Test
    fun `档位与实际倍率不一致时以倍率为准`() {
        // 正常流程下选档会同时写倍率，两者不会不一致；万一被别处改了倍率（首启引导页也会写），
        // 界面必须显示实际生效的那一档，而不是记着旧选择
        assertEquals(UiScaleTiers.STANDARD, UiScaleTiers.resolve(UiScaleTiers.LARGE, 1.0f, UiScaleTiers.DEFAULT_DENSITY))
    }

    @Test
    fun `选档后写回的倍率`() {
        assertEquals(1.3f, UiScaleTiers.dpiAfterPick(UiScaleTiers.XLARGE, 1.07f))
        // 选「自定义」不动原倍率
        assertEquals(1.07f, UiScaleTiers.dpiAfterPick(UiScaleTiers.CUSTOM, 1.07f))
    }
}
