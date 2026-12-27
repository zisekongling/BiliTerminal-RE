package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaRangeTest {
    @Test fun 单段开闭区间严格解析且无溢出() {
        assertEquals(MediaRange(0, null), MediaRange.parse(null))
        assertEquals(MediaRange(5, null), MediaRange.parse("bytes=5-"))
        assertEquals(MediaRange(4, 5), MediaRange.parse("BYTES=4-5"))
        for (bad in listOf("bytes=-2", "bytes=6-5", "bytes=0-1,3-5", "bytes=9223372036854775808-")) {
            assertNull(MediaRange.parse(bad))
        }
    }

    @Test fun 首片和续传都要求偏移长度与文件边界匹配() {
        val range = "bytes 8-15/20"
        assertEquals(20L, MediaRange.responseTotal(range, 8, 8))
        assertEquals(20L, MediaRange.responseTotal(range, 8, -1))
        assertNull(MediaRange.responseTotal(range, 0, 8))
        assertNull(MediaRange.responseTotal(range, 8, 7))
        assertNull(MediaRange.responseTotal("bytes 8-20/20", 8, -1))
        assertNull(MediaRange.responseTotal("bytes 8-15/20 unknown", 8, 8))
    }
}
