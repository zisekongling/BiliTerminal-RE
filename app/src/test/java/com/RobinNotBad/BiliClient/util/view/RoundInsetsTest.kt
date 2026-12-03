package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「界面边距」+ 圆屏适配的留白算法（26.11.02：伪装页未做圆屏适配）。
 *
 * 断言里用的 380×380 / 320×320 与 [DialogSizingTest] 一致，都是圆形手表上的常见面板。
 * 这套算术原先只存在于 `BaseActivity.onCreate`，伪装页另抄了一份还把百分比当 dp——
 * 这里把它钉死，两边以后都只能走 [RoundInsets]。
 */
class RoundInsetsTest {

    @Test
    fun 界面边距按百分比算而不是按dp() {
        // 380 屏、横 5% / 纵 3%：19 / 11（伪装页原来算的是 5 / 3）
        assertEquals(
            RoundInsets.Insets(left = 19, top = 11, right = 19, bottom = 11),
            RoundInsets.compute(380, 380, 5, 3, round = false)
        )
    }

    @Test
    fun 圆屏适配在底部多让三个百分点() {
        // 圆形表盘底部被表冠/下巴压住一段：380 × 3% = 11，叠在纵边距 11 之上
        assertEquals(
            RoundInsets.Insets(left = 19, top = 11, right = 19, bottom = 22),
            RoundInsets.compute(380, 380, 5, 3, round = true)
        )
        // 只开了圆屏、没设边距：底部仍然让（这一档原先被 `边距全 0 就整段跳过` 挡掉了）
        assertEquals(
            RoundInsets.Insets(left = 0, top = 0, right = 0, bottom = 11),
            RoundInsets.compute(380, 380, 0, 0, round = true)
        )
    }

    @Test
    fun 边距百分比越界时按上下限夹() {
        // 负值当 0；超过 30% 按 30% 算（设置页输入框上限 30，改库/恢复备份可能塞进更大的值）
        assertEquals(
            RoundInsets.Insets(left = 0, top = 0, right = 0, bottom = 0),
            RoundInsets.compute(380, 380, -5, -1, round = false)
        )
        assertEquals(
            RoundInsets.Insets(left = 114, top = 114, right = 114, bottom = 114),
            RoundInsets.compute(380, 380, 200, 200, round = false)
        )
    }

    @Test
    fun 全零边距与非零边距的判据() {
        assertTrue(RoundInsets.compute(380, 380, 0, 0, round = false).isEmpty)
        assertTrue(!RoundInsets.compute(380, 380, 5, 0, round = false).isEmpty)
        // 只有圆屏底部那 3%：也不能当成"全零"跳过（伪装页/页面的门槛就靠它）
        assertTrue(!RoundInsets.compute(380, 380, 0, 0, round = true).isEmpty)
    }

    @Test
    fun 内接正方形边距能把整屏内容收进圆内() {
        // 380 表盘：内接正方形边长 380 / √2 = 268.7，边距要 ceil 到 56 才不会差那 0.3px
        assertEquals(56, RoundInsets.inscribedInsetPx(380))
        for (d in intArrayOf(320, 360, 380, 400, 450, 466)) {
            val edge = RoundInsets.inscribedInsetPx(d)
            val side = d - edge * 2
            assertTrue(
                "直径 $d：收进来的 ${side}×${side} 仍落在圆外（边距 $edge）",
                DialogSizing.fitsInRoundScreen(side, side, d)
            )
            // 收得进来，但也不能收得过分：至少留 0.68 × 直径
            assertTrue("直径 $d：边距 $edge 把内容收得太小", side >= (d * 0.68f).toInt())
        }
        // 退化尺寸不能算出负数边距
        assertEquals(0, RoundInsets.inscribedInsetPx(0))
        assertEquals(0, RoundInsets.inscribedInsetPx(-100))
    }

