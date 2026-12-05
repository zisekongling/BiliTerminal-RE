package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多选状态机（26.12.05 抽公共多选组件时新增）。
 *
 * 断言覆盖三条容易走偏的口径：不可勾条目不算分母、上限截断后「全选」要变「取消全选」、
 * 分组的全选只看组内。
 */
class MultiSelectModelTest {

    private fun model(vararg selectable: Boolean, limit: Int = 0) =
        MultiSelectModel(booleanArrayOf(*selectable), limit)

    @Test
    fun `点一下勾上 再点一下取消`() {
        val m = model(true, true, true)
        assertEquals(ToggleResult.CHECKED, m.toggle(1))
        assertTrue(m.isChecked(1))
        assertEquals(1, m.count())
        assertEquals(ToggleResult.UNCHECKED, m.toggle(1))
        assertFalse(m.isChecked(1))
        assertEquals(0, m.count())
    }

    @Test
    fun `不可勾的条目点不动也不计数`() {
        val m = model(true, false, true)
        assertEquals(ToggleResult.NOT_SELECTABLE, m.toggle(1))
        assertFalse(m.isChecked(1))
        assertEquals(2, m.selectableCount)
    }

    @Test
    fun `越界下标一律当作不可勾`() {
        val m = model(true)
        assertEquals(ToggleResult.NOT_SELECTABLE, m.toggle(-1))
        assertEquals(ToggleResult.NOT_SELECTABLE, m.toggle(9))
        assertFalse(m.isSelectable(9))
        assertFalse(m.isChecked(9))
    }

    @Test
    fun `勾到上限后继续勾会被拒且计数不变`() {
        val m = model(true, true, true, limit = 2)
        assertEquals(ToggleResult.CHECKED, m.toggle(0))
        assertEquals(ToggleResult.CHECKED, m.toggle(1))
        assertEquals(ToggleResult.BLOCKED, m.toggle(2))
        assertEquals(2, m.count())
        assertFalse(m.isChecked(2))
        assertTrue(m.isAtCap())
    }

    @Test
    fun `全选被上限截断 多出来的不勾`() {
        val m = model(true, true, true, true, limit = 2)
        assertTrue(m.selectAll())
        assertEquals(2, m.count())
        assertArrayEquals(intArrayOf(0, 1), m.selectedIndices())
    }

    @Test
    fun `全选没被截断时不提示`() {
        val m = model(true, true, limit = 5)
        assertFalse(m.selectAll())
        assertEquals(2, m.count())
    }

    @Test
    fun `勾满上限后 allSelected 为真 再全选是清空`() {
        val m = model(true, true, true, true, limit = 2)
        m.selectAll()
        assertTrue(m.allSelected())
        assertFalse(m.toggleAll())
        assertEquals(0, m.count())
    }

    @Test
    fun `上限大于可勾数时 cap 回落到可勾数`() {
        val m = model(true, false, true, limit = 100)
        assertEquals(2, m.cap)
        assertFalse(m.selectAll())
        assertEquals(2, m.count())
        assertTrue(m.allSelected())
    }

    @Test
    fun `全部可勾时才可能 allSelected`() {
        val m = model(true, false)
        assertFalse(m.allSelected())
        m.setChecked(0, true)
        assertTrue(m.allSelected())
    }

    @Test
    fun `一条可勾的都没有时 allSelected 恒假`() {
        val m = model(false, false)
        assertEquals(0, m.cap)
        assertFalse(m.allSelected())
        assertFalse(m.selectAll())
        assertFalse(m.toggleAll())
        assertEquals(0, m.count())
    }

    @Test
    fun `setChecked 越过上限会被拒`() {
        val m = model(true, true, true, limit = 1)
        assertTrue(m.setChecked(0, true))
        assertFalse(m.setChecked(1, true))
        assertEquals(1, m.count())
        assertTrue(m.setChecked(0, false))
        assertFalse(m.setChecked(0, false))
        assertEquals(0, m.count())
    }

    @Test
    fun `setChecked 对不可勾条目无效`() {
        val m = model(false)
        assertFalse(m.setChecked(0, true))
        assertEquals(0, m.count())
    }

    @Test
    fun `初始勾选按上限截断 超出的部分静默忽略`() {
        val m = model(true, true, true, limit = 2)
        for (i in 0..2) m.setChecked(i, true)
        assertEquals(2, m.count())
        assertArrayEquals(intArrayOf(0, 1), m.selectedIndices())
    }

    @Test
    fun `组内全勾才算全选本组 且忽略不可勾项`() {
        val m = model(true, false, true)
        assertFalse(m.groupAllSelected(intArrayOf(0, 1)))
        m.setChecked(0, true)
        assertTrue(m.groupAllSelected(intArrayOf(0, 1)))
        assertFalse(m.groupAllSelected(intArrayOf(0, 1, 2)))
    }

    @Test
    fun `组里没有可勾项时全选本组为假`() {
        val m = model(true, false)
        assertFalse(m.groupAllSelected(intArrayOf(1)))
    }

    @Test
    fun `全选本组被上限挡住要返回截断标记`() {
        val m = model(true, true, true, limit = 2)
        assertTrue(m.selectGroup(intArrayOf(0, 1, 2)))
        assertEquals(2, m.count())
        assertTrue(m.selectGroup(intArrayOf(0, 1, 2)))
    }

    @Test
    fun `全选本组没被挡住时不报截断`() {
        val m = model(true, true, true)
        assertFalse(m.selectGroup(intArrayOf(0, 1)))
        assertEquals(2, m.count())
        assertFalse(m.isChecked(2))
    }

    @Test
    fun `取消本组只清组内`() {
        val m = model(true, true, true)
        m.selectAll()
        m.clearGroup(intArrayOf(1))
        assertTrue(m.isChecked(0))
        assertFalse(m.isChecked(1))
        assertTrue(m.isChecked(2))
        assertEquals(2, m.count())
    }

    @Test
    fun `组内计数只数已勾`() {
        val m = model(true, true, false)
        m.setChecked(0, true)
        assertEquals(1, m.countIn(intArrayOf(0, 1, 2)))
        assertEquals(0, m.countIn(intArrayOf(2)))
    }

    @Test
    fun `已勾下标升序返回`() {
        val m = model(true, true, true)
        m.toggle(2)
        m.toggle(0)
        assertArrayEquals(intArrayOf(0, 2), m.selectedIndices())
    }

    @Test
    fun `空列表不崩`() {
        val m = MultiSelectModel(BooleanArray(0), 10)
        assertEquals(0, m.size)
        assertEquals(0, m.cap)
        assertFalse(m.allSelected())
        assertEquals(0, m.selectedIndices().size)
        assertEquals(0, m.count())
    }
}
