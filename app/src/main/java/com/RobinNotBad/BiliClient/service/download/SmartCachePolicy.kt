package com.RobinNotBad.BiliClient.service.download

internal object SmartCachePolicy {
    fun authors(raw: String) = raw.split(',', '，', ' ', '\n').mapNotNull {
        it.trim().toLongOrNull()?.takeIf { id -> id > 0 }
    }.distinct()

    /** 每轮限制请求数，超过一轮的名单从上次停下的位置继续。 */
    fun batch(ids: List<Long>, offset: Int): List<Long> =
        List(minOf(ids.size, 5)) { ids[(offset.coerceAtLeast(0) % ids.size + it) % ids.size] }

    /**
     * 一个来源的轮转顺序：从 [cursor] 开始绕列表一圈（下标）。
     *
     * <p>列表每次扫描都会重算，游标只记位置、不记数组本身，所以候选增减时取模仍落在合法范围。
     */
    fun rotation(size: Int, cursor: Int): List<Int> {
        if (size <= 0) return emptyList()
        val start = ((cursor % size) + size) % size
        return List(size) { (start + it) % size }
    }

    /**
     * 一轮最多尝试 [limit] 条候选：先按 UP 主来源的游标轮转，名额有剩再轮到稍后再看。
     *
     * <p>两个来源各自从自己的游标开始，避免稍后再看名单很长时把 UP 主的投稿永久挤在尝试预算之外。
     * 返回 `来源(0=UP, 1=稍后再看) to 该来源列表下标`。
     */
    fun plan(upSize: Int, upCursor: Int, laterSize: Int, laterCursor: Int, limit: Int): List<Pair<Int, Int>> {
        if (limit <= 0) return emptyList()
        val out = ArrayList<Pair<Int, Int>>(minOf(limit, upSize + laterSize))
        for (index in rotation(upSize, upCursor)) {
            if (out.size >= limit) return out
            out.add(0 to index)
        }
        for (index in rotation(laterSize, laterCursor)) {
            if (out.size >= limit) return out
            out.add(1 to index)
        }
        return out
    }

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

    fun fits(limitMb: Int, used: Long, size: Long) =
        limitMb > 0 && used >= 0 && size > 0 && size <= limitMb * 1048576L - used

    fun canResume(nowMs: Long, retryAtMs: Long, limitMb: Int, used: Long, requiredBytes: Long) =
        nowMs >= retryAtMs && fits(limitMb, used, requiredBytes.coerceAtLeast(1L))

    /**
     * 当前下载任务是否就是智能缓存认领的自动任务。
     *
     * <p>必须任务 id、aid 与账号三者都对上：任务完成后行会被删除，SQLite 可能把同一个 id
     * 复用给之后手动添加的下载，单看 id 会把手动缓存误判成自动任务而吞掉成功提示。
     */
    fun isAutomaticTask(taskId: Long, taskAid: Long, claimedId: Long, claimedAid: Long,
                        claimedOwner: Long, currentOwner: Long): Boolean =
        taskId > 0 && taskId == claimedId && taskAid == claimedAid && claimedOwner == currentOwner

    fun recent(created: Long, now: Long) = created in (now - 604800L)..now
}
