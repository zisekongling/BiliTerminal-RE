package com.RobinNotBad.BiliClient.player

/** 首窗成功但无弹幕是正常的；只有所有分段取数失败才允许调用方使用兼容链路。 */
internal enum class FirstWindowResult { READY, EMPTY, FAILED, STALE, SUPPRESSED }

internal object DanmakuFirstWindow {
    /** 各段取完前不触碰当前代的缓存记账或渲染器；切 P/释放能安全丢弃整批结果。 */
    fun <T : Any> load(
        wanted: IntRange,
        stopped: () -> FirstWindowResult?,
        fetch: (Int) -> T?,
        hasEntries: (T) -> Boolean,
        publish: (List<Int>, List<T>) -> FirstWindowResult?
    ): FirstWindowResult {
        val loaded = ArrayList<Int>()
        val data = ArrayList<T>()
        for (index in wanted) {
            stopped()?.let { return it }
            val reply = fetch(index) ?: continue
            loaded.add(index)
            if (hasEntries(reply)) data.add(reply)
        }
        stopped()?.let { return it }
        if (loaded.isEmpty()) return FirstWindowResult.FAILED
        publish(loaded, data)?.let { return it }
        return if (data.isEmpty()) FirstWindowResult.EMPTY else FirstWindowResult.READY
    }
}
