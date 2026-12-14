package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CoinActionError] 的纯 JVM 单测。
 *
 * 重点盯住：成功返回 null、34005 给出「已投满」人话、已知错误码语义准确、未知码原样带上数字。
 */
class CoinActionErrorTest {

    @Test
    fun successReturnsNull() {
        assertNull(CoinActionError.coinMessage(0))
        assertNull(CoinActionError.tripleMessage(0))
    }

    @Test
    fun code34005ExplainsCoinLimitReached() {
        assertEquals("这稿子已经投满币了", CoinActionError.coinMessage(34005))
        assertEquals("这稿子已经投满币了", CoinActionError.tripleMessage(34005))
    }

    @Test
    fun knownErrorCodesReturnReadableMessages() {
        assertEquals(ApiErrorText.loginRequired(), CoinActionError.coinMessage(-101))
        assertEquals(ApiErrorText.tokenExpired(), CoinActionError.coinMessage(-102))
        assertEquals(ApiErrorText.tokenExpired(), CoinActionError.coinMessage(-111))
        assertEquals(ApiErrorText.requestIllegal(), CoinActionError.coinMessage(-400))

        assertTrue(CoinActionError.coinMessage(-104)!!.contains("硬币"))
        assertTrue(CoinActionError.coinMessage(-403)!!.contains("风控"))
        assertTrue(CoinActionError.coinMessage(10003)!!.contains("不存在"))
        assertTrue(CoinActionError.coinMessage(34002)!!.contains("自己"))
        assertTrue(CoinActionError.coinMessage(34003)!!.contains("不合法"))
        assertTrue(CoinActionError.coinMessage(34004)!!.contains("太快"))

        assertEquals(ApiErrorText.loginRequired(), CoinActionError.tripleMessage(-101))
        assertEquals(ApiErrorText.tokenExpired(), CoinActionError.tripleMessage(-111))
        assertTrue(CoinActionError.tripleMessage(-403)!!.contains("风控"))
    }

    @Test
    fun unknownCodeIncludesCodeNumber() {
        val coinMsg = CoinActionError.coinMessage(99999)
        assertNotNull(coinMsg)
        assertTrue(coinMsg!!.contains("99999"))
        assertEquals(ApiErrorText.opFailed(99999), coinMsg)

        val tripleMsg = CoinActionError.tripleMessage(-999)
        assertNotNull(tripleMsg)
        assertTrue(tripleMsg!!.contains("-999"))
        assertEquals(ApiErrorText.opFailed(-999), tripleMsg)
    }
}
