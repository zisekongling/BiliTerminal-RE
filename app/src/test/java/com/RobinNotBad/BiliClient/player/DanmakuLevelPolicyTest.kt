package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.model.DanmakuElem
import com.RobinNotBad.BiliClient.model.DmSegMobileReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹幕等级屏蔽（[DanmakuLevelPolicy]）。
 *
 * 这里钉三件事：**阈值解析的兜底**、**边界语义（0 = 不屏蔽、等于阈值放行）**、
 * 以及**过滤不改进参**（分段对象还被窗口加载器 / 缓存持有，就地改会串台）。
 */
class DanmakuLevelPolicyTest {

    private fun elem(weight: Int): DanmakuElem = DanmakuElem(
        1L, 0, 1, 25, 0xFFFFFF, "hash", "text", 0L, weight, "", 0, "1", 0, ""
    )

    private fun segment(vararg weights: Int): DmSegMobileReply =
        DmSegMobileReply(weights.map { elem(it) }.toMutableList())

    @Test
    fun 阈值解析有兜底() {
        assertEquals(0, DanmakuLevelPolicy.parseStored(null))
        assertEquals(0, DanmakuLevelPolicy.parseStored(""))
        assertEquals(0, DanmakuLevelPolicy.parseStored("abc"))
        assertEquals(3, DanmakuLevelPolicy.parseStored(" 3 "))
        // 越界夹回 0..10
        assertEquals(10, DanmakuLevelPolicy.parseStored("99"))
        assertEquals(0, DanmakuLevelPolicy.parseStored("-5"))
    }

    @Test
    fun 零表示不屏蔽() {
        assertFalse(DanmakuLevelPolicy.isBlocked(0, 0))
        assertFalse(DanmakuLevelPolicy.isBlocked(10, 0))
        // 负阈值按 0 处理
        assertFalse(DanmakuLevelPolicy.isBlocked(0, -3))
    }

    @Test
    fun 低于阈值才屏蔽_等于阈值放行() {
        assertTrue(DanmakuLevelPolicy.isBlocked(2, 3))
        assertFalse("等于阈值要显示（『某等级以下』不含该等级）", DanmakuLevelPolicy.isBlocked(3, 3))
        assertFalse(DanmakuLevelPolicy.isBlocked(9, 3))
    }

    @Test
    fun 过滤分段丢掉低档弹幕() {
        val source = segment(0, 5, 2, 10)
        val filtered = DanmakuLevelPolicy.filterSegment(source, 3)
        assertEquals(listOf(5, 10), filtered.elems.map { it.weight })
        // 原分段不能被改：调用方可能还持有它
        assertEquals(listOf(0, 5, 2, 10), source.elems.map { it.weight })
    }

    @Test
    fun 不需要过滤时原样返回() {
        val source = segment(5, 6)
        assertSame("阈值 0 不该新建对象", source, DanmakuLevelPolicy.filterSegment(source, 0))
        assertSame("全部达标也不该新建对象", source, DanmakuLevelPolicy.filterSegment(source, 3))
    }

    @Test
    fun 整段被滤空时返回空列表段() {
        val filtered = DanmakuLevelPolicy.filterSegment(segment(0, 1), 5)
        assertTrue(filtered.elems.isEmpty())
    }

    @Test
    fun 批量过滤同样不动入参() {
        val a = segment(0, 9)
        val b = segment(1)
        val filtered = DanmakuLevelPolicy.filterSegments(listOf(a, b), 5)
        assertEquals(listOf(9), filtered[0].elems.map { it.weight })
        assertTrue(filtered[1].elems.isEmpty())
        assertEquals(listOf(0, 9), a.elems.map { it.weight })
        assertEquals(listOf(1), b.elems.map { it.weight })
        // 阈值 0 / 空列表都原样返回
        assertSame(a, DanmakuLevelPolicy.filterSegment(a, 0))
        val empty = emptyList<DmSegMobileReply>()
        assertSame(empty, DanmakuLevelPolicy.filterSegments(empty, 5))
    }

    @Test
    fun 设置页档位与取值一一对应() {
        assertEquals(11, DanmakuLevelPolicy.displayNames.size)
        assertEquals(DanmakuLevelPolicy.displayNames.size, DanmakuLevelPolicy.storedValues.size)
        assertEquals("不屏蔽", DanmakuLevelPolicy.displayNames.first())
        assertEquals(DanmakuLevelPolicy.DEFAULT.toString(), DanmakuLevelPolicy.storedValues.first())
        assertEquals("Lv10", DanmakuLevelPolicy.displayNames.last())
        assertEquals("10", DanmakuLevelPolicy.storedValues.last())
    }
}
