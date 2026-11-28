package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoCard

/**
 * 「上一批推荐」存档的边界规则（纯逻辑，便于 JVM 单测）。
 *
 * 26.11.28（控制台反馈 #311「推荐页一进来就自动刷新，希望可以关掉」）：用户不要开关，
 * 要的是「回到上一批」。存档本身由 [com.RobinNotBad.BiliClient.util.recommend.RecommendBatchStore]
 * 负责落盘，这里只放两条能独立测的判据。
 */
object RecommendBatchPolicy {

    /**
     * 存档条数上限。
     *
     * 推荐流是无底流，用户滑很久之后列表可能有几百条；整份序列化进文件会越来越慢，
     * 而「回到上一批」真正要的是「刚才那一屏的开始」，留 200 条足够翻很久。
     */
    const val MAX_CARDS: Int = 200

    /**
     * 这一批值不值得存成「上一批」。
     *
     * 空列表一律不存：启动后第一次刷新、或者上一次刷新失败留下空列表时，
     * 存下来只会把之前那份好存档覆盖成空文件，用户就再也回不去了。
     */
    @JvmStatic
    fun shouldRemember(cardCount: Int): Boolean = cardCount > 0

    /** 按 [MAX_CARDS] 截断；没超限时原样返回（不复制）。 */
    @JvmStatic
    fun fit(cards: List<VideoCard>): List<VideoCard> =
        if (cards.size <= MAX_CARDS) cards else ArrayList(cards.subList(0, MAX_CARDS))
}
