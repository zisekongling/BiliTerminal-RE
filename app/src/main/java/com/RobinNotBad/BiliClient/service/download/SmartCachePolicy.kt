package com.RobinNotBad.BiliClient.service.download

internal object SmartCachePolicy {
    fun authors(raw: String) = raw.split(',', '，', ' ', '\n').mapNotNull {
        it.trim().toLongOrNull()?.takeIf { id -> id > 0 }
    }.distinct()

    /** 每轮限制请求数，超过一轮的名单从上次停下的位置继续。 */
    fun batch(ids: List<Long>, offset: Int): List<Long> =
        List(minOf(ids.size, 5)) { ids[(offset.coerceAtLeast(0) % ids.size + it) % ids.size] }

    fun toggleAuthor(raw: String, mid: Long): String {
        val ids = authors(raw).toMutableList()
        if (mid > 0 && !ids.remove(mid)) ids.add(mid)
        return ids.joinToString(",")
    }

    fun allowed(front: Boolean, plugged: Boolean, wifi: Boolean, mobile: Boolean,
                unpluggedAllowed: Boolean, mobileAllowed: Boolean) =
        front && (plugged || unpluggedAllowed) && (wifi || mobile && mobileAllowed)

    /** 只有能腾够空间时才回收，避免大文件无法下载却清空旧缓存。 */
    fun victims(needed: Long, oldestFirst: List<Long>): Int {
        if (needed <= 0) return 0
        var remaining = needed
        for ((index, bytes) in oldestFirst.withIndex()) {
            remaining -= bytes
            if (remaining <= 0) return index + 1
        }
        return 0
    }

    /** 自动缓存条数是否已达上限（[maxCount] <= 0 表示不限）。 */
    fun countReached(maxCount: Int, autoCount: Int): Boolean = maxCount > 0 && autoCount >= maxCount

    /**
     * 同时满足字节缺口与数量上限时，需要从最早旧缓存里删掉多少条。
     *
     * @param neededBytes 需要腾出的字节数，<= 0 表示容量已够
     * @param count      还需按数量上限额外腾出的条数，<= 0 表示数量已够
     * @return 需删除条数；字节缺口连全部旧缓存都补不上时返回 0（不能回收）
     */
    fun victimsFor(neededBytes: Long, count: Int, oldestFirst: List<Long>): Int {
        val bytes = victims(neededBytes, oldestFirst)
        if (neededBytes > 0 && bytes == 0) return 0
        return maxOf(bytes, count.coerceAtLeast(0))
    }

    fun fits(limitMb: Int, used: Long, size: Long) =
        limitMb > 0 && used >= 0 && size > 0 && size <= limitMb * 1048576L - used

    fun canResume(nowMs: Long, retryAtMs: Long, limitMb: Int, used: Long, requiredBytes: Long) =
        nowMs >= retryAtMs && fits(limitMb, used, requiredBytes.coerceAtLeast(1L))

    /**
     * 这条任务是否仍是智能缓存认领的自动任务。
     *
     * 任务 id、aid 与认领账号三者都要匹配：SQLite 会复用被删行的 rowid，
     * 只比 id 会把手动缓存误判成自动任务。
     */
    fun isAutomaticTask(taskId: Long, aid: Long, claimedId: Long, claimedAid: Long,
                        owner: Long, currentUser: Long): Boolean =
        taskId > 0 && taskId == claimedId && aid == claimedAid &&
            owner > 0 && owner == currentUser
}
