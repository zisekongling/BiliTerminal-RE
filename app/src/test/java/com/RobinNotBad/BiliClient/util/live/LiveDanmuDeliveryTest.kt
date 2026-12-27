package com.RobinNotBad.BiliClient.util.live

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.DeflaterOutputStream
import org.junit.Assert.*
import org.junit.Test

class LiveDanmuDeliveryTest {
    private fun frame(op: Int, body: ByteArray, version: Int = 0, header: Int = 16) =
        ByteBuffer.allocate(header + body.size).apply {
            putInt(capacity()); putShort(header.toShort()); putShort(version.toShort()); putInt(op); putInt(1)
            position(header); put(body)
        }.array()
    private val notice = frame(5, """{"cmd":"NOTICE_MSG","msg_common":"test"}""".toByteArray(), header=20)
    private val heartbeat = frame(3, ByteArray(4), version=1)
    private fun compressed(bytes: ByteArray): ByteArray {
        val sink = ByteArrayOutputStream()
        DeflaterOutputStream(sink).use { it.write(bytes) }
        return frame(5, sink.toByteArray(), 2)
    }
    private fun ops(bytes: ByteArray): List<Int> = mutableListOf<Int>().apply {
        LiveDanmuFrames.read(bytes) { op, _ -> add(op) }
    }
    @Test fun heartbeatThenTwoEventsShareOneCallback() {
        assertEquals(listOf(3,5,5), ops(heartbeat + notice + notice))
        assertEquals(listOf(3,5,5,3), ops(compressed(heartbeat + notice) + compressed(notice) + heartbeat))
    }
    @Test fun handlesBadPacketWithoutReadingHeaderOutsideBuffer() {
        assertEquals(emptyList<Int>(), ops(ByteArray(11)))
        val bad = notice.copyOf().apply { ByteBuffer.wrap(this).putInt(Int.MAX_VALUE) }
        assertEquals(listOf(3), ops(heartbeat + bad))
        assertEquals(listOf(5), ops(frame(5, byteArrayOf(1,2,3),2) + notice))
        assertEquals(emptyList<Int>(), ops(frame(3, byteArrayOf(1)) + frame(5, ByteArray(65537))))
    }
    @Test fun compressedAndNestedDataAreBounded() {
        assertEquals(emptyList<Int>(), ops(compressed(ByteArray(LiveDanmuFrames.LIMIT+1))))
        assertEquals(listOf(5), ops(compressed(compressed(notice))))
        assertEquals(emptyList<Int>(), ops(compressed(compressed(compressed(notice)))))
    }
    @Test fun switchingRoomResetsRetryBudgetAndRejectsOldDisconnect() {
        val session = LiveDanmuSession()
        var token = session.start(15)!!
        repeat(4) { token = session.failed(token)!!.token }
        assertNull(session.failed(token))
        val active = session.start(16)!!
        assertNull(session.failed(token))
        assertTrue(session.current(active))
        assertEquals(1500L, session.failed(active)!!.delayMs)
    }

    @Test fun repeatedRetriesBoundedWithFreshGeneration() {
        val session=LiveDanmuSession()
        var id=session.start(15)!!
        assertNull(session.start(15))
        for (delay in listOf(1500L,3000L,6000L,12000L)) {
            val next=session.failed(id)!!
            assertNull(session.failed(id))
            assertEquals(delay,next.delayMs)
            id=next.token
        }
        assertNull(session.failed(id))
        assertNull(session.start(15))
    }
    @Test fun leaveDuringRetryOrChangeRoomsInvalidatesLateCallbacks() {
        val session=LiveDanmuSession()
        val previous=session.start(15)!!
        val pending=session.failed(previous)!!
        session.stop()
        assertFalse(session.current(pending.token))
        val next=session.start(15)!!
        assertFalse(session.current(previous))
        session.start(16)
        assertNull(session.failed(next))
    }
}
