package com.RobinNotBad.BiliClient.activity

/** 菜单主线程登记和收尾，后台只负责读目录。菜单重建不使同一条会话的在途扫描失效。 */
internal class LocalResumePrefetch<T : Any> {
    private val inFlight = mutableSetOf<T>()

    fun begin(session: T): Boolean = inFlight.add(session)

    /** 无论结果是否还需要，都要解除在途标记，允许以后重新检查。 */
    fun complete(session: T, wantedSession: T?): Boolean =
        inFlight.remove(session) && session == wantedSession
}
