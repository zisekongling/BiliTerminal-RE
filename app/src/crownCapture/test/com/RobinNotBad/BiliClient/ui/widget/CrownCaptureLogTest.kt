package com.RobinNotBad.BiliClient.ui.widget

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringWriter

/** CrownCaptureLog 的纯 JVM 结构与边界测试，不创建真机输入设备。 */
class CrownCaptureLogTest {

    @Test
    fun freeHeaderContainsDeviceAndCompleteAxisTableWithoutRoundPlan() {
        val header = JSONObject(CrownCaptureLog(1_000L, 2_000L).freeHeader())

        assertEquals("header", header.getString("type"))
        assertEquals("free", header.getString("mode"))
        assertEquals(1_000L, header.getLong("startUptimeMs"))
        assertEquals(2_000L, header.getLong("startWallMs"))
        assertFalse(header.has("roundPlan"))

        val device = header.getJSONObject("device")
        assertTrue(device.has("manufacturer"))
        assertTrue(device.has("brand"))
        assertTrue(device.has("model"))
        assertTrue(device.has("androidRelease"))
        assertTrue(device.has("androidSdk"))
        assertTrue(device.has("appVersionName"))
        assertTrue(device.has("appVersionCode"))
        assertFalse(device.has("deviceId"))
        assertFalse(device.has("descriptor"))

        val axes = header.getJSONArray("axisMap")
        assertEquals(64, axes.length())
        for (id in 0 until axes.length()) {
            val axis = axes.getJSONObject(id)
            assertEquals(id, axis.getInt("id"))
            assertTrue(axis.getString("name").isNotEmpty())
        }
    }

    @Test
    fun writeToAlwaysWritesAllThreeEmptyRoundSummariesAndKeepsWriterOpen() {
        val writer = StringWriter()
        CrownCaptureLog(100L, 1_000L).writeTo(writer)

        val lines = writer.toString().trimEnd('\n').split('\n')
        assertEquals(2, lines.size)
        val header = JSONObject(lines[0])
        assertEquals(3, header.getJSONArray("roundPlan").length())
        val summary = JSONObject(lines[1])
        assertEquals("summary", summary.getString("type"))
        assertEquals(0, summary.getInt("storedSamples"))
        assertEquals(0L, summary.getLong("truncatedSamples"))
        assertEquals(0L, summary.getLong("truncatedPointers"))
        val rounds = summary.getJSONArray("rounds")
        assertEquals(3, rounds.length())
        for (round in 0 until rounds.length()) {
            val item = rounds.getJSONObject(round)
            assertEquals(round + 1, item.getInt("round"))
            assertEquals(0, item.getInt("count"))
            assertTrue(item.getLong("durationMs") > 0L)
        }
        // writeTo 不能关闭调用方的流；StringWriter 仍可继续写。
        writer.write("ok")
        assertTrue(writer.toString().endsWith("ok"))
    }

    @Test
    fun planRoundAtUsesActualStartAndExclusiveEndBoundaries() {
        for (round in 1..3) {
            val start = CrownCapturePlan.startMs(round)
            val duration = CrownCapturePlan.durationMs(round)
            assertEquals(0, CrownCapturePlan.roundAt(start - 1L))
            assertEquals(round, CrownCapturePlan.roundAt(start))
            assertEquals(round, CrownCapturePlan.roundAt(start + duration - 1L))
            assertEquals(0, CrownCapturePlan.roundAt(start + duration))
        }
    }

    @Test
    fun inputGateKeepsRotaryAndScrollWheelButRejectsTouchKeyboardAndHover() {
        val scroll = 8 // MotionEvent.ACTION_SCROLL
        val move = 2 // MotionEvent.ACTION_MOVE
        val rotary = 0x00400000 // InputDevice.SOURCE_ROTARY_ENCODER
        val mouse = 0x00002002 // InputDevice.SOURCE_MOUSE
        val touchscreen = 0x00001002 // InputDevice.SOURCE_TOUCHSCREEN
        val touchpad = 0x00100008 // InputDevice.SOURCE_TOUCHPAD，含位置类别位
        val stylus = 0x00004002 // InputDevice.SOURCE_STYLUS
        val keyboard = 0x00000101 // InputDevice.SOURCE_KEYBOARD

        assertTrue(CrownCaptureLog.isAllowedSource(scroll, mouse))
        assertTrue(CrownCaptureLog.isAllowedSource(move, rotary))
        assertFalse(CrownCaptureLog.isAllowedSource(move, mouse))
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, touchscreen))
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, touchpad))
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, 0x00100000)) // 缺类别位
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, 0x00200000)) // 触控导航
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, rotary or touchscreen))
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, stylus))
        assertFalse(CrownCaptureLog.isAllowedSource(scroll, keyboard))
    }

    @Test
    fun unknownScrollSourceRemainsObservableButUnknownNonScrollDoesNot() {
        val unknownSource = 0x00008002
        assertTrue(CrownCaptureLog.isAllowedSource(8, unknownSource))
        assertFalse(CrownCaptureLog.isAllowedSource(2, unknownSource))
    }
}
