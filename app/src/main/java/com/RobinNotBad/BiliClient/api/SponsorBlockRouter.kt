package com.RobinNotBad.BiliClient.api

import org.json.JSONObject

/**
 * SponsorBlock 的**节点路由与健康状态**（纯逻辑，无 Android 依赖，可直接 JVM 单测）。
 *
 * 对应上游插件的 `ServerRouter`，只保留客户端真正需要的部分：
 *
 * - **优先用上次成功的节点**（[activeAddress]）：同一台打惯了，DNS/ TLS 都热着；
 * - **失败就退避**：按 [BACKOFF_MS] 指数拉长（15 分钟 → 1 小时 → 6 小时 → 24 小时，带 ±10% 抖动，
 *   免得所有客户端在同一秒一起回来把它再打挂一次）；
 * - **到期后先"探测"再恢复**：退避到期并不立刻恢复成首选，而是给一次试探机会，
 *   连续 [RECOVERY_SUCCESSES_TO_RESTORE] 次成功才把该节点恢复健康状态；
 * - **全挂时仍然轮转尝试**：不因为「所有节点都在退避」就干脆不发请求——
 *   手机断网十秒也会把所有节点标成失败，这时候"等 15 分钟"对用户就是「功能坏了」。
 *
 * 时间与随机数都从构造函数注入，单测里用假时钟验证退避曲线，不靠 sleep。
 */
