package com.RobinNotBad.BiliClient.player

/**
 * 「这条线路没给数据，下一条该试谁」的纯策略（反馈 #381）。
 *
 * 背景：有用户在同一个视频上连续 6 次拿到 -10000（SOURCE_REJECTED），日志里 host 从头到尾都是
 * 同一台 akamai 节点。旧的重试只是「重新取流」，而 playurl 按 IP/负载再分配时很可能还指回同一台，
 * 于是自动重试两次等于白试。其实同一次 playurl 响应里就给了备用线路（DASH 的 `backup_url`），
 * 换线不必再请求一次，应该排在重新取流前面。
 *
 * 这里只管「选哪条」，不碰播放器状态：入参是候选表与已试集合，出参是下标，便于单测。
 */
object PlayerLineFailoverPolicy {

    /** 换线前最多探测几条线路（探测是 advisory，不是判生死） */
    const val MAX_PROBE_COUNT = 2

    /** 单条线路探测的超时（毫秒）：只取 1 字节，正常几十毫秒就回来了 */
    const val PROBE_TIMEOUT_MS = 2500L

    /**
     * 取 URL 的 host（小写、去掉 userinfo 与端口）；解析不出来返回空串。
     *
     * 不用 java.net.URI：playurl 直链的 query 里带未转义字符时它会直接抛异常，
     * 于是「同一台机器」会被判成不同 host，死线路的记忆就失效了。这里只做够用的字符串切分。
     */
    @JvmStatic
    fun hostOf(url: String?): String {
        var rest = url?.trim().orEmpty()
        if (rest.isEmpty()) return ""
        val schemeEnd = rest.indexOf("://")
        if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3)
        var end = rest.length
        for (i in rest.indices) {
            val c = rest[i]
            if (c == '/' || c == '?' || c == '#') {
                end = i
                break
            }
        }
        rest = rest.substring(0, end)
        val at = rest.lastIndexOf('@')
        if (at >= 0) rest = rest.substring(at + 1)
        val colon = rest.lastIndexOf(':')
        if (colon >= 0) rest = rest.substring(0, colon)
        return rest.lowercase()
    }

    /** 两条地址是不是同一台机器（host 相同）。任一解析不出来时为 false。 */
    @JvmStatic
    fun isSameHost(a: String?, b: String?): Boolean {
        val left = hostOf(a)
        val right = hostOf(b)
        return left.isNotEmpty() && left == right
    }

    /**
     * 候选表里下一条值得试的线路，返回下标；没有可试的返回 -1。
     *
     * 顺序规则：跳过空地址与 [tried] 里试过的；在剩下的里面优先选 host 不在 [deadHosts] 里的，
     * 实在都在（或死 host 表为空）就退回候选顺序里的第一条。
     */
    @JvmStatic
    fun pickNext(
        candidates: List<String>?,
        tried: Collection<String>?,
        deadHosts: Collection<String>?
    ): Int {
        if (candidates.isNullOrEmpty()) return -1
        val triedSet = tried ?: emptyList()
        val dead = deadHosts ?: emptyList()
        var firstUntried = -1
        for (i in candidates.indices) {
            val url = candidates[i]
            if (url.isBlank() || triedSet.contains(url)) continue
            if (firstUntried < 0) firstUntried = i
            if (!dead.contains(hostOf(url))) return i
        }
        return firstUntried
    }

    /**
     * 重新取流之后从哪条起播：跳过已确认不给数据的 host，返回下标；全部命中死 host 时退回 0
     * （宁可试一次，也不能因为记忆太强而直接报「没线路」）。候选为空返回 -1。
     */
    @JvmStatic
    fun pickAfterRefetch(candidates: List<String>?, deadHosts: Collection<String>?): Int {
        if (candidates.isNullOrEmpty()) return -1
        val dead = deadHosts ?: emptyList()
        for (i in candidates.indices) {
            val url = candidates[i]
            if (url.isBlank()) continue
            if (!dead.contains(hostOf(url))) return i
        }
        return 0
    }

    /**
     * 这一次重试该「换线」还是「重新取流」。
     *
     * 口径（反馈 #381 定的两步梯子）：第 1 次重试换线（前提是还有没试过的候选），第 2 次重试
     * 重新取流。候选用尽时提前进入重新取流，不再空转一次换线。
     */
    @JvmStatic
    fun shouldSwitchLine(
        attempt: Int,
        candidates: List<String>?,
        tried: Collection<String>?,
        deadHosts: Collection<String>?
    ): Boolean = attempt <= 1 && pickNext(candidates, tried, deadHosts) >= 0
}