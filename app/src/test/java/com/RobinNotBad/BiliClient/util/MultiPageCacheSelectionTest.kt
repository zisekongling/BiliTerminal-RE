package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住 [MultiPageCacheSelection]：多 P 缓存页的勾选判定全在这里，适配器与宿主只调方法不自己数。
 *
 * 这里最要紧的一条是「锁住的页既不参与可勾数、也不参与全选」——番剧缓存页踩过：已下载的那几页
 * 混进全选统计后，全选永远算不成全选，按钮字在「全选」与「取消全选」之间反复跳。
 */
class MultiPageCacheSelectionTest {

    // ---------- 计数 ----------

    @Test
    fun `可勾数只数没锁住的页`() {
        val locked = booleanArrayOf(false, true, false, true)
        assertEquals(2, MultiPageCacheSelection.selectableCount(locked))
    }

    @Test
    fun `一个字都勾不上时可勾数为零`() {
        assertEquals(0, MultiPageCacheSelection.selectableCount(booleanArrayOf(true, true)))
    }

    @Test
    fun `锁住的页即使勾着也不算选中`() {
        // 状态是后台查回来的：查出来之前用户可能已经勾了，变锁之后不能还数进「已选」
        val locked = booleanArrayOf(false, true, false)
        val checked = booleanArrayOf(true, true, false)
        assertEquals(1, MultiPageCacheSelection.selectedCount(locked, checked))
    }

    @Test
    fun `两条数组长度不一致时按短的算不越界`() {
        val locked = booleanArrayOf(false, false, false)
        val checked = booleanArrayOf(true)
        assertEquals(1, MultiPageCacheSelection.selectedCount(locked, checked))
        assertEquals(3, MultiPageCacheSelection.selectableCount(locked))
    }

    // ---------- 全选 ----------

    @Test
    fun `可勾的页全勾上才算全选`() {
        val locked = booleanArrayOf(false, true, false)
        assertTrue(MultiPageCacheSelection.allSelected(locked, booleanArrayOf(true, false, true)))
    }

    @Test
    fun `漏勾一页就不是全选`() {
        val locked = booleanArrayOf(false, false, false)
        assertFalse(MultiPageCacheSelection.allSelected(locked, booleanArrayOf(true, false, true)))
    }

    @Test
    fun `一页都不能勾时不算全选`() {
        // 全都下过了：这时候不能报全选，否则按钮会写成「取消全选」而实际上没得取消
        val locked = booleanArrayOf(true, true)
        assertFalse(MultiPageCacheSelection.allSelected(locked, booleanArrayOf(false, false)))
    }

    @Test
    fun `全选跳过锁住的页`() {
        val locked = booleanArrayOf(false, true, false)
        val checked = booleanArrayOf(false, false, false)
        MultiPageCacheSelection.applySelectAll(locked, checked, true)
        assertEquals(true, checked[0])
        assertEquals(true, checked[2])
        assertFalse("锁住的页不能被全选打开", checked[1])
    }

    @Test
    fun `全不选同样跳过锁住的页`() {
        val locked = booleanArrayOf(false, true, false)
        val checked = booleanArrayOf(true, true, true)
        MultiPageCacheSelection.applySelectAll(locked, checked, false)
        assertFalse(checked[0])
        assertFalse(checked[2])
        assertTrue("锁住的页保持原样，反正也不参与统计", checked[1])
    }

    // ---------- 点单页 ----------

    @Test
    fun `点一页来回翻转`() {
        val locked = booleanArrayOf(false)
        val checked = booleanArrayOf(false)
        assertTrue(MultiPageCacheSelection.toggle(locked, checked, 0))
        assertFalse(MultiPageCacheSelection.toggle(locked, checked, 0))
    }

    @Test
    fun `点锁住的页没反应`() {
        val locked = booleanArrayOf(true)
        val checked = booleanArrayOf(false)
        assertFalse(MultiPageCacheSelection.toggle(locked, checked, 0))
        assertFalse("锁住的页不能被点亮", checked[0])
    }

    @Test
    fun `越界下标不抛异常也不改状态`() {
        // 列表刷新的瞬间可能拿到过期下标：宁可点了没反应，不能让页面崩
        val locked = booleanArrayOf(false)
        val checked = booleanArrayOf(false)
        assertFalse(MultiPageCacheSelection.toggle(locked, checked, 5))
        assertFalse(checked[0])
    }

    // ---------- 入队用到的下标 ----------

    @Test
    fun `选中下标按列表顺序给出`() {
        val locked = booleanArrayOf(false, false, false, false)
        val checked = booleanArrayOf(true, false, true, false)
        assertEquals(listOf(0, 2), MultiPageCacheSelection.selectedIndices(locked, checked))
    }

    @Test
    fun `什么都没勾时下标为空`() {
        val locked = booleanArrayOf(false, false)
        val checked = booleanArrayOf(false, false)
        assertTrue(MultiPageCacheSelection.selectedIndices(locked, checked).isEmpty())
    }
}