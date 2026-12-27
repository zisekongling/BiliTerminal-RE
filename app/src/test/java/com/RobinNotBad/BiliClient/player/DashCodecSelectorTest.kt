package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.player.DashCodecSelector.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashCodecSelectorTest {
    private val vendor = Candidate("vendor", supports60 = true, measuredMin = 90.0)
    private val fast = Candidate("fast", supports60 = true, measuredMin = 125.0)

    @Test fun 按实际尺寸比较报告的性能并保留同分默认项() {
        assertEquals("fast", DashCodecSelector.choose("vendor", listOf(vendor, fast)))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(fast.copy(measuredMin = 90.0), vendor)))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(vendor, fast.copy(supports60 = false))))
    }

    @Test fun 能力表缺失或无法核对默认项时保留原选择() {
        assertEquals("vendor", DashCodecSelector.choose("vendor", emptyList()))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(fast)))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(vendor.copy(measuredMin = null), fast)))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(vendor, fast.copy(measuredMin = null))))
    }

    @Test fun 缺省或明确不支持当前尺寸时只允许合格硬解() {
        val slow = vendor.copy(supports60 = false, measuredMin = null)
        assertNull(DashCodecSelector.choose(null, listOf(slow)))
        assertEquals("vendor", DashCodecSelector.choose("vendor", listOf(slow)))
        assertEquals("fast", DashCodecSelector.choose(null, listOf(slow, fast)))
        assertEquals("fast", DashCodecSelector.choose("vendor", listOf(slow, fast)))
    }
}
