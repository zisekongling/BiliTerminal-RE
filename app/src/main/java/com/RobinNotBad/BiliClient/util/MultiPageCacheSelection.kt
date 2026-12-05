package com.RobinNotBad.BiliClient.util

/**
 * 多 P 缓存页的勾选逻辑（纯函数：不碰视图、不碰网络，可单测）。
 *
 * 为什么单独抽出来：番剧缓存页把「能不能勾」和「勾没勾」摊在 SeasonItem 里，判定散在适配器与宿主
 * 两处，改一次要两边一起想。多 P 只有一层平铺，状态就是两条等长 BooleanArray，索引进出都在这里，
 * 适配器与页面只调方法、不自己数。
 *
 * 约定：`locked[i] == true` 表示这一页**勾不动**（已下载 / 队列中）。它既不参与「可勾数」，
 * 也不参与「全选」——否则已下载的那几页会让全选永远算不成全选（番剧页也踩过这个坑）。
 */
object MultiPageCacheSelection {

    /** 还能勾的页数。 */
    fun selectableCount(locked: BooleanArray): Int = locked.count { !it }

    /** 实际勾上的页数：锁住的页即便 checked 为 true 也不算。 */
    fun selectedCount(locked: BooleanArray, checked: BooleanArray): Int {
        val size = minOf(locked.size, checked.size)
        var count = 0
        for (index in 0 until size) if (!locked[index] && checked[index]) count++
        return count
    }

    /** 所有可勾的页都勾上了才算全选；一页都不能勾时返回 false。 */
    fun allSelected(locked: BooleanArray, checked: BooleanArray): Boolean {
        val selectable = selectableCount(locked)
        return selectable > 0 && selectedCount(locked, checked) == selectable
    }

    /** 「全选 / 全不选」：把可勾的页统一置为 [select]，锁住的页保持原样。 */
    fun applySelectAll(locked: BooleanArray, checked: BooleanArray, select: Boolean) {
        val size = minOf(locked.size, checked.size)
        for (index in 0 until size) if (!locked[index]) checked[index] = select
    }

    /** 点一下某一页；锁住的页点了没反应。返回这一页现在是否勾上。 */
    fun toggle(locked: BooleanArray, checked: BooleanArray, index: Int): Boolean {
        if (index !in checked.indices) return false
        if (index !in locked.indices || locked[index]) return checked[index]
        checked[index] = !checked[index]
        return checked[index]
    }

    /** 勾上的页下标，按列表顺序——入队时就按这个顺序拼任务。 */
    fun selectedIndices(locked: BooleanArray, checked: BooleanArray): List<Int> {
        val size = minOf(locked.size, checked.size)
        val result = ArrayList<Int>(size)
        for (index in 0 until size) if (!locked[index] && checked[index]) result.add(index)
        return result
    }
}