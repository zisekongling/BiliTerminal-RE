package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Test

class RoundBottomBarPolicyTest {
    @Test
    fun `wrap content button drops wide tier min height`() {
        // 宽屏档 48dp、密度 2 → 96px；圆屏应回到自然高度
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(96, wrapContent = true))
        // 窄屏档 34dp、密度 2 → 68px；圆屏同样不保留额外最小高度
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(68, wrapContent = true))
    }

    @Test
    fun `fixed height bar keeps its min height`() {
        assertEquals(96, RoundBottomBarPolicy.compactedMinHeightPx(96, wrapContent = false))
    }

    @Test
    fun `zero or negative min height stays untouched`() {
        assertEquals(0, RoundBottomBarPolicy.compactedMinHeightPx(0, wrapContent = true))
        assertEquals(-1, RoundBottomBarPolicy.compactedMinHeightPx(-1, wrapContent = true))
    }

    @Test
    fun `fixed line box always uses bar content box`() {
        assertEquals(
            RoundBottomBarPolicy.VerticalBoundsMode.BAR_CONTENT_BOX,
            RoundBottomBarPolicy.verticalBoundsMode(
                fixedLineBox = true,
                autoSized = true,
                horizontalBaselineAligned = true
            )
        )
        assertEquals(
            RoundBottomBarPolicy.VerticalBoundsMode.BAR_CONTENT_BOX,
            RoundBottomBarPolicy.verticalBoundsMode(
                fixedLineBox = true,
                autoSized = false,
                horizontalBaselineAligned = false
            )
        )
    }

    @Test
    fun `auto sized fixed height button avoids dynamic line box`() {
        // 更新页 44dp MaterialButton（垂直容器或 baselineAligned=false 的横向行）
        assertEquals(
            RoundBottomBarPolicy.VerticalBoundsMode.VIEW_BOUNDS,
            RoundBottomBarPolicy.verticalBoundsMode(
                fixedLineBox = false,
                autoSized = true,
                horizontalBaselineAligned = false
            )
        )
        // 横向 baselineAligned=true 时子 View top/bottom 会随字号跳动，退回栏内容盒
        assertEquals(
            RoundBottomBarPolicy.VerticalBoundsMode.BAR_CONTENT_BOX,
            RoundBottomBarPolicy.verticalBoundsMode(
                fixedLineBox = false,
                autoSized = true,
                horizontalBaselineAligned = true
            )
        )
    }

    @Test
    fun `plain static text keeps line box precision`() {
        assertEquals(
            RoundBottomBarPolicy.VerticalBoundsMode.LINE_BOX,
            RoundBottomBarPolicy.verticalBoundsMode(
                fixedLineBox = false,
                autoSized = false,
                horizontalBaselineAligned = false
            )
        )
    }

    @Test
    fun `selection bar weight follows visual width with floor`() {
        // 退出多选 : 全选 : 删除 = 8 : 4 : 4（即 2 : 1 : 1）
        assertEquals(8f, RoundBottomBarPolicy.selectionBarWeight("退出多选"), 0.001f)
        assertEquals(4f, RoundBottomBarPolicy.selectionBarWeight("全选"), 0.001f)
        assertEquals(4f, RoundBottomBarPolicy.selectionBarWeight("删除"), 0.001f)
        // 带计数的删除和三字「全不选」按实际字符宽度增长
        assertEquals(6f, RoundBottomBarPolicy.selectionBarWeight("全不选"), 0.001f)
        assertEquals(7f, RoundBottomBarPolicy.selectionBarWeight("删除(9)"), 0.001f)
        // 极短或空文案保留最小权重 4，保住点击热区
        assertEquals(4f, RoundBottomBarPolicy.selectionBarWeight("×"), 0.001f)
        assertEquals(4f, RoundBottomBarPolicy.selectionBarWeight(""), 0.001f)
        assertEquals(4f, RoundBottomBarPolicy.selectionBarWeight(null), 0.001f)
    }
}
