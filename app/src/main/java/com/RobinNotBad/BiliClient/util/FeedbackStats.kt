package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.TerminalApi
import com.RobinNotBad.BiliClient.model.FeedbackItem

/**
 * 「我的反馈」的统计口径（26.12.05 新增）。
 *
 * <p>抽成纯函数（无 Context、无网络、无 Android 依赖）是为了能在 JVM 单测里跑：
 * 统计错了用户一眼就能看出来，但统计规则本身不该靠上机点页面才能验。
 *
 * <h3>口径</h3>
 * - `total`：反馈条数（不考虑状态）。
 * - `resolved`：**只算 [FeedbackState.CLOSED]（已结束）**。用户裁定过「已解决」= 已结束，
 *   「待回复 / 已回复」都不算 —— 已回复可能还在等用户补信息，不是解决了。
 * - `byCategory`：已知分类按 bug → suggestion → content → performance → other 的固定顺序排，
 *   未知分类（服务端将来新增的）按条数降序补在后面，不丢。
 */
object FeedbackStats {

    /** 某一分类下的反馈条数。`category` 是 wire 值，显示名由界面层映射。 */
    data class CategoryCount(val category: String, val count: Int)

    /** 统计结果。`unresolved` 由 total - resolved 现算，不单独存，免得三个数字自相矛盾。 */
    data class Summary(
        val total: Int,
        val resolved: Int,
        val byCategory: List<CategoryCount>
    ) {
        val unresolved: Int get() = total - resolved
    }

    /** 已知分类的固定展示顺序（与列表页的分类文案顺序一致）。 */
    private val KNOWN_ORDER = listOf(
        TerminalApi.CATEGORY_BUG,
        TerminalApi.CATEGORY_SUGGESTION,
        TerminalApi.CATEGORY_CONTENT,
        TerminalApi.CATEGORY_PERFORMANCE,
        TerminalApi.CATEGORY_OTHER
    )

    /**
     * 把一次拉到的列表汇总成三个数字 + 分类分布。
     *
     * @param items 列表可以为 null / 空，返回全 0 的 [Summary]（调用方据此显示空态）
     */
    @JvmStatic
    fun summarize(items: List<FeedbackItem?>?): Summary {
        if (items.isNullOrEmpty()) return Summary(0, 0, emptyList())

        var total = 0
        var resolved = 0
        val counts = LinkedHashMap<String, Int>()
        for (item in items) {
            if (item == null) continue
            total++
            // 状态可能是空串（老服务端不返回 state），交给 FeedbackState.resolve 兜底
            if (FeedbackState.resolve(item) == FeedbackState.CLOSED) resolved++
            val key = if (item.category.isNullOrBlank()) TerminalApi.CATEGORY_OTHER else item.category
            counts[key] = (counts[key] ?: 0) + 1
        }

        val ordered = ArrayList<CategoryCount>(counts.size)
        for (key in KNOWN_ORDER) {
            val count = counts[key] ?: continue
            ordered.add(CategoryCount(key, count))
        }
        // 未知分类：条数多的在前，同条数按名字排，保证结果稳定（单测可直接断言顺序）
        counts.entries
            .filter { it.key !in KNOWN_ORDER }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .forEach { ordered.add(CategoryCount(it.key, it.value)) }

        return Summary(total, resolved, ordered)
    }
}