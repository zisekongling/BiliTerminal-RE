package com.RobinNotBad.BiliClient.util.shortvideo

/**
 * 单槽短时缓存：只保留最近一条预热结果，按 key 命中、带 TTL。
 *
 * 纯逻辑（时钟可注入），便于 JVM 单测；线程安全，后台预热与主线程取用共用。
 */
internal class WarmSlot<T>(
    private val ttlMs: Long = 60_000L,
    private val nowMs: () -> Long
) {
    private var key: String? = null
    private var value: T? = null
    private var storedAt: Long = 0L

    @Synchronized
    fun put(key: String, value: T) {
        this.key = key
        this.value = value
        storedAt = nowMs()
    }

    /** key 一致且未过期时取走（一次性消费）；否则清掉该槽并返回 null。 */
    @Synchronized
    fun take(key: String): T? {
        if (this.key != key) return null
        val v = if (isFresh()) value else null
        clearLocked()
        return v
    }

    /** 只查询不消费：避免对同一条重复预热。 */
    @Synchronized
    fun hasFresh(key: String): Boolean = this.key == key && isFresh()

    @Synchronized
    fun clear() = clearLocked()

    private fun isFresh(): Boolean {
        val age = nowMs() - storedAt
        return age in 0 until ttlMs
    }

    private fun clearLocked() {
        key = null
        value = null
        storedAt = 0L
    }
}