    @Test
    fun 圆屏下载总进度栏收进内接正方形后整条都在圆内() {
        // 反馈 #377：底栏贴在屏幕最下沿、左右顶边，圆屏上四个角都落在圆外
        for (d in intArrayOf(320, 360, 380, 400, 454, 466)) {
            val inset = RoundInsets.bottomBarInsetPx(d, d, round = true)
            assertEquals("直径 $d：左右内缩应等于内接正方形边距", RoundInsets.inscribedInsetPx(d), inset)
            // 非方屏按短边（=表盘直径）算，不能比同直径的方屏收得更少
            assertEquals(inset, RoundInsets.bottomBarInsetPx(d, d + 60, round = true))
            assertEquals(inset, RoundInsets.bottomBarInsetPx(d + 60, d, round = true))
            val width = d - inset * 2
            // 收得进来，但也别收得过分：栏宽至少留 0.68 × 直径
            assertTrue("直径 $d：栏宽 $width 收得太小", width >= (d * 0.68f).toInt())
            // 栏高按单行 40、两行 76、大字号 120 三种都试：整条必须都在圆内
            for (height in intArrayOf(40, 76, 120)) {
                assertTrue(
                    "直径 $d、栏高 $height：底栏仍越界（左右各缩 $inset、宽 $width）",
                    RoundInsets.bottomBarFitsInCircle(d, inset, inset, height)
                )
            }
        }
    }

    @Test
    fun 方屏下载总进度栏一点不动() {
        // 方屏返回 0，调用方据此整段跳过：边距 / 字号 / 三列排布与改动前完全一致
        for (d in intArrayOf(320, 360, 380, 466)) {
            assertEquals(0, RoundInsets.bottomBarInsetPx(d, d, round = false))
        }
        // 尺寸拿不到（0 / 负数）时不许算出负数边距
        assertEquals(0, RoundInsets.bottomBarInsetPx(0, 0, round = true))
        assertEquals(0, RoundInsets.bottomBarInsetPx(-100, -100, round = true))
    }

    @Test
    fun 贴着屏幕底边的整条栏在圆屏上确实越界() {
        // 改动前的几何：左右顶边、底边贴屏。380 表盘上底角离圆心 √(190²+190²) ≈ 268 > 190
        assertTrue(!RoundInsets.bottomBarFitsInCircle(380, 0, 0, 76))
        // 只左右内缩、底部不动，或只在底部抬一下，都还是出界（最远点永远在角上）
        assertTrue(!RoundInsets.bottomBarFitsInCircle(380, 56, 0, 76))
        assertTrue(!RoundInsets.bottomBarFitsInCircle(380, 0, 56, 76))
        // 两边都收进内接正方形：底角正好落在圆上
        assertTrue(RoundInsets.bottomBarFitsInCircle(380, 56, 56, 76))
        // 尺寸未知：不做裁定直接放行（调用方那边 inset 为 0，已经跳过了）
        assertTrue(RoundInsets.bottomBarFitsInCircle(0, 0, 0, 76))
    }

    @Test
    fun 底栏额外边距要减掉页面已经让出的那一圈() {
        // 页面容器已经让过 3% 屏高（380 上是 11），底栏只补 56 - 11 = 45
        assertEquals(45, RoundInsets.bottomBarExtraMarginPx(56, 11))
        // 已经让得比要的还多（大边距）：补 0，别把栏顶到屏幕中间去
        assertEquals(0, RoundInsets.bottomBarExtraMarginPx(56, 56))
        assertEquals(0, RoundInsets.bottomBarExtraMarginPx(56, 100))
        // 方屏（不需要收）：也是 0
        assertEquals(0, RoundInsets.bottomBarExtraMarginPx(0, 0))
        // 任意「界面边距」下，页面让出的 + 底栏补的合计净空都不能小于要的那一圈，且仍要在圆内
        for (d in intArrayOf(320, 360, 380, 466)) {
            val inset = RoundInsets.bottomBarInsetPx(d, d, round = true)
            for (padV in intArrayOf(0, 3, 10, 30)) {
                val applied = RoundInsets.compute(d, d, 0, padV, round = true).bottom
                val gap = applied + RoundInsets.bottomBarExtraMarginPx(inset, applied)
                assertTrue("直径 $d、纵边距 $padV%：净空 $gap 小于需要的 $inset", gap >= inset)
                assertTrue(
                    "直径 $d、纵边距 $padV%：合计净空 $gap 下底栏仍越界",
                    RoundInsets.bottomBarFitsInCircle(d, inset, gap, 76)
                )
            }
        }
    }
}
