package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [CacheSortOrder] 的单测：只验「下标怎么排」，不碰界面也不碰偏好。
 * 菜单长什么样、箭头指向哪边属于观感，留给人工验收。
 */
class CacheSortOrderTest {

    private fun spec(field: CacheSortOrder.Field, ascending: Boolean) =
        CacheSortOrder.Spec(field, ascending)

    /** 用不到的取数函数一律传 0：顺带证明排序不会去碰无关字段。 */
    private fun order(
        indices: List<Int>,
        spec: CacheSortOrder.Spec,
        titleAt: (Int) -> String = { "" },
        timeAt: (Int) -> Long = { 0L },
        sizeAt: (Int) -> Long = { 0L },
        durationAt: (Int) -> Long = { 0L }
    ) = CacheSortOrder.order(indices, spec, titleAt, timeAt, sizeAt, durationAt)

    @Test
    fun `名字按拼音升序`() {
        // 扫描顺序恰好也是 Unicode 码位序；拼音序应当 阿 < 布 < 查，所以期望 1,2,0
        val titles = listOf("查理和巧克力工厂", "阿尔法城", "布拉格之恋")
        val result = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.NAME, true), titleAt = { titles[it] })
        assertEquals(listOf(1, 2, 0), result)
    }

    @Test
    fun `名字降序与升序互为逆序`() {
        val titles = listOf("查理和巧克力工厂", "阿尔法城", "布拉格之恋")
        val result = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.NAME, false), titleAt = { titles[it] })
        assertEquals(listOf(0, 2, 1), result)
    }

    @Test
    fun `空标题固定排末尾且不随方向翻转`() {
        val titles = listOf("阿", "", "布")
        val asc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.NAME, true), titleAt = { titles[it] })
        val desc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.NAME, false), titleAt = { titles[it] })
        assertEquals(listOf(0, 2, 1), asc)
        assertEquals(listOf(2, 0, 1), desc)
    }

    @Test
    fun `下载时间默认新的在前`() {
        val times = listOf(100L, 300L, 0L, 200L)
        val result = order(listOf(0, 1, 2, 3), spec(CacheSortOrder.Field.TIME, false), timeAt = { times[it] })
        assertEquals(listOf(1, 3, 0, 2), result)
    }

    @Test
    fun `下载时间升序时旧的在前`() {
        val times = listOf(100L, 300L, 0L, 200L)
        val result = order(listOf(0, 1, 2, 3), spec(CacheSortOrder.Field.TIME, true), timeAt = { times[it] })
        assertEquals(listOf(0, 3, 1, 2), result)
    }

    @Test
    fun `大小升序小的在前`() {
        val sizes = listOf(5L, 1L, 3L)
        val asc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.SIZE, true), sizeAt = { sizes[it] })
        val desc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.SIZE, false), sizeAt = { sizes[it] })
        assertEquals(listOf(1, 2, 0), asc)
        assertEquals(listOf(0, 2, 1), desc)
    }

    @Test
    fun `时长未知排末尾`() {
        // 0 = 时长没探全或未探到，两个方向都只能垫底，否则会窜到最前面
        val durations = listOf(0L, 120L, 60L)
        val asc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.DURATION, true), durationAt = { durations[it] })
        val desc = order(listOf(0, 1, 2), spec(CacheSortOrder.Field.DURATION, false), durationAt = { durations[it] })
        assertEquals(listOf(2, 1, 0), asc)
        assertEquals(listOf(1, 2, 0), desc)
    }

    @Test
    fun `值相等时保持扫描顺序`() {
        val sizes = listOf(7L, 1L, 7L, 1L)
        val result = order(listOf(0, 1, 2, 3), spec(CacheSortOrder.Field.SIZE, false), sizeAt = { sizes[it] })
        assertEquals(listOf(0, 2, 1, 3), result)
    }

    @Test
    fun `降序保留同值和未知项各自的扫描顺序且不改原列表`() {
        val scan = arrayListOf(3, 4, 2, 0, 1)
        val times = listOf(0L, Long.MAX_VALUE, 1L, -1L, Long.MAX_VALUE)
        val result = order(scan, CacheSortOrder.Spec.of(CacheSortOrder.Field.TIME), timeAt = { times[it] })
        assertEquals(listOf(4, 1, 2, 3, 0), result)
        assertEquals(listOf(3, 4, 2, 0, 1), scan)
    }

    @Test
    fun `手动顺序原样返回`() {
        val scan = listOf(4, 2, 0)
        assertEquals(scan, order(scan, CacheSortOrder.Spec.MANUAL))
    }

    @Test
    fun `只有一条时不做任何排序`() {
        assertEquals(listOf(3), order(listOf(3), spec(CacheSortOrder.Field.NAME, true), titleAt = { "x" }))
    }

    @Test
    fun `再点同一项切方向`() {
        val current = CacheSortOrder.Spec.of(CacheSortOrder.Field.SIZE)
        assertEquals(false, current.ascending)
        assertEquals(true, CacheSortOrder.pick(current, CacheSortOrder.Field.SIZE).ascending)
    }

    @Test
    fun `换字段回到该字段的默认方向`() {
        val current = spec(CacheSortOrder.Field.SIZE, true)
        val next = CacheSortOrder.pick(current, CacheSortOrder.Field.TIME)
        assertEquals(CacheSortOrder.Field.TIME, next.field)
        assertEquals(false, next.ascending)
    }

    @Test
    fun `点手动项回到手动顺序`() {
        val current = spec(CacheSortOrder.Field.NAME, false)
        assertEquals(CacheSortOrder.Spec.MANUAL, CacheSortOrder.pick(current, CacheSortOrder.Field.MANUAL))
    }

    @Test
    fun `存档键认不出时回落到手动`() {
        assertEquals(CacheSortOrder.Field.MANUAL, CacheSortOrder.Field.fromKey(null))
        assertEquals(CacheSortOrder.Field.MANUAL, CacheSortOrder.Field.fromKey(""))
        assertEquals(CacheSortOrder.Field.MANUAL, CacheSortOrder.Field.fromKey("newest"))
        assertEquals(CacheSortOrder.Field.DURATION, CacheSortOrder.Field.fromKey("duration"))
    }
}
