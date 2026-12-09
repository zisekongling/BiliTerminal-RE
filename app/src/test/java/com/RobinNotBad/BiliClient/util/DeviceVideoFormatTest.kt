package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * DeviceVideoFormat 的边界用例（反馈 #485）。
 *
 * 列表行的「时长 · 大小 · 修改时间」看着简单，但 0 秒 / 刚好一分钟 / 刚好一小时 /
 * 带扩展名的标题这几个点只能靠断言发现写错。
 */
class DeviceVideoFormatTest {

    @Test
    fun duration_unknownReturnsEmpty() {
        assertEquals("", DeviceVideoFormat.duration(0))
        assertEquals("", DeviceVideoFormat.duration(-1))
    }

    @Test
    fun duration_underOneMinute() {
        assertEquals("0:59", DeviceVideoFormat.duration(59_000))
        assertEquals("0:05", DeviceVideoFormat.duration(5_400))
    }

    @Test
    fun duration_overOneMinute() {
        assertEquals("1:01", DeviceVideoFormat.duration(61_000))
        assertEquals("59:59", DeviceVideoFormat.duration(59 * 60_000L + 59_000L))
    }

    @Test
    fun duration_overOneHour() {
        assertEquals("1:00:00", DeviceVideoFormat.duration(3_600_000))
        assertEquals("1:01:01", DeviceVideoFormat.duration(3_600_000 + 61_000L))
    }

    @Test
    fun title_stripsExtension() {
        assertEquals("风景", DeviceVideoFormat.title("风景.mp4"))
        assertEquals("a.b", DeviceVideoFormat.title("a.b.mkv"))
    }

    @Test
    fun title_keepsNameWithoutExtension() {
        assertEquals("noext", DeviceVideoFormat.title("noext"))
        assertEquals(".nomedia", DeviceVideoFormat.title(".nomedia"))
    }

    @Test
    fun title_blankReturnsEmpty() {
        assertEquals("", DeviceVideoFormat.title(null))
        assertEquals("", DeviceVideoFormat.title("   "))
    }

    @Test
    fun date_unknownReturnsEmpty() {
        assertEquals("", DeviceVideoFormat.date(0))
        assertEquals("", DeviceVideoFormat.date(-1))
    }

    @Test
    fun date_formatsAsYmd() {
        // 时区无关：只断言形如 2023-11-14 的日期串
        val text = DeviceVideoFormat.date(1_700_000_000_000)
        assertEquals(10, text.length)
        assertEquals(true, text.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }
}
