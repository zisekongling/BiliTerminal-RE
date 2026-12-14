package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.VideoCard
import java.util.Calendar

/**
 * 按年份筛选客户端列表的纯函数集合（空间投稿按 `created`、历史记录按 `viewAt`）。
 *
 * <p>两个接口都没有服务端年份参数，只能在已加载列表上做本地过滤与「续翻直到越过目标年份」。
 * 把时间换算与边界判据抽成纯函数，避免 Activity/Fragment 各自算一遍且方便 JVM 单测覆盖跨年边界。
 */
object YearFilter {

    /** 表示「全部年份」（不过滤）。 */
    const val ALL_YEARS = 0

    /**
     * 把秒级 Unix 时间戳转成当地日历年份；`seconds <= 0`（字段缺失或非法）返回 0。
     */
    @JvmStatic
    fun yearOf(seconds: Long): Int {
        if (seconds <= 0L) return 0
        val cal = Calendar.getInstance()
        cal.timeInMillis = seconds * 1000L
        return cal.get(Calendar.YEAR)
    }

    /**
     * 从已加载卡片里提取出现过的有效年份，去重并按降序排列（不含 [ALL_YEARS]）。
     * 默认取 [VideoCard.created]；历史记录页传 `{ it.viewAt }`。
     */
    @JvmStatic
    @JvmOverloads
    fun yearsOf(
        cards: List<VideoCard>,
        timestampOf: (VideoCard) -> Long = { it.created }
    ): List<Int> {
        if (cards.isEmpty()) return emptyList()
        val years = HashSet<Int>()
        for (card in cards) {
            val y = yearOf(timestampOf(card))
            if (y > 0) years.add(y)
        }
        return years.sortedDescending()
    }

    /**
     * 判断某条记录的时间戳是否命中目标年份；`targetYear <= 0`（全部年份）恒为 `true`。
     */
    @JvmStatic
    fun matchesYear(seconds: Long, targetYear: Int): Boolean {
        if (targetYear <= ALL_YEARS) return true
        return yearOf(seconds) == targetYear
    }

    /**
     * 续翻停止判据：当列表按时间降序排列时，若最后一条的有效年份已经严格小于 [targetYear]，
     * 说明后续更早的页不可能再出现目标年份的记录。缺失时间戳（`yearOf <= 0`）不触发提前停止。
     */
    @JvmStatic
    fun beyondYear(seconds: Long, targetYear: Int): Boolean {
        if (targetYear <= ALL_YEARS) return false
        val y = yearOf(seconds)
        return y in 1 until targetYear
    }
}
