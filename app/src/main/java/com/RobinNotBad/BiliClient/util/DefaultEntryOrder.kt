package com.RobinNotBad.BiliClient.util

/** 仅在当前分区内恢复登记顺序；未登记的自定义项稳定排在末尾，不丢失、不换区。 */
internal object DefaultEntryOrder {
    fun restore(items: MutableList<String>, defaultOrder: List<String>) {
        val rank = defaultOrder.withIndex().associate { (index, key) -> key to index }
        // 稳定排序保证没有默认位置的捷径彼此间不换位。
        items.sortBy { rank[it] ?: Int.MAX_VALUE }
    }
}
