package com.RobinNotBad.BiliClient.util

/**
 * 缓存卡片副标题（`text_extra`）的两条拼装口径，抽成纯函数好单测。
 *
 * 控制台反馈 #357：缓存卡片上「[上次看到] 第3P · 12:34 / 45:10」与体积、画质挨成一串，
 * 时间与体积之间连个分隔都没有，直接黏成 `…12:34 / 45:10125.3MB`。这里定两件事：
 *
 * 1. 「上次看到」标记与后面的信息之间补一个 [SEPARATOR]（标记为空时不补，免得行首多一个点）；
 * 2. 封面右下角的时长角标已经写着总时长时，标记里不再重复一遍 `/ 总时长`。
 *
 * 第 2 条有个坑：角标给的是**整条缓存**的时长（单文件就是这一页，多 P 是各页之和，
 * 见 `LocalVideo.totalDurationSeconds()`），而标记里的 `resumeDurationMs` 是**当前这一页**的时长。
 * 多 P 时两者不是同一个数，都该留着——所以只在显示出来相等时才去重，见 [durationRepeatsBadge]。
 *
 * 纯函数，无 Android 依赖，单测见 `CacheSubtitleTest`。
 */
object CacheSubtitle {

    /** 与「共NP」、外部来源标签同一套分隔符。 */
    const val SEPARATOR = " · "

    /** 标记后面该补的分隔符：标记为空时返回空串，避免副标题以「·」开头。 */
    @JvmStatic
    fun separatorAfter(resumeTag: String): String = if (resumeTag.isEmpty()) "" else SEPARATOR

    /**
     * 标记里的「/ 总时长」是不是与封面角标重复了。
     *
     * @param badgeSeconds 角标上显示的秒数；<= 0 表示角标没显示（开关关掉，或合集时长没探全）。
     * @param resumeDurationMs 标记里这一页的时长（毫秒）；<= 0 表示没记下来。
     *
     * 两边都按整秒比较：角标与标记最终都是 `DurationText.format(秒)`，秒以下的部分本来就看不见，
     * 显示成同一个数字时就算重复。
     */
    @JvmStatic
    fun durationRepeatsBadge(badgeSeconds: Long, resumeDurationMs: Long): Boolean {
        if (badgeSeconds <= 0L || resumeDurationMs <= 0L) return false
        return badgeSeconds == resumeDurationMs / 1000L
    }
}
