package com.RobinNotBad.BiliClient.activity.message

import com.RobinNotBad.BiliClient.api.PrivateMsgApi
import com.RobinNotBad.BiliClient.model.PrivateMsgSession
import org.json.JSONObject

/** 一键已读使用本页事实，而非菜单的混合/临时角标。null 表示尚未取得真值。 */
internal data class NoticeReadCounts(val reply: Int?, val like: Int?, val at: Int?, val system: Int?) {
    val localCountsKnown: Boolean get() = reply != null && like != null && at != null
    val countsKnown: Boolean get() = localCountsKnown && system != null
    val hasLocalOnly: Boolean get() = listOf(reply, like, at).any { it != null && it > 0 }

    companion object {
        fun from(stats: JSONObject?): NoticeReadCounts? = stats?.let {
            fun count(key: String) = it.optInt(key, -1).takeIf { count -> count >= 0 }
            NoticeReadCounts(count("reply"), count("like"), count("at"), count("system"))
        }
    }
}

/** 同一 mid 重新登录或切走再切回，旧请求同样不能再落账。 */
internal data class MessageReadAccount(val mid: Long, val generation: Long)

internal data class MessageReadSnapshot(
    val account: MessageReadAccount,
    val generation: Int,
    val notices: NoticeReadCounts?,
    val privateUnread: Int?
) {
    fun owns(current: MessageReadAccount, currentGeneration: Int): Boolean =
        account.mid > 0 && account == current && generation == currentGeneration

    fun plan(sessions: List<PrivateMsgSession>): MessageReadPlan {
        val requests = PrivateMsgApi.markAllReadRequests(sessions)
        val unreadSessions = sessions.count { it.unreadTotal() > 0 }
        // 总数只包括 follow/unfollow；群与官方通知专用桶不应抵掉未加载的普通私信。
        val loadedPrivate = sessions.filter { !it.isFanGroup && !it.isSystem }
            .sumOf { it.unread.coerceAtLeast(0).toLong() }
        return MessageReadPlan(
            requests, notices?.system?.let { it > 0 } == true,
            notices?.hasLocalOnly == true,
            unreadSessions > requests.size || (privateUnread?.toLong()?.let { it > loadedPrivate } == true),
            notices?.countsKnown != true || privateUnread == null
        )
    }
}

internal data class MessageReadPlan(
    val requests: List<PrivateMsgApi.AckRequest>,
    val system: Boolean,
    val localOnly: Boolean,
    val incompleteSessions: Boolean,
    val unknownCounts: Boolean
) {
    val hasAction: Boolean get() = requests.isNotEmpty() || system || localOnly

    data class Result(val ok: Int, val failed: Int, val systemOk: Boolean?, val interrupted: Boolean)

    /** 本地临时提示不发请求；每个真正置读动作都必须仍属于原账号。 */
    fun execute(
        isCurrent: () -> Boolean,
        ack: (PrivateMsgApi.AckRequest) -> Boolean,
        ackSystem: () -> Boolean
    ): Result {
        var ok = 0
        var failed = 0
        for (request in requests) {
            if (!isCurrent()) return Result(ok, failed, null, true)
            if (ack(request)) ok++ else failed++
        }
        if (!isCurrent()) return Result(ok, failed, null, true)
        val systemOk = if (system) ackSystem() else null
        return Result(ok, failed, systemOk, !isCurrent())
    }
}

/** 只从原始个人会话页推进游标，不受混入的粉丝团或展示去重影响。 */
internal object MessageSessionPageCursor {
    fun oldest(rawPage: List<PrivateMsgSession>): Long =
        rawPage.asSequence().map { it.sessionTs }.filter { it > 0 }.minOrNull() ?: 0L

    fun next(rawPage: List<PrivateMsgSession>, previous: Long): Long? =
        oldest(rawPage).takeIf { it > 0 && it < previous }
}
