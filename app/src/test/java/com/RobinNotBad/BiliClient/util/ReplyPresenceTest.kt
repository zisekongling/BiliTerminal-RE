package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ReplyPresence.resolve] 的单测（反馈 #987「评论反诈」）。
 *
 * 回归点：反馈 #85 的「发送后核实」只能回答可见/不可见，回答不了「为什么不可见」。
 * 这里的判定表是产品行为的核心：游客/登录双视角 + detail 接口错误码，
 * 每一格都对应一种用户可见的文案（仅自己可见 / 审核中 / 已删除…）。
 * 判定顺序（先实锤后保守）改动时必须同步更新本文件。
 */
class ReplyPresenceTest {

    private fun probe(ok: Boolean, code: Int = 0, found: Boolean = false, invisible: Boolean = false) =
        ReplyPresence.Probe(ok, code, found, invisible)

    private fun okFound(invisible: Boolean = false) = probe(true, 0, found = true, invisible = invisible)
    private fun okMissing() = probe(true, 0, found = false)
    private fun okDeleted() = probe(true, ReplyPresence.CODE_DELETED, found = false)
    private fun okNotFoundCode() = probe(true, ReplyPresence.CODE_MISSING, found = false)
    private fun failed() = probe(false, -1, found = false)

    // ---------- 游客可见：以游客视角为准 ----------

    @Test
    fun guestFound_normalVisible() {
        assertEquals(ReplyPresence.NORMAL, ReplyPresence.resolve(null, okFound(), failed()))
        assertEquals(ReplyPresence.NORMAL, ReplyPresence.resolve(null, okFound(), okFound()))
    }

    @Test
    fun guestFound_invisibleMark_hidden() {
        assertEquals(ReplyPresence.INVISIBLE, ReplyPresence.resolve(null, okFound(invisible = true), failed()))
    }

    // ---------- 登录可见 + 游客不可见：仅自己可见 ----------

    @Test
    fun authFound_guestRequestSucceededButMissing_shadowBan() {
        // 游客那次请求是成功的、只是没查到——这是「仅自己可见」的实锤
        assertEquals(ReplyPresence.SHADOW_BANNED, ReplyPresence.resolve(null, okMissing(), okFound()))
    }

    @Test
    fun authFound_guestRequestFailed_unknown() {
        // 游客请求失败 ≠ 游客看不到。不能拿网络抖动当 shadowban 的证据
        assertEquals(ReplyPresence.UNKNOWN, ReplyPresence.resolve(null, failed(), okFound()))
    }

    @Test
    fun authFoundInvisible_hidden() {
        assertEquals(ReplyPresence.INVISIBLE, ReplyPresence.resolve(null, okMissing(), okFound(invisible = true)))
    }

    // ---------- 登录探测失败：无法下结论 ----------

    @Test
    fun authProbeFailed_unknown() {
        assertEquals(ReplyPresence.UNKNOWN, ReplyPresence.resolve(null, okMissing(), failed()))
        assertEquals(ReplyPresence.UNKNOWN, ReplyPresence.resolve(null, failed(), failed()))
    }

    // ---------- 明确错误码：实锤优先 ----------

    @Test
    fun serverSaysDeleted_deleted() {
        assertEquals(ReplyPresence.DELETED, ReplyPresence.resolve(null, okMissing(), okDeleted()))
        // 游客也回了 12022 一样是删除（先走 guest 分支不会命中 found=false，落到 auth 实锤）
        assertEquals(ReplyPresence.DELETED, ReplyPresence.resolve(null, okDeleted(), okDeleted()))
    }

    @Test
    fun serverSaysMissing_notFound_notDeleted() {
        // 12006 只是「没找到」，不能断定删除——这一格故意不给 DELETED
        assertEquals(ReplyPresence.NOT_FOUND, ReplyPresence.resolve(null, okMissing(), okNotFoundCode()))
    }

    // ---------- 都查不到且无错误码：疑似审核中 ----------

    @Test
    fun bothMissingWithoutEvidence_underReview() {
        // 刚发完评论最常见的落点：两侧请求都成功、都没查到、也没有删除实锤
        assertEquals(ReplyPresence.UNDER_REVIEW, ReplyPresence.resolve(null, okMissing(), okMissing()))
    }

