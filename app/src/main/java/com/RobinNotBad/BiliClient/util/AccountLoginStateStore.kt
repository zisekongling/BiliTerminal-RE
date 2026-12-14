package com.RobinNotBad.BiliClient.util

import org.json.JSONObject

/**
 * 每条账号最近一次的登录态检测结果（只存判定结论，不存 Cookie）。
 *
 * 为什么单独存、不塞进账号 JSON：检测结果是「观察结论」，凭据是凭据。混进账号数据的话，
 * 导出/导入会把它一起带到别的设备上——那边的网络与风控情况不同，这条结论没有意义。
 */
object AccountLoginStateStore {

    /** 一条检测记录。[uname] 是检测时服务端回的名字，仅用于展示，可能为空。 */
    data class Record(
        val state: LoginStatePolicy.LoginState,
        val checkedAt: Long,
        val uname: String = "",
    )

    private const val KEY_PREFIX = "account_login_state_"

    @JvmStatic
    fun get(mid: Long): Record? {
        if (mid <= 0L) return null
        return decode(SharedPreferencesUtil.getString(KEY_PREFIX + mid, ""))
    }

    @JvmStatic
    fun save(mid: Long, record: Record) {
        if (mid <= 0L) return
        SharedPreferencesUtil.putString(KEY_PREFIX + mid, encode(record))
    }

    @JvmStatic
    fun clear(mid: Long) {
        if (mid <= 0L) return
        SharedPreferencesUtil.removeValue(KEY_PREFIX + mid)
    }

    /** 序列化（纯函数，单测覆盖）。 */
    @JvmStatic
    fun encode(record: Record): String = JSONObject().apply {
        put("state", record.state.name)
        put("at", record.checkedAt)
        put("uname", record.uname)
    }.toString()

    /**
     * 反序列化（纯函数，单测覆盖）。
     *
     * 坏数据（空串、不是 JSON、状态名不认识、时间不是正数）一律返回 null，当作「没检测过」：
     * 这份数据丢了只是少一行提示，不值得为它崩页面或显示一条错的状态。
     */
    @JvmStatic
    fun decode(raw: String?): Record? {
        if (raw.isNullOrEmpty()) return null
        return try {
            val json = JSONObject(raw)
            val stateName = json.optString("state")
            val state = LoginStatePolicy.LoginState.entries.firstOrNull { it.name == stateName }
                ?: return null
            val checkedAt = json.optLong("at", 0L)
            if (checkedAt <= 0L) return null
            val uname = if (json.isNull("uname")) "" else json.optString("uname")
            Record(state, checkedAt, uname)
        } catch (e: Exception) {
            null
        }
    }
}
