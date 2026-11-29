package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AccountAuditLog 的纯函数部分（append / encode / decode）。
 *
 * 这三个函数是整条审计链路上唯一可能出错还不报错的地方：写串行、读崩、或者把上一条记录
 * 合并错了，界面上都只表现为「记录看着不对」，不会有异常。所以逐条钉住。
 */
class AccountAuditLogTest {

    private val now = 1_700_000_000_000L

    private fun entry(
        action: AccountAuditLog.Action,
        mid: Long = 100L,
        at: Long = now,
        reason: String = "",
        added: Int = 0,
        updated: Int = 0
    ) = AccountAuditLog.Entry(
        action = action,
        mid = mid,
        label = "账号" + mid,
        at = at,
        reason = reason,
        added = added,
        updated = updated
    )

    @Test
    fun append_putsNewestFirst() {
        val old = entry(AccountAuditLog.Action.LOGIN, at = now - 60_000L)
        val fresh = entry(AccountAuditLog.Action.LOGOUT, at = now)

        val result = AccountAuditLog.append(listOf(old), fresh)

        assertEquals(2, result.size)
        assertEquals(AccountAuditLog.Action.LOGOUT, result[0].action)
        assertEquals(AccountAuditLog.Action.LOGIN, result[1].action)
    }

    @Test
    fun append_mergesSameActionSameAccountInsideWindow() {
        val prev = entry(AccountAuditLog.Action.RENEW, at = now - 60_000L)
        val next = entry(AccountAuditLog.Action.RENEW, at = now)

        val result = AccountAuditLog.append(listOf(prev), next)

        assertEquals(1, result.size)
        assertEquals(now, result[0].at)
    }

    @Test
    fun append_keepsSeparateWhenOutsideWindow() {
        val prev = entry(AccountAuditLog.Action.RENEW, at = now - AccountAuditLog.MERGE_WINDOW_MS - 1L)
        val next = entry(AccountAuditLog.Action.RENEW, at = now)

        val result = AccountAuditLog.append(listOf(prev), next)

        assertEquals(2, result.size)
    }

    @Test
    fun append_keepsSeparateForDifferentAccounts() {
        val prev = entry(AccountAuditLog.Action.LOGIN, mid = 100L, at = now - 1_000L)
        val next = entry(AccountAuditLog.Action.LOGIN, mid = 200L, at = now)

        val result = AccountAuditLog.append(listOf(prev), next)

        assertEquals(2, result.size)
        assertEquals(200L, result[0].mid)
        assertEquals(100L, result[1].mid)
    }

    @Test
    fun append_keepsSeparateForDifferentReasons() {
        val prev = entry(AccountAuditLog.Action.LOGOUT, at = now - 1_000L, reason = AccountAuditLog.REASON_LOGOUT_MANUAL)
        val next = entry(AccountAuditLog.Action.LOGOUT, at = now, reason = AccountAuditLog.REASON_LOGOUT_EXPIRED)

        val result = AccountAuditLog.append(listOf(prev), next)

        assertEquals(2, result.size)
    }

    @Test
    fun append_neverMergesImport() {
        // 导入的条数是「这一次导了多少」，合并会变成一条读不懂的记录
        val prev = entry(AccountAuditLog.Action.IMPORT, mid = 0L, at = now - 1_000L, added = 2)
        val next = entry(AccountAuditLog.Action.IMPORT, mid = 0L, at = now, added = 3)

        val result = AccountAuditLog.append(listOf(prev), next)

        assertEquals(2, result.size)
        assertEquals(3, result[0].added)
        assertEquals(2, result[1].added)
    }

    @Test
    fun append_trimsToCapKeepingNewest() {
        val existing = (1..5).map { entry(AccountAuditLog.Action.LOGIN, mid = it.toLong(), at = now - it * 1_000L) }
        val next = entry(AccountAuditLog.Action.LOGOUT, mid = 999L, at = now)

        val result = AccountAuditLog.append(existing, next, cap = 3)

        assertEquals(3, result.size)
        assertEquals(999L, result[0].mid)
        assertEquals(1L, result[1].mid)
        assertEquals(2L, result[2].mid)
    }

    @Test
    fun encodeDecode_roundTrip() {
        val entries = listOf(
            entry(AccountAuditLog.Action.LOGIN),
            entry(AccountAuditLog.Action.LOGOUT, reason = AccountAuditLog.REASON_LOGOUT_EXPIRED),
            entry(AccountAuditLog.Action.IMPORT, mid = 0L, added = 3, updated = 1)
        )

        val decoded = AccountAuditLog.decode(AccountAuditLog.encode(entries))

        assertEquals(entries, decoded)
    }

    @Test
    fun encode_emptyListReturnsEmptyString() {
        assertEquals("", AccountAuditLog.encode(emptyList()))
    }

    @Test
    fun decode_acceptsBlankAndGarbage() {
        assertEquals(emptyList<AccountAuditLog.Entry>(), AccountAuditLog.decode(""))
        assertEquals(emptyList<AccountAuditLog.Entry>(), AccountAuditLog.decode("   "))
        assertEquals(emptyList<AccountAuditLog.Entry>(), AccountAuditLog.decode("not json"))
        assertEquals(emptyList<AccountAuditLog.Entry>(), AccountAuditLog.decode("{\"v\":1}"))
        assertEquals(emptyList<AccountAuditLog.Entry>(), AccountAuditLog.decode("{}"))
    }

    @Test
    fun decode_skipsUnknownAction() {
        val raw = "{\"v\":1,\"entries\":[" +
            "{\"action\":\"LOGIN\",\"mid\":1,\"label\":\"a\",\"at\":10}," +
            "{\"action\":\"SOMETHING_NEW\",\"mid\":2,\"label\":\"b\",\"at\":20}]}"

        val decoded = AccountAuditLog.decode(raw)

        assertEquals(1, decoded.size)
        assertEquals(AccountAuditLog.Action.LOGIN, decoded[0].action)
    }

    @Test
    fun decode_acceptsBareArray() {
        // 旧版/手改的数据可能是裸数组，读取端要能兼容
        val raw = "[{\"action\":\"RENEW\",\"mid\":7,\"label\":\"x\",\"at\":99}]"

        val decoded = AccountAuditLog.decode(raw)

        assertEquals(1, decoded.size)
        assertEquals(7L, decoded[0].mid)
        assertTrue(decoded[0].added == 0 && decoded[0].updated == 0)
    }
}
