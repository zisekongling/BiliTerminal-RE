package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拖动连选状态机（26.12.11，多选界面「长按起手、按住滑动连选」）。
 *
 * 断言钉住用户拍板的三条口径：锚点只加不减、滑过按开关语义、同一次手势每条只动一次。
 * 命中哪一行由调用方算好传进来，所以这里不需要 Android 环境。
 */
class DragSelectGestureTest {

    /** 假列表：记录每次翻动，模拟页面那套「勾上 / 取消」。 */
    private class FakeRows(vararg initial: Boolean) {
        val checked = BooleanArray(initial.size) { initial[it] }
        val toggled = ArrayList<Int>()

        fun gesture() = DragSelectGesture(
            onAnchor = anchor@{ index ->
                if (index !in checked.indices) return@anchor false
                // 只加不减：已经勾着就保持，不走进翻动分支
                if (!checked[index]) {
                    checked[index] = true
                    toggled.add(index)
                }
                true
            },
            onToggle = { index ->
                if (index in checked.indices) {
                    checked[index] = !checked[index]
                    toggled.add(index)
                }
            }
        )
    }

    @Test
    fun `长按起手把落点勾上并把锚点立在那里`() {
        val rows = FakeRows(false, false, false)
        val g = rows.gesture()
        assertTrue(g.begin(1))
        assertTrue(g.active)
        assertEquals(1, g.anchor)
        assertEquals(1, g.current)
        assertTrue(rows.checked[1])
        // 起手只动落点这一条，别人不受影响
        assertFalse(rows.checked[0])
        assertFalse(rows.checked[2])
        assertEquals(listOf(1), rows.toggled)
    }

    @Test
    fun `往下滑过的条目按顺序全部勾上`() {
        val rows = FakeRows(false, false, false, false)
        val g = rows.gesture()
        g.begin(0)
        g.moveTo(3)
        assertEquals(listOf(true, true, true, true), rows.checked.toList())
        // 区间补齐：不是只处理落点那一行
        assertEquals(listOf(0, 1, 2, 3), rows.toggled)
        assertEquals(3, g.current)
    }

    @Test
    fun `往上滑同样补齐区间`() {
        val rows = FakeRows(false, false, false)
        val g = rows.gesture()
        g.begin(2)
        g.moveTo(0)
        assertEquals(listOf(true, true, true), rows.checked.toList())
        // 从落点往回补，顺序是 1 然后 0
        assertEquals(listOf(2, 1, 0), rows.toggled)
        assertEquals(0, g.current)
    }

    @Test
    fun `滑过已经勾着的条目会把它取消`() {
        val rows = FakeRows(false, true, false)
        val g = rows.gesture()
        g.begin(0)
        g.moveTo(2)
        // 开关语义：扫过去就是「翻一遍」
        assertEquals(listOf(true, false, true), rows.checked.toList())
    }

    @Test
    fun `锚点已经勾着时不会被自己取消`() {
        val rows = FakeRows(false, true, false)
        val g = rows.gesture()
        assertTrue(g.begin(1))
        assertTrue("长按落点只加不减", rows.checked[1])
        // 起手这一下没有走翻动分支
        assertEquals(emptyList<Int>(), rows.toggled)
    }

    @Test
    fun `同一条在一次手势里只翻一次`() {
        val rows = FakeRows(false, false, false, false)
        val g = rows.gesture()
        g.begin(0)
        g.moveTo(3)
        // 手抖 / 来回扫：中央那几行不该被反复翻成闪烁
        g.moveTo(1)
        g.moveTo(3)
        assertEquals(listOf(true, true, true, true), rows.checked.toList())
        assertEquals(listOf(0, 1, 2, 3), rows.toggled)
    }

    @Test
    fun `抬手后状态清空 下一次手势从零开始`() {
        val rows = FakeRows(false, false, false)
        val g = rows.gesture()
        g.begin(1)
        g.end()
        assertFalse(g.active)
        assertEquals(DragSelectGesture.NO_INDEX, g.anchor)
        assertEquals(DragSelectGesture.NO_INDEX, g.current)
        // 手势之外 moveTo 什么也不做
        g.moveTo(2)
        assertFalse(rows.checked[2])

        // 新一次手势可以重新翻已经翻过的那一条
        assertTrue(g.begin(1))
        g.moveTo(2)
        assertEquals(listOf(false, true, true), rows.checked.toList())
    }

    @Test
    fun `鱼眼边缘空白对应无下标时不能选中条目`() {
        val rows = FakeRows(false, false, false)
        val g = rows.gesture()
        assertTrue(g.begin(0))
        g.moveTo(DragSelectGesture.NO_INDEX)
        assertEquals(listOf(0), rows.toggled)
        g.moveTo(1)
        assertEquals(listOf(0, 1), rows.toggled)
    }

    @Test
    fun `移到同一行不算移动`() {
        val rows = FakeRows(false, false)
        val g = rows.gesture()
        g.begin(0)
        g.moveTo(0)
        assertEquals(listOf(true, false), rows.checked.toList())
    }

    @Test
    fun `这一行不参与时手势根本不开始`() {
        val rows = FakeRows(false, false)
        val g = DragSelectGesture(onAnchor = { false }, onToggle = { rows.toggled.add(it) })
        assertFalse(g.begin(0))
        assertFalse(g.active)
        assertEquals(emptyList<Int>(), rows.toggled)
    }

    @Test
    fun `越界下标不让手势起来`() {
        val rows = FakeRows(false)
        val g = rows.gesture()
        assertFalse(g.begin(DragSelectGesture.NO_INDEX))
        assertFalse(g.begin(9))
        assertFalse(g.active)
    }

    @Test
    fun `拖动中途列表变短也不炸`() {
        // 列表被刷新成只剩一行：越界下标被跳过，不抛异常
        val shrunk = booleanArrayOf(false)
        val g2 = DragSelectGesture(
            onAnchor = { index ->
                if (index in shrunk.indices) shrunk[index] = true
                true
            },
            onToggle = { index -> if (index in shrunk.indices) shrunk[index] = !shrunk[index] }
        )
        g2.begin(0)
        g2.moveTo(5)
        assertTrue(shrunk[0])
    }
}
