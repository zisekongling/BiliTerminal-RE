package com.RobinNotBad.BiliClient.util

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * 登录活动记录：本地审计日志。
 *
 * 目的只有一个——掉登录之后能查出「上次是谁、什么时候、做了什么」。所以这里只记四样东西：
 * 动作、账号 mid、备注名、时间；导入额外记新增/更新条数。一律不记 Cookie、refresh_token、
 * access_key 的任何片段（连长度都不记——长度也能拿来对号入座）。
 *
 * 存储：SharedPreferences 里的一个 JSON 数组（SP_KEY），新记录在最前，最多 MAX_ENTRIES 条，
 * 超出按时间丢弃最旧的。读失败或格式损坏一律当空列表——审计日志坏了绝不能把登录流程带崩。
 *
 * 合并：同动作 + 同账号 + 同原因、且间隔在 MERGE_WINDOW_MS 内的连续记录合并成一条（只更新时间）。
 * Cookie 续期是后台定时跑的，不合并的话 300 条上限几天就被续期刷满，真正要查的登录/退出记录
 * 反而先被挤掉。
 */
object AccountAuditLog {

    const val SP_KEY = "account_audit_log"
    const val MAX_ENTRIES = 300
    const val MERGE_WINDOW_MS = 10 * 60 * 1000L

    /** 五类动作。新值只能加在末尾：旧版本读到不认识的字符串会跳过，不会崩。 */
    enum class Action { LOGIN, RENEW, SWITCH, LOGOUT, IMPORT }

    /** 退出登录的两种来路：用户自己点的，还是本地登录态失效被被动清掉的。 */
    const val REASON_LOGOUT_MANUAL = "manual"
    const val REASON_LOGOUT_EXPIRED = "expired"

    data class Entry(
        val action: Action,
        val mid: Long,
        val label: String,
        val at: Long,
        val reason: String = "",
        val added: Int = 0,
        val updated: Int = 0
    )

    private val lock = Any()

    /**
     * 记一条。只在成功后调用：被拒的写入（mid 与 Cookie 对不上、CAS 复核不过）不该留下痕迹。
     *
     * @param mid 账号 mid；批量导入没有单一账号时传 0
     * @param label 账号备注名，可空（页面上回落到「账号信息已删除」）
     * @param reason 仅退出登录用：REASON_LOGOUT_MANUAL / REASON_LOGOUT_EXPIRED
     * @param added 仅导入用：新增条数
     * @param updated 仅导入用：更新条数
     */
    @JvmStatic
    fun record(action: Action, mid: Long, label: String, reason: String, added: Int, updated: Int) {
        val entry = Entry(
            action = action,
            mid = mid,
            label = label,
            at = System.currentTimeMillis(),
            reason = reason,
            added = added,
            updated = updated
        )
        synchronized(lock) {
            SharedPreferencesUtil.putString(SP_KEY, encode(append(list(), entry)))
        }
    }

    @JvmStatic
    fun list(): List<Entry> = synchronized(lock) {
        decode(SharedPreferencesUtil.getString(SP_KEY, ""))
    }

    @JvmStatic
    fun clear() {
        synchronized(lock) { SharedPreferencesUtil.putString(SP_KEY, "") }
    }

    // ==================== 纯函数（单测覆盖，不碰 Android） ====================

    /**
     * 把 entry 插到最前，必要时与队首合并，并截到 cap 条。
     *
     * 合并判据见类注释：同动作 + 同 mid + 同原因 + 窗口内，且不是导入（导入的条数是累加的，
     * 合并后会变成一条读不懂的记录）。
     */
    fun append(
        existing: List<Entry>,
        entry: Entry,
        windowMs: Long = MERGE_WINDOW_MS,
        cap: Int = MAX_ENTRIES
    ): List<Entry> {
        val head = existing.firstOrNull()
        val result = if (head != null && canMerge(head, entry, windowMs)) {
            listOf(
                entry.copy(added = head.added + entry.added, updated = head.updated + entry.updated)
            ) + existing.drop(1)
        } else {
            listOf(entry) + existing
        }
        return if (result.size > cap) result.subList(0, cap).toList() else result
    }

    private fun canMerge(prev: Entry, next: Entry, windowMs: Long): Boolean {
        if (prev.action != next.action) return false
        if (prev.mid != next.mid) return false
        if (prev.reason != next.reason) return false
        if (next.action == Action.IMPORT) return false
        return abs(prev.at - next.at) <= windowMs
    }

    /** 序列化成 {"v":1,"entries":[…]}；空列表返回空串（省得 SP 里留一个空对象）。 */
    fun encode(entries: List<Entry>): String {
        if (entries.isEmpty()) return ""
        return try {
            val array = JSONArray()
            for (entry in entries) {
                array.put(
                    JSONObject()
                        .put("action", entry.action.name)
                        .put("mid", entry.mid)
                        .put("label", entry.label)
                        .put("at", entry.at)
                        .put("reason", entry.reason)
                        .put("added", entry.added)
                        .put("updated", entry.updated)
                )
            }
            JSONObject().put("v", 1).put("entries", array).toString()
        } catch (e: Exception) {
            // 序列化失败只能丢掉这一次（org.json 里 put 抛异常的情况极少），不往上抛
            ""
        }
    }

    /**
     * 反序列化。任何异常、任何不认识的字段/动作都只是「少一条记录」，绝不抛：
     * 这条链路挂在登录落库之后，抛出去就等于登录成功但崩在收尾。
     */
    fun decode(raw: String?): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val trimmed = raw.trim()
            val array = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("entries") ?: return emptyList()
            }
            val result = ArrayList<Entry>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val action = runCatching { Action.valueOf(obj.optString("action", "")) }.getOrNull() ?: continue
                result.add(
                    Entry(
                        action = action,
                        mid = obj.optLong("mid", 0L),
                        label = obj.optString("label", ""),
                        at = obj.optLong("at", 0L),
                        reason = obj.optString("reason", ""),
                        added = obj.optInt("added", 0),
                        updated = obj.optInt("updated", 0)
                    )
                )
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }
}
