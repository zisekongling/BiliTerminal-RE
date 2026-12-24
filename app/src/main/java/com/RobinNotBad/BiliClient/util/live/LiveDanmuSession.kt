package com.RobinNotBad.BiliClient.util.live

/** 仅由主线程拥有。房间、取凭据中的回调、活动连接及其重试共享同一代。 */
internal class LiveDanmuSession {
    data class Retry(val token: Long, val delayMs: Long)
    private var room = 0L
    private var token = 0L
    private var retries = 0

    fun start(id: Long): Long? {
        if (id <= 0 || room == id) return null
        room = id
        retries = 0
        return ++token
    }
    fun current(value: Long) = room > 0 && value == token
    fun failed(value: Long): Retry? {
        if (!current(value)) return null
        ++token // 即使预算耗尽，也不能再接受这条已关闭的连接。
        if (retries >= 4) return null
        return Retry(token, 1500L shl retries++)
    }
    fun stop() { room = 0; ++token; retries = 0 }
}
