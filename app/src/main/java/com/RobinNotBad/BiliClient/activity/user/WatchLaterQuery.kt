package com.RobinNotBad.BiliClient.activity.user

import com.RobinNotBad.BiliClient.model.VideoCard

/** 对稍后再看的本地列表做筛选和稳定排序，保留服务端原始顺序供还原。 */
internal data class WatchLaterQuery(
    val keyword: String = "",
    val duration: Int = 0,
    val sort: Int = 0
) {
    fun apply(cards: List<VideoCard>): List<VideoCard> {
        val term = keyword.trim()
        val matches = cards.filter { card ->
            val inRange = when (duration) {
                1 -> card.duration in 1L..300L
                2 -> card.duration in 301L..1200L
                3 -> card.duration > 1200L
                else -> true
            }
            inRange && (term.isEmpty() || card.title.orEmpty().contains(term, ignoreCase = true) ||
                card.upName.orEmpty().contains(term, ignoreCase = true))
        }
        return when (sort) {
            // 两种方向都把未知时长放在最后，未知项之间保持原序。
            1 -> matches.sortedWith(compareBy<VideoCard> { it.duration <= 0 }.thenBy { it.duration.coerceAtLeast(0) })
            2 -> matches.sortedByDescending { it.duration.coerceAtLeast(0) }
            3 -> matches.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title.orEmpty() })
            else -> matches
        }
    }
}
