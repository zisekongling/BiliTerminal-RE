package com.RobinNotBad.BiliClient.activity.reply

/** Bounded lookup in a known comment thread. The caller supplies identity checks, network and deadline. */
internal object SharedReplyLookup {
    const val MAX_PAGES = 6
    data class Result(val status: Int, val lastPage: Int)

    fun <T> locate(
        initialStatus: Int,
        output: MutableList<T>,
        preview: List<T>,
        matches: (T) -> Boolean,
        canContinue: () -> Boolean,
        seek: () -> T?,
        loadPage: (Int, MutableList<T>) -> Int
    ): Result {
        var status = initialStatus
        var lastPage = 1
        if (output.any(matches)) return Result(status, lastPage)
        val cached = preview.firstOrNull(matches)
        if (cached != null) {
            output.add(cached)
            return Result(status, lastPage)
        }
        if (canContinue()) {
            val found = seek()
            if (found != null && matches(found)) {
                output.add(found)
                return Result(status, lastPage)
            }
        }
        // Existing ReplyApi paging contract: 0 = more, 1 = end, -1 = error.
        while (status == 0 && lastPage < MAX_PAGES && canContinue()) {
            val more = ArrayList<T>()
            val next = loadPage(lastPage + 1, more)
            if (next == -1) break
            lastPage++
            status = next
            output.addAll(more)
            if (more.any(matches)) break
        }
        return Result(status, lastPage)
    }

    fun adapterPosition(listIndex: Int): Int? = when {
        listIndex < 0 -> null
        listIndex == 0 -> 0
        else -> listIndex + 1 // write-comment header at adapter position 1
    }
}
