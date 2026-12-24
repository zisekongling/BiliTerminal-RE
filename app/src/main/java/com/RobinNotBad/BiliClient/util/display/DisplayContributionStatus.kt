package com.RobinNotBad.BiliClient.util.display

import org.json.JSONObject

/**
 * 「上次贡献状态」（给设置页显示用）。纯数据 + 编解码，不碰 android.*，可单测。
 */
data class DisplayContributionStatus(
    val state: String,
    val kind: String,
    val code: Int,
    val message: String,
    val at: Long,
    val sampleId: String? = null
) {
    fun encode(): String = JSONObject()
        .put("state", state)
        .put("kind", kind)
        .put("code", code)
        .put("message", message)
        .put("at", at)
        .put("sampleId", sampleId ?: JSONObject.NULL)
        .toString()

    companion object {
        const val STATE_IDLE = "idle"
        const val STATE_QUEUED = "queued"
        const val STATE_SUCCESS = "success"
        const val STATE_FAILED = "failed"
        const val STATE_RATE_LIMITED = "rate_limited"
        const val STATE_REJECTED = "rejected"
        const val STATE_DISCARDED = "discarded"

        /** 解码；任何异常形态都返回 null（状态显示坏了不该影响功能）。 */
        fun decode(text: String?): DisplayContributionStatus? {
            if (text.isNullOrBlank()) return null
            return try {
                val root = JSONObject(text)
                // 用 as? String 取值：org.json 的 optString 遇到 JSONObject.NULL 会返回字符串 "null"
                val state = root.opt("state") as? String ?: return null
                if (state.isBlank()) return null
                DisplayContributionStatus(
                    state = state,
                    kind = root.opt("kind") as? String ?: "",
                    code = root.optInt("code", -1),
                    message = root.opt("message") as? String ?: "",
                    at = root.optLong("at", 0L),
                    sampleId = (root.opt("sampleId") as? String)?.takeIf { it.isNotBlank() }
                )
            } catch (t: Throwable) {
                null
            }
        }
    }
}
