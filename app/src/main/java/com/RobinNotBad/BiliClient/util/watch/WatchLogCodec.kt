package com.RobinNotBad.BiliClient.util.watch

import org.json.JSONArray
import org.json.JSONObject

/**
 * [WatchRecord] 列表的 JSON 编解码（纯函数，JVM 单测直接吃字符串）。
 *
 * 单独拆出来的理由与 `util/recommend/RecommendTasteCodec` 相同：写进 SharedPreferences 的
 * 是字符串，格式一旦改坏（少个引号、把 long 写成 double）就会把用户的观看记录读崩，
 * 而这段逻辑不需要 Android 就能测。
 *
 * 键名取短：这份数据会被周期性重写，手表上省下的每个字节都算数。
 * `t`=时刻 / `s`=观看秒数 / `d`=总时长 / `m`=作者 mid / `n`=标题 / `a`=aid / `b`=bvid /
 * `p`=是否番剧 / `f`=是否已看完。
 */
object WatchLogCodec {

    /** 编码成 JSON 数组；空列表编码成 `"[]"`。 */
    @JvmStatic
    fun encode(records: List<WatchRecord>?): String {
        val array = JSONArray()
        if (records != null) {
            for (record in records) {
                // 时刻为 0 的记录没有任何统计价值（既分不出天、也分不出时段），直接丢
                if (record.atMs <= 0L) continue
                array.put(
                    JSONObject()
                        .put("t", record.atMs)
                        .put("s", record.seconds)
                        .put("d", record.durationSeconds)
                        .put("m", record.upMid)
                        .put("n", record.title)
                        .put("a", record.aid)
                        .put("b", record.bvid)
                        .put("p", if (record.pgc) 1 else 0)
                        .put("f", if (record.finished) 1 else 0)
                )
            }
        }
        return array.toString()
    }

    /**
     * 解码。空串 / 坏 JSON / 类型不对一律当「没有记录」处理，绝不抛。
     *
     * 单条坏数据只丢它自己，不让一条脏记录把整份历史清空 —— 与
     * `MySpaceConfig` 的「逐级放宽，绝不为了一处问题把整份布局清零」同一口径。
     */
    @JvmStatic
    fun decode(raw: String?): List<WatchRecord> {
        if (raw.isNullOrEmpty()) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val result = ArrayList<WatchRecord>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val atMs = item.optLong("t", 0L)
            if (atMs <= 0L) continue
            result.add(
                WatchRecord(
                    atMs = atMs,
                    seconds = item.optLong("s", 0L).coerceAtLeast(0L),
                    durationSeconds = item.optLong("d", 0L).coerceAtLeast(0L),
                    upMid = item.optLong("m", 0L),
                    title = item.optString("n", ""),
                    aid = item.optLong("a", 0L),
                    bvid = item.optString("b", ""),
                    pgc = item.optInt("p", 0) == 1,
                    finished = item.optInt("f", 0) == 1
                )
            )
        }
        return result
    }
}
