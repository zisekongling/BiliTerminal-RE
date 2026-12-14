package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [BvidCodec] 的单测：核对 `bilibili-API/docs/misc/bvid_desc.md` 里的参考样例与边界输入。
 */
class BvidCodecTest {

    @Test
    fun av2bv_matchesOfficialExamples() {
        // 来自 bilibili-API/docs/misc/bvid_desc.md 的官方示例
        assertEquals("BV1L9Uoa9EUx", BvidCodec.av2bv(111298867365120L))
        assertEquals("BV17x411w7KC", BvidCodec.av2bv(170001L))
    }

    @Test
    fun bv2av_matchesOfficialExamples() {
        assertEquals(111298867365120L, BvidCodec.bv2av("BV1L9Uoa9EUx"))
        assertEquals(170001L, BvidCodec.bv2av("BV17x411w7KC"))
    }

    @Test
    fun roundTrip_preservesVariousAids() {
        val samples = longArrayOf(1L, 2L, 7L, 170001L, 88888888L, 111298867365120L)
        for (aid in samples) {
            val bvid = BvidCodec.av2bv(aid)
            assertEquals(12, bvid.length)
            assertEquals(aid, BvidCodec.bv2av(bvid))
        }
    }

    @Test
    fun invalidInputs_returnEmptyOrZero() {
        assertEquals("", BvidCodec.av2bv(0L))
        assertEquals("", BvidCodec.av2bv(-1L))
        assertEquals("", BvidCodec.av2bv(1L shl 51))
        assertEquals(0L, BvidCodec.bv2av(null))
        assertEquals(0L, BvidCodec.bv2av(""))
        assertEquals(0L, BvidCodec.bv2av("AV170001"))
        assertEquals(0L, BvidCodec.bv2av("BV1short"))
        assertEquals(0L, BvidCodec.bv2av("BV1000000000")) // '0' 不在 base58 码表内
    }
}
