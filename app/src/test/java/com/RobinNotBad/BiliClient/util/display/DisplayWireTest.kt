package com.RobinNotBad.BiliClient.util.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 线上协议层的容错单测：上传响应按 body 的 `code` 判、预设响应任何形态都不许抛异常。
 */
class DisplayWireTest {

    // ==================== 上传响应 ====================

    @Test
    fun 成功响应带sampleId与duplicate() {
        val outcome = DisplayWire.parseUpload(
            "{\"code\":0,\"msg\":\"\",\"sampleId\":\"6f1c\",\"duplicate\":false}"
        )
        assertTrue(outcome.ok)
        assertEquals(DisplayWire.CODE_OK, outcome.code)
        assertEquals("6f1c", outcome.sampleId)
        assertFalse(outcome.duplicate)
        assertFalse(outcome.retryable)
    }

    @Test
    fun 幂等命中不算失败() {
        val outcome = DisplayWire.parseUpload("{\"code\":0,\"msg\":\"\",\"sampleId\":\"6f1c\",\"duplicate\":true}")
        assertTrue(outcome.ok)
        assertTrue(outcome.duplicate)
    }

    @Test
    fun 字段非法不重试() {
        val outcome = DisplayWire.parseUpload("{\"code\":400,\"msg\":\"bounds 非法\"}")
        assertFalse(outcome.ok)
        assertEquals(400, outcome.code)
        assertFalse("400 重试多少次都一样", outcome.retryable)
        assertEquals("bounds 非法", outcome.message)
    }

    @Test
    fun 体积超限不重试() {
        val outcome = DisplayWire.parseUpload("{\"code\":413,\"msg\":\"\"}")
        assertFalse(outcome.ok)
        assertEquals(413, outcome.code)
        assertFalse(outcome.retryable)
        assertTrue(outcome.message.isNotBlank())
    }

    @Test
    fun 被限流要重试() {
        val outcome = DisplayWire.parseUpload("{\"code\":429,\"msg\":\"too many\"}")
        assertFalse(outcome.ok)
        assertEquals(429, outcome.code)
        assertTrue(outcome.retryable)
    }

    @Test
    fun 空响应与坏JSON都按可重试处理() {
        assertTrue(DisplayWire.parseUpload(null).retryable)
        assertTrue(DisplayWire.parseUpload("").retryable)
        assertTrue(DisplayWire.parseUpload("   ").retryable)
        val bad = DisplayWire.parseUpload("<html>502</html>")
        assertFalse(bad.ok)
        assertTrue(bad.retryable)
        assertTrue(bad.message.contains("JSON"))
    }

    @Test
    fun 未知code不丢数据() {
        val outcome = DisplayWire.parseUpload("{\"code\":-1,\"msg\":\"服务未部署\"}")
        assertFalse(outcome.ok)
        assertTrue(outcome.retryable)
        assertEquals("服务未部署", outcome.message)
    }

    @Test
    fun 缺code字段按可重试处理() {
        val outcome = DisplayWire.parseUpload("{\"msg\":\"hello\"}")
        assertFalse(outcome.ok)
        assertTrue(outcome.retryable)
        assertNull(outcome.sampleId)
    }

    // ==================== 预设响应 ====================

    @Test
    fun 本阶段固定返回不可用() {
        val result = DisplayWire.parsePresets(
            "{\"code\":0,\"msg\":\"\",\"schemaVersion\":1,\"available\":false,\"presets\":[]}"
        )
        assertFalse(result.available)
        assertTrue(result.presets.isEmpty())
    }

    @Test
    fun 空数组不算错() {
        val result = DisplayWire.parsePresets("{\"code\":0,\"available\":true,\"presets\":[]}")
        assertTrue(result.available)
        assertTrue(result.presets.isEmpty())
    }

    @Test
    fun 坏JSON与空响应都不抛异常() {
        assertFalse(DisplayWire.parsePresets("这不是 JSON").available)
        assertFalse(DisplayWire.parsePresets(null).available)
        assertFalse(DisplayWire.parsePresets("").available)
        assertFalse(DisplayWire.parsePresets("[]").available)
        assertFalse(DisplayWire.parsePresets("{\"code\":500}").available)
    }

    @Test
    fun presets不是数组时不抛异常() {
        val result = DisplayWire.parsePresets("{\"code\":0,\"available\":true,\"presets\":{}}")
        assertFalse(result.available)
        assertTrue(result.presets.isEmpty())
        assertTrue(result.note.isNotBlank())
    }

    @Test
    fun 元素缺字段时跳过而不是崩() {
        val body = "{\"code\":0,\"available\":true,\"presets\":[" +
            "{\"shape\":\"circle\"}," +
            "{\"shape\":\"circle\",\"bounds\":{\"left\":6,\"top\":3,\"right\":6,\"bottom\":9},\"radii\":[0,0,0]}," +
            "{\"shape\":\"circle\",\"bounds\":{\"left\":6,\"top\":3,\"right\":6,\"bottom\":9},\"radii\":[0,0,0,0]," +
            "\"brand\":\"HUAWEI\",\"model\":\"Watch GT 4\",\"sdkInt\":30}," +
            "42" +
            "]}"
        val result = DisplayWire.parsePresets(body)
        assertTrue(result.available)
        assertEquals(1, result.presets.size)
        val preset = result.presets.first()
        assertEquals("circle", preset.shape)
        assertEquals(6, preset.bounds.left)
        assertEquals(9, preset.bounds.bottom)
        assertEquals(listOf(0, 0, 0, 0), preset.radii)
        assertEquals("HUAWEI", preset.brand)
        assertEquals(30, preset.sdkInt)
    }

    @Test
    fun 形状不在允许列表里的元素被跳过() {
        val body = "{\"code\":0,\"available\":true,\"presets\":[" +
            "{\"shape\":\"triangle\",\"bounds\":{\"left\":0,\"top\":0,\"right\":0,\"bottom\":0},\"radii\":[0,0,0,0]}]}"
        val result = DisplayWire.parsePresets(body)
        assertTrue(result.presets.isEmpty())
    }
}
