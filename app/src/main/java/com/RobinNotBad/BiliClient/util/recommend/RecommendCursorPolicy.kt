package com.RobinNotBad.BiliClient.util.recommend

/**
 * APP 推荐流游标的纯判定：回调返回了字符串，不代表它一定是可前进的下一游标。
 */
object RecommendCursorPolicy {

    /**
     * @param requested 本批请求使用的游标
     * @param returned  回调返回（或私有实现兜底）的候选游标
     * @return 可以推进到的新游标；空、起始位、原地返回都视为没有推进
     */
    @JvmStatic
    fun advanceCandidate(requested: String, returned: String?, startCursor: String): String? {
        if (returned.isNullOrBlank()) return null
        if (returned == startCursor || returned == requested) return null
        return returned
    }
}
