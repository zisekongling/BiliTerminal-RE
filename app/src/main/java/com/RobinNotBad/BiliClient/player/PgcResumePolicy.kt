package com.RobinNotBad.BiliClient.player

import org.json.JSONArray
import org.json.JSONObject

/**
 * 番剧「本集续播位置」的纯判定逻辑（无 Android / 网络依赖，可直接 JVM 单测）。
 *
 * ## 为什么需要它
 *
 * 番剧续播长期不准，根因是**我们只拿到季级数据**：`pgc/player/web/playurl` 的 v1 响应里
 * 根本没有「这一集看到哪」的字段，只能退而求其次去 `x/player/wbi/v2` 读季级的
 * `last_play_time`——而服务端**每季只维护一条「最近观看」记录**，于是「上次看第 3 集」
 * 会被套到「这次要看的第 5 集」上。
 *
 * v2 取流（`pgc/player/web/v2/playurl`）的 `result.play_view_business_info.user_status.watch_progress`
 * 里带 `current_watch_progress`——那是**这一集自己的**观看位置（毫秒），才是该用的数据。
 *
 * ## 判据口径（改动前请先读，都有实测依据）
 *
 * - `current_watch_progress` 恒为**毫秒**；`last_time` 与 `last_ep_id` 严格配对，
 *   只有 `last_ep_id == 本集 epid` 时才能把 `last_time` 当本集位置；
 * - **绝不做「毫秒/秒」单位猜测**：实测这两个字段本来就是同一个毫秒值，猜错会让每次续播都变 0；
 *   于是 [normalize] 只认毫秒，越界就丢弃（不做「值像是秒、乘 1000 再试一次」那种推断——
 *   见该函数的说明，那个条件在数学上不可达）；
 * - 位置超过总时长只可能是脏数据，宁可从头播；
 * - 「服务端确认本集没有记录」（[serverConfirmsNoRecord]）才允许跳过观看记录扫描——
 *   不能把「返回了 watch_progress 对象」本身当成「本集已有记录」的证据：多集共享 aid 的番剧
 *   切集后 `current` 会被清零。
 *
 * ## 与本地记录的关系
 *
 * 服务端为准，**服务端读不到（未登录 / 风控 / 接口不返回）时才用本地按集记录兜底**，
 * 见 [resolve]：服务端本集 > 本地 epid 记录 > 调用方传入值；本地记着「已看完」时从头播。
 * 本地记录的写入仍在 [BangumiProgressStore]（播放器退出 / 播完时），本类不碰存档。
 */
object PgcResumePolicy {

    /** 没有任何时长参照时的兜底上限（24 小时），防止异常值经 int 截断后变成离谱跳转。 */
    const val MAX_PROGRESS_MS = 24L * 60 * 60 * 1000L

    /** v2 响应里「这一集的观看进度」三元组，单位都是毫秒 / epid。 */
    data class WatchProgress(
        val currentMs: Long,
        val lastEpid: Long,
        val lastTimeMs: Long,
    )

    /**
     * 本集续播位置的选取结果。
     *
     * @param ms 选中的位置（0 = 前两层都没命中，交给调用方继续兜底）
     * @param source 命中来源文案（只用于日志）
     * @param overDurationDiscarded `current_watch_progress` 因超过总时长被丢弃（调用方据此打日志）
     */
    data class Choice(
        val ms: Long,
        val source: String?,
        val overDurationDiscarded: Boolean,
    )

