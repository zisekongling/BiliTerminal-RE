package com.RobinNotBad.BiliClient.adapter.favorite

import com.RobinNotBad.BiliClient.model.Stats

/** 收藏夹选择页一次会话的已确认状态。主线程独占，发请求时不提前改变选择或数字。 */
internal class FavoritePickerState(
    private val chosen: MutableList<Boolean>,
    private val counts: MutableList<Int>,
    restored: FavoritePickerOutcome? = null,
) {
    private val initiallyFavorite = restored?.initiallyFavorite ?: chosen.any { it }
    var outcome: FavoritePickerOutcome? = restored
        private set

    data class Operation(val position: Int, val add: Boolean)

    var pending: Operation? = null
        private set

    fun begin(position: Int): Operation? {
        if (pending != null || position !in chosen.indices || position !in counts.indices) return null
        return Operation(position, !chosen[position]).also { pending = it }
    }

    /** 只认本次请求，只有服务端成功才提交当前夹的状态和计数。 */
    fun complete(operation: Operation, success: Boolean): Boolean {
        if (pending !== operation) return false
        if (success) {
            chosen[operation.position] = operation.add
            counts[operation.position] = FavoritePickerOutcome.adjustCount(counts[operation.position], operation.add)
            outcome = FavoritePickerOutcome(initiallyFavorite, chosen.any { it })
        }
        pending = null
        return true
    }
}

/** 返回详情页的是整个收藏会话初/末的成员关系，不是最后一次对单个文件夹的操作。 */
internal data class FavoritePickerOutcome(val initiallyFavorite: Boolean, val favorite: Boolean) {
    fun applyTo(stats: Stats) {
        // 与三连的口径一致：只在首次收藏/彻底取消时改变稿件计数一次。
        // 若缓存已更新到最终态，或原缓存与初始查询不符，避免重复/臆造计数。
        if (initiallyFavorite != favorite && stats.favoured == initiallyFavorite) {
            stats.favorite = adjustCount(stats.favorite, favorite)
        }
        stats.favoured = favorite
    }

    companion object {
        fun adjustCount(count: Int, add: Boolean): Int =
            (count.coerceAtLeast(0).toLong() + if (add) 1L else -1L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }
}
