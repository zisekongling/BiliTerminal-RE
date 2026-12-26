package com.RobinNotBad.BiliClient.activity.player

/** 模式代次和加载归属分离；取消旧请求不会占用恢复后的加载名额。 */
internal class ListenVideoDanmakuWork {
    private var generation = 0L
    private var current: Ticket? = null
    private var suspended = false

    internal class Ticket(val generation: Long, val owner: Any)

    @Synchronized fun setSuspended(value: Boolean) {
        if (suspended == value) return
        suspended = value
        generation++
        current = null
    }

    @Synchronized fun claim(owner: Any): Ticket? {
        if (suspended || current?.owner === owner) return null
        return Ticket(generation, owner).also { current = it }
    }

    @Synchronized fun owns(ticket: Ticket): Boolean =
        !suspended && current === ticket && generation == ticket.generation

    @Synchronized fun <T> whileOwned(ticket: Ticket, block: () -> T): T? =
        if (owns(ticket)) block() else null

    @Synchronized fun finish(ticket: Ticket) {
        if (current === ticket) current = null
    }
}