    /**
     * 从番剧取流响应里取出 `watch_progress`。
     *
     * 优先走文档路径 `result.play_view_business_info.user_status.watch_progress`；
     * 该路径拿不到时**在整棵 JSON 里按 key 递归找**一次——v2 与 v1 的字段位置历史上变过，
     * 用一条兜底路径比写死一处更稳（找到的节点里仍然要求三个字段至少有一个非 0）。
     *
     * @return null 表示这个响应里没有可用的本集进度（v1 响应、未登录、非番剧）
     */
    @JvmStatic
    fun extractWatchProgress(body: JSONObject?): WatchProgress? {
        if (body == null) return null
        val main = body.optJSONObject("result")
            ?.optJSONObject("play_view_business_info")
            ?.optJSONObject("user_status")
            ?.optJSONObject("watch_progress")
        val node = main ?: (findByKey(body, "watch_progress", 0) as? JSONObject) ?: return null
        val current = numberAt(node, "current_watch_progress", 0)
        val lastEpid = numberAt(node, "last_ep_id", 0)
        val lastTime = numberAt(node, "last_time", 0)
        if (current <= 0 && lastEpid <= 0 && lastTime <= 0) return null
        return WatchProgress(current, lastEpid, lastTime)
    }

    /**
     * 响应里的 `episode_info.cid`（拿不到返回 0）。
     *
     * 用来校验「服务端给的 watch_progress 确实属于这次请求的 cid」——番剧切集时 aid 不变、
     * cid 变，配错就会把别的集的位置套过来。0 表示响应里没有这个字段（不参与校验）。
     */
    @JvmStatic
    fun episodeCid(body: JSONObject?): Long {
        if (body == null) return 0L
        val info = findByKey(body, "episode_info", 0) as? JSONObject ?: return 0L
        return numberAt(info, "cid", 0)
    }

    /**
     * 响应里的观看进度是否属于这次请求的这一集。
     *
     * 番剧切集时 aid 不变、cid 变，watch_progress 却是按账号记的；一旦上游回的进度属于
     * 旁边那一集，直接采用就会「点第 5 集却从第 3 集的位置开始播」。任一 side 为 0 表示拿不到
     * 该值（响应没带 / 调用方没有），此时不做校验，交给后面的时长越界判断兜底。
     *
     * @param responseCid 响应里 episode_info.cid（[episodeCid] 取得）
     * @param requestedCid 本次请求的 cid
     */
    @JvmStatic
    fun cidMatches(responseCid: Long, requestedCid: Long): Boolean =
        responseCid <= 0 || requestedCid <= 0 || responseCid == requestedCid

    /**
     * 第 1、2 层：从 `watch_progress` 里选本集续播位置。
     *
     * @param currentMs `current_watch_progress`（毫秒；0 / 负数视为无）
     * @param lastEpid 服务端记录的本季最近观看 epid（0 视为无）
     * @param lastTimeMs 与 [lastEpid] 配对的 `last_time`（毫秒）
     * @param episodeEpid 本次要播的集 epid（0 表示不是番剧 / 没有 epid）
     * @param durationMs 本集总时长（毫秒；0 表示未知，不做越界判断）
     */
    @JvmStatic
    fun select(
        currentMs: Long,
        lastEpid: Long,
        lastTimeMs: Long,
        episodeEpid: Long,
        durationMs: Long,
    ): Choice {
        var adopted = 0L
        var source: String? = null
        var overDuration = false

        // 1. 服务端按集保存的本集进度（PiliPlus 口径，毫秒）
        if (currentMs > 0) {
            adopted = currentMs
            source = "服务端按集进度"
            if (durationMs > 0 && adopted > durationMs) {
                // 位置不可能超过总时长：只可能是异常数据，宁可从头播
                adopted = 0L
                source = null
                overDuration = true
            }
        }

        // 2. 本集就是「本季最近观看」那一集、但集级字段为空：同响应的 last_time 就是本集位置
        if (adopted <= 0 && episodeEpid != 0L && lastEpid == episodeEpid && lastTimeMs > 0) {
            adopted = lastTimeMs
            source = "季级(同响应 last_time)"
        }

        return Choice(adopted, source, overDuration)
    }

    /**
     * 「服务端确认本集没有观看记录」：本集就是最近一集，但 `current_watch_progress` 为 0 / 缺失。
     *
     * 只有这种情况才允许跳过「观看记录列表」那次兜底扫描；否则会白打一次请求，
     * 或者在多集共享 aid 的番剧上把别的集的记录套过来。
     */
    @JvmStatic
    fun serverConfirmsNoRecord(currentMs: Long, lastEpid: Long, episodeEpid: Long): Boolean =
        currentMs <= 0 && episodeEpid != 0L && lastEpid == episodeEpid

