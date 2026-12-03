package com.RobinNotBad.BiliClient.service.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Range 组装规则的单测。
 *
 * 这几种写法是 26.12.03 对着两条真实 CDN 线路逐条试出来的（见 DownloadRangeSpec 的类注释）：
 * 不带 Range、`bytes=0-`、上界超过文件末尾都会被拒，只有上界 ≤ 总长-1 才给数据。
 * 所以「上界必须写死成总长-1」这条性质必须锁死，改坏了下载会整片失败。
 */
class DownloadRangeSpecTest {

    @Test
    fun `从头下载时上界写死成文件末尾`() {
        assertEquals("bytes=0-99", DownloadRangeSpec.headerFor(0L, 100L))
        assertEquals("bytes=0-57623098", DownloadRangeSpec.headerFor(0L, 57623099L))
    }

    @Test
    fun `续传时起点是已有长度、上界仍是文件末尾`() {
        assertEquals("bytes=1024-57623098", DownloadRangeSpec.headerFor(1024L, 57623099L))
        assertEquals("bytes=99-99", DownloadRangeSpec.headerFor(99L, 100L))
    }

    @Test
    fun `负数起点按 0 处理`() {
        assertEquals("bytes=0-99", DownloadRangeSpec.headerFor(-5L, 100L))
    }

    @Test
    fun `起点越过末尾时不给可用的头`() {
        assertNull(DownloadRangeSpec.headerFor(100L, 100L))
        assertNull(DownloadRangeSpec.headerFor(120L, 100L))
    }

    @Test
    fun `总长未知时从头下载不带 Range、续传退化成开区间`() {
        assertNull(DownloadRangeSpec.headerFor(0L, -1L))
        assertNull(DownloadRangeSpec.headerFor(0L, 0L))
        assertEquals("bytes=1024-", DownloadRangeSpec.headerFor(1024L, -1L))
    }
}