class SponsorBlockRouter(
    private val now: () -> Long = { System.currentTimeMillis() },
    private val random: () -> Double = { Math.random() },
) {

    companion object {
        /** 失败退避档位（毫秒）：15 分钟 → 1 小时 → 6 小时 → 24 小时。 */
        val BACKOFF_MS = longArrayOf(15 * 60 * 1000L, 60 * 60 * 1000L, 6 * 60 * 60 * 1000L, 24 * 60 * 60 * 1000L)

        /** 恢复探测间隔：退避到期后每 5 分钟放一次试探请求。 */
        const val RECOVERY_PROBE_INTERVAL_MS = 5 * 60 * 1000L

        /** 连续多少次成功才算真正恢复。 */
        const val RECOVERY_SUCCESSES_TO_RESTORE = 2

        /** 单次查询最多试几台（含首选与恢复探测）。3 × 8s 以内，用户感知不到。 */
        const val DEFAULT_MAX_ATTEMPTS = 3
    }

    /** 单个节点的健康状态（跨进程用 [exportState] / [importState] 存取）。 */
    class NodeHealth(
        var openUntil: Long = 0L,
        var backoffLevel: Int = 0,
        var recoverySuccesses: Int = 0,
        var nextRecoveryProbeAt: Long = 0L,
        var lastFailureAt: Long = 0L,
    ) {
        /** 还在退避窗口里（不能当首选）。 */
        fun isOpen(at: Long): Boolean = openUntil > at
    }

    private val health = LinkedHashMap<String, NodeHealth>()

    /** 上次成功的节点；空串表示还没有偏好。 */
    var activeAddress: String = ""
        private set

    /** 上次在"全挂"状态下试过的节点，保证轮转时不会一直撞同一台。 */
    private var lastUnavailableProbe: String = ""

    /** 该节点当前是否健康（没进过退避，或退避已到期）。 */
    fun isHealthy(address: String, at: Long = now()): Boolean {
        val h = health[address] ?: return true
        return h.backoffLevel == 0 || !h.isOpen(at)
    }

    /** 该节点是否处于"退避中且还没到期"。 */
    fun isOpen(address: String, at: Long = now()): Boolean {
        val h = health[address] ?: return false
        return h.backoffLevel > 0 && h.isOpen(at)
    }

    fun healthOf(address: String): NodeHealth? = health[address]

    /**
     * 排一次请求要试的节点顺序（最多 [limit] 台）。
     *
     * 顺序：**首选（若健康）→ 到期的恢复探测 → 其余健康节点（按清单顺序）**；
     * 若**一台健康的都没有**，就从上次试过的那台之后开始轮转，保证总有机会把数据取回来。
     */
    fun candidates(addresses: List<String>, limit: Int = DEFAULT_MAX_ATTEMPTS): List<String> {
        if (addresses.isEmpty() || limit <= 0) return emptyList()
        val at = now()
        val ordered = LinkedHashSet<String>()

        val preferred = addresses.firstOrNull { it == activeAddress } ?: addresses.first()
        if (isHealthy(preferred, at)) ordered.add(preferred)

        // 恢复探测：退避已到期、但还没凑够成功次数的节点，优先给一次试探机会。
        // 这类节点此刻已经算「健康」（不然永远轮不到它），所以不能靠 isHealthy 判，得看它是否还在恢复期。
        addresses.firstOrNull { address ->
            address != preferred && isRecoveryProbeDue(address, at)
        }?.let { ordered.add(it) }

        for (address in addresses) {
            if (isHealthy(address, at)) ordered.add(address)
            if (ordered.size >= limit) break
        }

        if (ordered.isEmpty()) {
            // 全都在退避里：轮流试，别让功能在"手机刚才断了几秒网"之后停摆
            val start = addresses.indexOf(lastUnavailableProbe).let { if (it >= 0) it + 1 else 0 }
            for (i in addresses.indices) ordered.add(addresses[(start + i) % addresses.size])
        }

        return ordered.take(limit)
    }

    /** 记一次成功：健康节点直接成为首选；退避中的节点计一次恢复进度。 */
    fun recordSuccess(address: String) {
        val at = now()
        val h = health[address]
        if (h == null || h.backoffLevel == 0) {
            activeAddress = address
            return
        }
        h.openUntil = 0L
        h.recoverySuccesses += 1
        if (h.recoverySuccesses >= RECOVERY_SUCCESSES_TO_RESTORE) {
            health.remove(address)
            activeAddress = address
        } else {
            h.nextRecoveryProbeAt = at + RECOVERY_PROBE_INTERVAL_MS
        }
    }

    /**
     * 记一次失败：拉长退避；若挂的正好是首选，顺手把首选让给清单里第一台健康节点。
     *
     * @param addresses 当前清单，用来挑替补；不传就只记退避、不动首选
     */
    fun recordFailure(address: String, addresses: List<String> = emptyList()) {
        val at = now()
        val h = health.getOrPut(address) { NodeHealth() }
        if (h.openUntil <= at) {
            val level = h.backoffLevel.coerceIn(0, BACKOFF_MS.size - 1)
            val jitter = 0.9 + random() * 0.2
            h.openUntil = at + (BACKOFF_MS[level] * jitter).toLong()
            h.backoffLevel = (level + 1).coerceAtMost(BACKOFF_MS.size - 1)
            h.recoverySuccesses = 0
            h.nextRecoveryProbeAt = h.openUntil
            h.lastFailureAt = at
        }
        lastUnavailableProbe = address
        if (activeAddress == address) {
            activeAddress = addresses.firstOrNull { it != address && isHealthy(it, at) } ?: ""
        }
    }

    /**
     * 该节点是否该做一次恢复探测。
     *
     * 条件：进过退避（backoffLevel > 0）、退避已到期（不再被排除）、还没凑够连续成功次数、
     * 且上一次探测/成功已经过去了 [RECOVERY_PROBE_INTERVAL_MS]——避免每查一个视频都拿这台没恢复的节点试一次。
     */
    private fun isRecoveryProbeDue(address: String, at: Long): Boolean {
        val h = health[address] ?: return false
        if (h.backoffLevel == 0) return false
        if (h.openUntil > at) return false
        if (h.recoverySuccesses >= RECOVERY_SUCCESSES_TO_RESTORE) return false
        return h.nextRecoveryProbeAt <= at
    }

    /** 把状态序列化成 JSON（跨进程保留"上次哪台挂了"，省得冷启动先撞一次死节点）。 */
    fun exportState(): String {
        val root = JSONObject()
        root.put("active", activeAddress)
        root.put("lastUnavailable", lastUnavailableProbe)
        val nodes = JSONObject()
        for ((address, h) in health) {
            nodes.put(
                address,
                JSONObject()
                    .put("openUntil", h.openUntil)
                    .put("backoffLevel", h.backoffLevel)
                    .put("recoverySuccesses", h.recoverySuccesses)
                    .put("nextRecoveryProbeAt", h.nextRecoveryProbeAt)
                    .put("lastFailureAt", h.lastFailureAt)
            )
        }
        root.put("health", nodes)
        return root.toString()
    }

    /** 读回 [exportState] 的结果；坏 JSON / 老版本一律当"没有状态"，不影响功能。 */
    fun importState(json: String?) {
        if (json.isNullOrBlank()) return
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return
        }
        activeAddress = root.optString("active")
        lastUnavailableProbe = root.optString("lastUnavailable")
        val nodes = root.optJSONObject("health") ?: return
        health.clear()
        for (address in nodes.keys()) {
            val node = nodes.optJSONObject(address) ?: continue
            health[address] = NodeHealth(
                openUntil = node.optLong("openUntil", 0L),
                backoffLevel = node.optInt("backoffLevel", 0),
                recoverySuccesses = node.optInt("recoverySuccesses", 0),
                nextRecoveryProbeAt = node.optLong("nextRecoveryProbeAt", 0L),
                lastFailureAt = node.optLong("lastFailureAt", 0L),
            )
        }
    }

    /** 清空（设置页"重来一次"或调试用；当前没有界面入口）。 */
    fun reset() {
        health.clear()
        activeAddress = ""
        lastUnavailableProbe = ""
    }
}