    /**
     * 归一化一个进度值（毫秒）。
     *
     * 三个来源（服务端 / 本地 / 调用方）的单位统一按**毫秒**处理，不做单位猜测：
     * 越界（大于本集总时长）、超过 [MAX_PROGRESS_MS]、0 与负数一律丢弃为 0，
     * 宁可从头播，也不要把人甩到离谱位置。
     *
     * 曾写过一条「毫秒值越界时，若换算成秒落进时长内就按秒处理」的兜底，26.12.12 复核
     * 发现该条件**恒不成立**：要同时满足 `raw > durationMs` 与 `raw * 1000 <= durationMs`，
     * 等价于 `durationMs < raw <= durationMs / 1000`，对任何正的 durationMs 都是空集。
     * 那条分支从未触发过，留着只会让人误以为「秒值也能救回来」，故删除。
     *
     * @param durationMs 本集总时长（0 = 未知，只做 24 小时上限判断）
     */
    @JvmStatic
    fun normalize(raw: Long, durationMs: Long): Long {
        if (raw <= 0) return 0L
        if (durationMs > 0 && raw > durationMs) return 0L
        if (raw > MAX_PROGRESS_MS) return 0L
        return raw
    }

    /**
     * 最终续播位置：服务端为准，本地兜底。
     *
     * 优先级：服务端本集进度 > 本地 epid 记录 > 调用方传入值（历史列表带来的进度）。
     * 本地记着「本集已看完」([localCompleted]) 时返回 0——从头播，而不是从末尾续播。
     *
     * @param serverMs 服务端给出的本集 / 季级位置（毫秒，0 = 没拿到）
     * @param localMs 本地 epid 记录的位置（毫秒，已看完时传 0 并把 [localCompleted] 置真）
     * @param callerMs 调用方传入的已知进度（毫秒，0 = 没有）
     */
    @JvmStatic
    fun resolve(
        serverMs: Long,
        localMs: Long,
        localCompleted: Boolean,
        callerMs: Long,
        durationMs: Long,
    ): Long {
        val server = normalize(serverMs, durationMs)
        if (server > 0) return server
        if (localCompleted) return 0L
        val local = normalize(localMs, durationMs)
        if (local > 0) return local
        return normalize(callerMs, durationMs)
    }

    /** 在整棵 JSON 里按 key 找第一个对象/数组（深度上限 [MAX_DEPTH]，避免异常深的结构拖慢解析）。 */
    private const val MAX_DEPTH = 6

    private fun findByKey(node: Any?, key: String, depth: Int): Any? {
        if (node == null || depth > MAX_DEPTH) return null
        if (node is JSONObject) {
            if (node.has(key)) {
                val hit = node.opt(key)
                if (hit is JSONObject || hit is JSONArray) return hit
            }
            val names = node.names() ?: return null
            for (i in 0 until names.length()) {
                val child = node.opt(names.optString(i))
                val hit = findByKey(child, key, depth + 1)
                if (hit != null) return hit
            }
            return null
        }
        if (node is JSONArray) {
            for (i in 0 until node.length()) {
                val hit = findByKey(node.opt(i), key, depth + 1)
                if (hit != null) return hit
            }
        }
        return null
    }

    /** 在 [node] 及其子对象里找数值字段 [key]（同名嵌套结构在 watch_progress 里出现过）。 */
    private fun numberAt(node: JSONObject, key: String, depth: Int): Long {
        if (depth > 2) return 0L
        if (node.has(key)) {
            val v = node.opt(key)
            if (v is Number) return v.toLong()
            if (v is String) return v.toLongOrNull() ?: 0L
        }
        val names = node.names() ?: return 0L
        for (i in 0 until names.length()) {
            val child = node.optJSONObject(names.optString(i)) ?: continue
            val hit = numberAt(child, key, depth + 1)
            if (hit != 0L) return hit
        }
        return 0L
    }
}
