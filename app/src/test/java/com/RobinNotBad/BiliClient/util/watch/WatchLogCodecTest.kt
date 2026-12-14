package com.RobinNotBad.BiliClient.util.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地观看记录的 JSON 编解码。
 *
 * 盯的是「格式改坏就把用户历史读没」这类事故：解码必须永不抛、单条坏数据只丢它自己。
 */
class WatchLogCodecTest {

    private fun sample(
        atMs: Long = 1_700_000_000_000L,
        seconds: Long = 120L,
        duration: Long = 600L,
        upMid: Long = 42L,
        title: String = "标题",
        aid: Long = 7L,
        bvid: String = "BV1xx411c7mD",
        pgc: Boolean = false,
        finished: Boolean = false
    ) = WatchRecord(atMs, seconds, duration, upMid, title, aid, bvid, pgc, finished)

    @Test
    fun roundTrip_keepsEveryField() {
        val original = listOf(sample(), sample(atMs = 1_700_000_100_000L, pgc = true, finished = true))
        val decoded = WatchLogCodec.decode(WatchLogCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun emptyList_encodesToEmptyArrayAndDecodesBack() {
        assertEquals("[]", WatchLogCodec.encode(emptyList()))
        assertTrue(WatchLogCodec.decode("[]").isEmpty())
        assertTrue(WatchLogCodec.encode(null).let { WatchLogCodec.decode(it) }.isEmpty())
    }

    @Test
    fun nullOrBlank_returnsEmpty() {
        assertTrue(WatchLogCodec.decode(null).isEmpty())
        assertTrue(WatchLogCodec.decode("").isEmpty())
    }

    @Test
    fun badJson_returnsEmptyInsteadOfThrowing() {
        assertTrue(WatchLogCodec.decode("{not json").isEmpty())
        assertTrue(WatchLogCodec.decode("{\"a\":1}").isEmpty())
        assertTrue(WatchLogCodec.decode("123").isEmpty())
    }

    @Test
    fun recordWithoutTimestamp_isDropped() {
        val encoded = WatchLogCodec.encode(listOf(sample(atMs = 0L), sample(atMs = 1_700_000_000_000L)))
        val decoded = WatchLogCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(1_700_000_000_000L, decoded.first().atMs)
    }

    @Test
    fun negativeSeconds_areClampedToZero() {
        val raw = "[{\"t\":1700000000000,\"s\":-5,\"d\":-1,\"m\":1,\"n\":\"x\",\"a\":1,\"b\":\"\",\"p\":0,\"f\":0}]"
        val decoded = WatchLogCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals(0L, decoded.first().seconds)
        assertEquals(0L, decoded.first().durationSeconds)
        assertFalse(decoded.first().finished)
    }

    @Test
    fun singleCorruptEntry_doesNotDropTheRest() {
        // 第二条不是对象（数组里混了数字）：只丢它自己
        val raw = "[{\"t\":1700000000000,\"s\":60},42,{\"t\":1700000100000,\"s\":30}]"
        val decoded = WatchLogCodec.decode(raw)
        assertEquals(2, decoded.size)
        assertEquals(60L, decoded[0].seconds)
        assertEquals(30L, decoded[1].seconds)
    }

    @Test
    fun missingOptionalFields_fallBackToDefaults() {
        val decoded = WatchLogCodec.decode("[{\"t\":1700000000000}]")
        assertEquals(1, decoded.size)
        val record = decoded.first()
        assertEquals(0L, record.seconds)
        assertEquals("", record.title)
        assertEquals("", record.bvid)
        assertEquals(0L, record.upMid)
        assertFalse(record.pgc)
        assertTrue(record.identity.startsWith("t"))
    }
}
