package com.RobinNotBad.BiliClient.ui.widget

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class CrownScrollStreamTest {
    @Test fun limitCountsUtf8AndKeepsWholeLinesWithoutStop() {
        val stream = CrownScrollStream(0, 0, maxBytes = 512)
        repeat(6) { stream.offer { "{\"target\":\"${"冠".repeat(48)}\"}" } }
        val file = StringWriter()
        assertEquals(CrownScrollStream.End.LIMIT, stream.writeTo(file, "{}").reason)
        val lines = file.toString().trimEnd().lines().map(::JSONObject)
        assertEquals(3, lines.size)
        assertEquals(1, lines.last().getInt("records"))
        assertTrue(file.toString().toByteArray().size <= 512)
    }

    @Test fun fullQueueCanStopAndDrainsInOrder() {
        val stream = CrownScrollStream(300L, 500L, capacity = 2)
        stream.offer { "{\"type\":\"sample\"}" }
        stream.movement(340, "A", "list", -1, 11, null, null)
        stream.offer { error("满队列不能在输入线程序列化") }
        stream.finish(CrownScrollStream.End.BACKGROUND)
        stream.finish(CrownScrollStream.End.MANUAL)
        stream.offer { error("已结束") }
        val file = StringWriter()
        val result = stream.writeTo(file, "{}")
        assertEquals(CrownScrollStream.Result(CrownScrollStream.End.BACKGROUND, 1), result)
        val lines = file.toString().trimEnd().lines().map(::JSONObject)
        assertEquals("sample", lines[1].getString("type"))
        assertEquals(540, lines[2].getInt("eventWallMs"))
        assertEquals(-1, lines[2].getInt("dx"))
        assertTrue(lines[2].isNull("x"))
        assertEquals(2, lines[3].getInt("records"))
    }

    @Test fun emptyCaptureStillWritesSummary() {
        val stream = CrownScrollStream(0, 0)
        stream.finish(CrownScrollStream.End.MANUAL)
        val file = StringWriter()
        stream.writeTo(file, "{}")
        assertEquals(0, JSONObject(file.toString().lines()[1]).getInt("records"))
    }
}
