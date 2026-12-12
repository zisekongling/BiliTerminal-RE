package com.RobinNotBad.BiliClient.util.usage

import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import java.util.TimeZone

/**
 * 「使用时长」的本地存储（SharedPreferences + [AppUsage] 编解码）。
 *
 * 与 `WatchLogStore` 同一套思路，但数据量小得多：一小时一格、40 天约 960 个格子，
 * 整份重写也就十几 KB，所以**不需要**像观看日志那样做落盘节流——调用方按分钟级别调
 * [flush] 就行，真正写入盘的动作留给 [flush]。
 *
 * 所有方法同步（读 SP 很快），调用方负责别在主线程做大批量操作。
 */
object AppUsageStore {

    /** 存储键。 */
    const val KEY = "app_usage_hours"

    /** 内存缓存；null 表示还没读过盘。 */
    private var cached: MutableMap<Long, Long>? = null

    /** 读出全部格子（拷贝，调用方随便改）。 */
    @Synchronized
    fun buckets(): Map<Long, Long> = HashMap(load())

    /**
     * 往「现在这个小时」加一段使用时长。
     *
     * 时区偏移按 [atMs] 现取（`TimeZone.getOffset`），跨夏令时的地区也能落到正确的小时格。
     */
    @Synchronized
    fun addSeconds(seconds: Long, atMs: Long) {
        if (seconds <= 0L || atMs <= 0L) return
        val offset = TimeZone.getDefault().getOffset(atMs).toLong()
        val map = load()
        val hour = AppUsage.hourIndex(atMs, offset)
        map[hour] = (map[hour] ?: 0L) + seconds
        // 每次加完顺手把过期格子砍掉：只在真的砍掉东西时才重建，避免每分钟白拷一遍
        val trimmed = AppUsage.trim(map, atMs, offset)
        if (trimmed.size != map.size) {
            map.clear()
            map.putAll(trimmed)
        }
    }

    /** 落盘（把内存里的格子编码成 JSON 写进 SP）。失败只记日志，不影响计时。 */
    @Synchronized
    fun flush() {
        val map = cached ?: return
        try {
            SharedPreferencesUtil.putString(KEY, AppUsage.encode(map))
        } catch (e: Exception) {
            Logu.w("使用时长", "写入使用时长失败：" + e.message)
        }
    }

    private fun load(): MutableMap<Long, Long> {
        cached?.let { return it }
        val loaded: MutableMap<Long, Long> = try {
            AppUsage.decode(SharedPreferencesUtil.getString(KEY, "")).toMutableMap()
        } catch (e: Exception) {
            // 读崩了当没有：使用时长少一段总比页面打不开强
            Logu.w("使用时长", "读取使用时长失败：" + e.message)
            HashMap()
        }
        cached = loaded
        return loaded
    }
}