    // ---------- ghostListFound 参数暂不参与判定，但签名必须稳定 ----------

    @Test
    fun guestListEvidence_aloneDoesNotFlipResult() {
        assertEquals(ReplyPresence.NORMAL, ReplyPresence.resolve(true, okFound(), failed()))
        assertEquals(ReplyPresence.NORMAL, ReplyPresence.resolve(false, okFound(), okFound()))
    }

    // ---------- shouldKeepTombstone：哪些状态值得挂幽灵条目 ----------

    @Test
    fun keepTombstoneRules() {
        assertFalse("已公开可见的评论不需要留档", ReplyPresence.shouldKeepTombstone(ReplyPresence.NORMAL))
        assertFalse("UNKNOWN 还没定性，先别渲染成幽灵", ReplyPresence.shouldKeepTombstone(ReplyPresence.UNKNOWN))
        assertTrue(ReplyPresence.shouldKeepTombstone(ReplyPresence.UNDER_REVIEW))
        assertTrue(ReplyPresence.shouldKeepTombstone(ReplyPresence.SHADOW_BANNED))
        assertTrue(ReplyPresence.shouldKeepTombstone(ReplyPresence.DELETED))
        assertTrue(ReplyPresence.shouldKeepTombstone(ReplyPresence.NOT_FOUND))
        assertTrue(ReplyPresence.shouldKeepTombstone(ReplyPresence.INVISIBLE))
    }

    // ---------- 文案：每个状态都要有话可说，不许落空 ----------

    @Test
    fun statusText_coversAllStatuses() {
        val statuses = listOf(
            ReplyPresence.NORMAL, ReplyPresence.INVISIBLE, ReplyPresence.SHADOW_BANNED,
            ReplyPresence.DELETED, ReplyPresence.NOT_FOUND, ReplyPresence.UNDER_REVIEW,
            ReplyPresence.UNKNOWN, "某些将来新增的未知状态"
        )
        for (status in statuses) {
            assertTrue(statusTextNotBlank(status))
        }
    }

    private fun statusTextNotBlank(status: String): Boolean =
        ReplyPresence.statusText(status).isNotBlank() && ReplyPresence.statusDetail(status).isNotBlank()

    // ---------- probeFromDetail：风控/未登录业务码不得伪装成「查无此评」 ----------

    @Test
    fun probeFromDetail_riskAndAuthCodes_markRequestFailed() {
        for (code in listOf(-412, -352, -799, -509, -101, -400, -500)) {
            val probe = ReplyPresence.probeFromDetail(code, false, false)
            assertFalse("业务码 $code 不能算探测成功", probe.requestSucceeded)
            assertEquals(code, probe.code)
            assertFalse(probe.found)
        }
    }

    @Test
    fun guestRiskBlocked_authFound_returnsUnknownNotShadowBanned() {
        val guestBlocked = ReplyPresence.probeFromDetail(-412, false, false)
        assertEquals(ReplyPresence.UNKNOWN, ReplyPresence.resolve(null, guestBlocked, okFound()))
    }

    @Test
    fun authRiskBlocked_returnsUnknownNotUnderReview() {
        val guestMissing = ReplyPresence.probeFromDetail(0, false, false)
        val authBlocked = ReplyPresence.probeFromDetail(-352, false, false)
        assertEquals(ReplyPresence.UNKNOWN, ReplyPresence.resolve(null, guestMissing, authBlocked))
    }

    @Test
    fun probeFromDetail_deletedAndMissing_remainConclusive() {
        val deleted = ReplyPresence.probeFromDetail(ReplyPresence.CODE_DELETED, false, false)
        assertTrue(deleted.requestSucceeded)
        assertEquals(ReplyPresence.CODE_DELETED, deleted.code)
        val missing = ReplyPresence.probeFromDetail(ReplyPresence.CODE_MISSING, false, false)
        assertTrue(missing.requestSucceeded)
        assertEquals(ReplyPresence.CODE_MISSING, missing.code)
    }
}
