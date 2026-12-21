package com.RobinNotBad.BiliClient.service.download

/** 合集的集不是番剧 ep，也不一定是投稿的第一 P。缺 cid 只在单 P 时才可无歧义补全。 */
internal object CollectionCachePolicy {
    data class Target(val aid: Long, val cid: Long, val title: String)
    enum class Outcome { ADDED, SKIPPED, FAILED }
    data class Summary(val added: Int, val skipped: Int, val failed: Int)

    fun pageIndex(cid: Long, pages: List<Long>): Int =
        if (cid > 0) pages.indexOf(cid) else if (pages.size == 1 && pages[0] > 0) 0 else -1

    /** 老入口只下了音轨时，仍应允许选择视频，不把 audio.m4a 算作已有画面。 */
    fun meetsRequest(media: String?, audioOnly: Boolean): Boolean =
        media != null && (audioOnly || media != DownloadPathSpec.FILE_AUDIO)

    /** 对同一实际分 P 去重（不能只用 aid，合集可包含同一投稿的不同 P）。 */
    fun submit(
        targets: List<Target>,
        enqueue: (Target) -> Outcome,
        onError: (Target, Exception) -> Unit
    ): Summary {
        val seen = HashSet<Pair<Long, Long>>()
        var added = 0
        var skipped = 0
        var failed = 0
        for (target in targets) {
            val outcome = when {
                target.aid <= 0L -> Outcome.FAILED
                !seen.add(target.aid to target.cid) -> Outcome.SKIPPED
                else -> try {
                    enqueue(target)
                } catch (e: Exception) {
                    onError(target, e)
                    Outcome.FAILED
                }
            }
            when (outcome) {
                Outcome.ADDED -> added++
                Outcome.SKIPPED -> skipped++
                Outcome.FAILED -> failed++
            }
        }
        return Summary(added, skipped, failed)
    }
}
