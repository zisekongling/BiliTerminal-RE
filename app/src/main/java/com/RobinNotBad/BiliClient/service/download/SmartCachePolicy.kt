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

    fun fits(limitMb: Int, used: Long, size: Long) =
        limitMb > 0 && used >= 0 && size > 0 && size <= limitMb * 1048576L - used

    fun canResume(nowMs: Long, retryAtMs: Long, limitMb: Int, used: Long, requiredBytes: Long) =
        nowMs >= retryAtMs && fits(limitMb, used, requiredBytes.coerceAtLeast(1L))

    fun recent(created: Long, now: Long) = created in (now - 604800L)..now
}
