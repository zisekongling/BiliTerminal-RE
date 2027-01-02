package com.RobinNotBad.BiliClient.util

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 「被秒删评论」的本地留档存储，对应反馈 #987。
 *
 * 要解决的问题：评论发出去了（服务端回 code=0 + rpid），但被风控秒删 / 卡在审核，
 * 公开列表里永远（或长时间）查不到。[LocalReplyCache] 只在 5 分钟窗口内补显，
 * 过期后评论就像没发过一样。留档在这里持久化下来，只要用户再进这个评论区，
 * 就把留档的评论以幽灵条目的形式补显出来，并带上 [ReplyPresence] 定性的状态角标。
 *
 * 与 [ReplyStateStore] 的区别：那是进程内的「赞/踩/删除」跨页状态，进程死即失忆；
 * 这里是跨进程生命周期的持久化，走 SharedPreferences + JSON 数组（与 [SearchHistoryStore]
 * 同一套模式），避免为几十条小记录引入数据库依赖。
 *
 * 隐私边界：留档**只存本机自己发出的评论**（正文、时间、目标评论区、状态），
 * 不含 Cookie 与凭证；卸载重装即清空。存正文是为了幽灵条目能显示原文——
 * 评论本来就是用户自己写的，留在自己设备上没有放大暴露面。
 *
 * 线程约束：所有方法都在内部锁里完成读-改-写，可从任意线程调用；
 * encode/decode 是纯 JSON 函数，可在 JVM 单测里直接钉死（见 ReplyTombstoneStoreCodecTest）。
 */
object ReplyTombstoneStore {

    /** 留档上限：正常使用很难攒到这么多被删评论，超限淘汰最旧的，防止无限膨胀。 */
    const val MAX_RECORDS = 200

    private const val SP_KEY = "reply_tombstones"
    private val lock = Any()

    /**
     * 一条留档记录。
     *
     * @property uid     发表时的账号 mid（切号后不显示别人的留档）
     * @property oid     评论区 id
     * @property type    评论区类型
     * @property rpid    评论 id（主键）
     * @property root    根评论 rpid（一级评论恒为 0）
     * @property message 评论正文
     * @property postTime 发送时刻（本地毫秒，用于显示与排序）
     * @property status   [ReplyPresence] 状态串
     * @property lastCheckTime 最后一次状态检测的本地时间
     */
    data class Record(
        val uid: Long,
        val oid: Long,
        val type: Int,
        val rpid: Long,
        val root: Long,
        val message: String,
        val postTime: Long,
        val status: String,
        val lastCheckTime: Long
    )

    // ---------- 纯 JSON 编解码（JVM 可测） ----------

    /** 序列化整表。**按 postTime 升序写入**，超限时最旧的排在最前、淘汰时从头丢弃。 */
    fun encode(records: List<Record>): String {
        val array = JSONArray()
        val sorted = records.sortedBy { it.postTime }
        // 写入前就截断：调用方可以直接把返回值落盘，不用再关心上限
        val kept = if (sorted.size > MAX_RECORDS) sorted.subList(sorted.size - MAX_RECORDS, sorted.size) else sorted
        for (record in kept) {
            array.put(
                JSONObject()
                    .put("uid", record.uid)
                    .put("oid", record.oid)
                    .put("type", record.type)
                    .put("rpid", record.rpid)
                    .put("root", record.root)
                    .put("message", record.message)
                    .put("postTime", record.postTime)
                    .put("status", record.status)
                    .put("lastCheckTime", record.lastCheckTime)
            )
        }
        return array.toString()
    }

    /** 反序列化整表。损坏的条目跳过、损坏的整体按空表处理——存储坏了不能让评论区崩溃。 */
    fun decode(raw: String): ArrayList<Record> {
        val result = ArrayList<Record>()
        if (raw.isNullOrEmpty()) return result
        val array = try {
            JSONArray(raw)
        } catch (e: JSONException) {
            Logu.w("评论留档", "本地留档整体解析失败，按空表处理：" + e.message)
            return result
        }
        for (i in 0 until array.length()) {
            try {
                val obj = array.getJSONObject(i)
                val rpid = obj.optLong("rpid", 0L)
                val oid = obj.optLong("oid", 0L)
                if (rpid <= 0 || oid <= 0) continue // 没有 id 的记录无法去重/核对，直接丢
                result.add(
                    Record(
                        uid = obj.optLong("uid", 0L),
                        oid = oid,
                        type = obj.optInt("type", 1),
                        rpid = rpid,
                        root = obj.optLong("root", 0L),
                        message = obj.optString("message", ""),
                        postTime = obj.optLong("postTime", 0L),
                        // optString 的 fallback 对「键存在但值是空串」不生效，这里再用
                        // ifBlank 兜一次：status 缺失/为空的老数据按 UNKNOWN 走文案兜底
                        status = obj.optString("status", ReplyPresence.UNKNOWN).ifBlank { ReplyPresence.UNKNOWN },
                        lastCheckTime = obj.optLong("lastCheckTime", 0L)
                    )
                )
            } catch (e: JSONException) {
                Logu.w("评论留档", "第 " + i + " 条留档解析失败，跳过：" + e.message)
            }
        }
        return result
    }

    // ---------- SharedPreferences 封装 ----------

    private fun readAll(): ArrayList<Record> = decode(SharedPreferencesUtil.getString(SP_KEY, "[]"))

    private fun writeAll(records: List<Record>) {
        SharedPreferencesUtil.putString(SP_KEY, encode(records))
    }

    /**
     * 记录（或更新）一条留档。同一 (uid,oid,type,rpid) 只保留一条；新记录排在最旧侧
     * 由 postTime 决定（encode 内按 postTime 升序截断）。
     */
    fun record(target: Record) {
        synchronized(lock) {
            val records = readAll()
            records.removeAll {
                it.uid == target.uid && it.oid == target.oid &&
                    it.type == target.type && it.rpid == target.rpid
            }
            records.add(target)
            writeAll(records)
        }
    }

    /** 某账号在某评论区下的全部留档（旧→新）。 */
    fun list(uid: Long, oid: Long, type: Int): ArrayList<Record> {
        synchronized(lock) {
            val records = readAll()
            val result = ArrayList<Record>()
            for (record in records) {
                if (record.uid == uid && record.oid == oid && record.type == type) result.add(record)
            }
            return result
        }
    }

    /** 更新一条留档的状态（手动复检 / 刷新核对后调用）。记录不存在则忽略。 */
    fun updateStatus(uid: Long, oid: Long, type: Int, rpid: Long, status: String, nowMs: Long) {
        synchronized(lock) {
            val records = readAll()
            var changed = false
            for (i in records.indices) {
                val record = records[i]
                if (record.uid == uid && record.oid == oid && record.type == type && record.rpid == rpid) {
                    records[i] = record.copy(status = status, lastCheckTime = nowMs)
                    changed = true
                }
            }
            if (changed) writeAll(records)
        }
    }

    /** 删除一条留档（评论复活 / 用户手动清理时调用）。 */
    fun remove(uid: Long, oid: Long, type: Int, rpid: Long) {
        synchronized(lock) {
            val records = readAll()
            val before = records.size
            records.removeAll {
                it.uid == uid && it.oid == oid && it.type == type && it.rpid == rpid
            }
            if (records.size != before) writeAll(records)
        }
    }

    /** 清空全部留档（调试/用户要求时用）。 */
    fun clear() {
        synchronized(lock) { SharedPreferencesUtil.putString(SP_KEY, "[]") }
    }
}
