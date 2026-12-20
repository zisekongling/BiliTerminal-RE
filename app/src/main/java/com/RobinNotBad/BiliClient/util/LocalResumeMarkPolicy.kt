package com.RobinNotBad.BiliClient.util

/**
 * 「上次看到」标记的选取口径（纯函数，不碰文件、不碰 Context，便于 JVM 单测）。
 *
 * 缓存列表、合集页等多处要显示同一句话，
 * 差别只在「这条有几个页」：单页条目只有一个候选，多 P 合集要给出一页来标。
 * 判定本身**不在这里重写**，一律走 [LocalVideoProgress]（5 秒内不记、距结尾 5 秒算看完），
 * 免得列表说「上次看到 12:34」、点进去却从头播。
 */
object LocalResumeMarkPolicy {

    /**
     * 一条候选：第几页（0 起）+ 归一化后的位置 + 当时的总时长（毫秒）。
     *
     * @param pageIndex 单文件条目恒为 0；多 P 合集是真下标（显示成「第 N P」要 +1）
     */
    data class Candidate(val pageIndex: Int, val positionMs: Long, val durationMs: Long)

    /**
     * 单页条目：位置不足 5 秒或已经看完时返回 null（这一页不该出现标记）。
     */
    fun ofSingle(positionMs: Long, durationMs: Long): Candidate? = ofPage(0, positionMs, durationMs)

    /** 扫盘、选集和索引增量更新都用同一份可续播边界。 */
    fun ofPage(pageIndex: Int, positionMs: Long, durationMs: Long): Candidate? {
        val target = LocalVideoProgress.resumeTargetMs(positionMs, durationMs)
        return if (target <= 0L || pageIndex < 0) null
        else Candidate(pageIndex, target, durationMs.coerceAtLeast(0L))
    }

    /**
     * 多页条目里挑一页来标：**位置最靠后的那页**（用户最可能就是在追它），
     * 位置相同取页码小的，保证同一个盘面每次算出来都一样。
     */
    fun pick(candidates: List<Candidate>): Candidate? =
        candidates.asSequence().filter { it.positionMs > 0L }
            .minWithOrNull(compareByDescending<Candidate> { it.positionMs }.thenBy { it.pageIndex })

    /**
     * [pick] 的下标版：挑不出可标的页时给 -1。
     *
     * 缓存合集的选集页（反馈 #309）只需要「标哪一行、滚到哪」，两个数同源就必须同一次算出来；
     * 页面拿 null 和拿 -1 写两套判空容易漏一条。
     */
    fun pickIndex(candidates: List<Candidate>): Int = pick(candidates)?.pageIndex ?: -1
}
