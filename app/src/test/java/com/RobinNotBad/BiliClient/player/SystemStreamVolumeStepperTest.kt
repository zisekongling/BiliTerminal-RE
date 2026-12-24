package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 听歌页「音量键 / ± 按钮改调系统媒体音量」（控制台反馈 #688）的纯逻辑：
 * 一按一档、边界不绕回、写入被 ROM 静默吞掉或抛异常时钉回软件音量、重置后再给机会。
 * 不碰 Android，真机上的 AudioManager 行为仍要装机验收。
 */
class SystemStreamVolumeStepperTest {

    /** 模拟 STREAM_MUSIC：可设「静默吞写入」（如勿扰策略生效时）或「写入抛异常」。 */
    private class FakeStream(var max: Int = 15, var current: Int = 4) {
        var writes = 0
        var swallowed = false
        var throwsOnWrite = false

        val stepper = SystemStreamVolumeStepper(
            readMax = { max },
            readCurrent = { current },
            write = { target ->
                writes++
                if (throwsOnWrite) throw SecurityException("模拟 ROM 拒绝改系统音量")
                if (!swallowed) current = target
            }
        )
    }

    @Test
    fun 加一档写系统媒体音量并回显百分比() {
        val s = FakeStream(max = 15, current = 4)
        // 4 -> 5 / 15 = 33%
        assertEquals(33, s.stepper.step(true))
        assertEquals(5, s.current)
        assertEquals(1, s.writes)
        assertFalse(s.stepper.blocked)
    }

    @Test
    fun 减一档写系统媒体音量并回显百分比() {
        val s = FakeStream(max = 15, current = 4)
        // 4 -> 3 / 15 = 20%
        assertEquals(20, s.stepper.step(false))
        assertEquals(3, s.current)
        assertEquals(1, s.writes)
    }

    @Test
    fun 到顶不再写也不绕回静音() {
        val s = FakeStream(max = 15, current = 15)
        assertEquals(100, s.stepper.step(true))
        assertEquals(15, s.current)
        assertEquals(0, s.writes)
        assertFalse(s.stepper.blocked)
    }

    @Test
    fun 到底不再写也不绕回最大() {
        val s = FakeStream(max = 15, current = 0)
        assertEquals(0, s.stepper.step(false))
        assertEquals(0, s.current)
        assertEquals(0, s.writes)
        assertFalse(s.stepper.blocked)
    }

    @Test
    fun 写入被静默吞掉时返回空并钉回软件音量() {
        val s = FakeStream(max = 15, current = 5)
        s.swallowed = true

        assertNull(s.stepper.step(true))
        assertTrue(s.stepper.blocked)
        assertEquals(5, s.current)
        assertEquals(1, s.writes)

        // 被吞后本页后续按键不再反复试探系统音量（交给调用方走软件音量）
        s.swallowed = false
        assertNull(s.stepper.step(true))
        assertEquals(5, s.current)
        assertEquals(1, s.writes)
    }

    @Test
    fun 写入抛异常同样按被吞处理() {
        val s = FakeStream(max = 15, current = 5)
        s.throwsOnWrite = true

        assertNull(s.stepper.step(false))
        assertTrue(s.stepper.blocked)
        assertEquals(5, s.current)
    }

    @Test
    fun 重置后重新允许试探系统音量() {
        val s = FakeStream(max = 15, current = 5)
        s.swallowed = true
        assertNull(s.stepper.step(true))
        assertTrue(s.stepper.blocked)

        s.swallowed = false
        s.stepper.reset()
        // 5 -> 6 / 15 = 40%
        assertEquals(40, s.stepper.step(true))
        assertEquals(6, s.current)
        assertEquals(2, s.writes)
        assertFalse(s.stepper.blocked)
    }

    @Test
    fun 系统档位非法时钉回软件音量且不写() {
        val s = FakeStream(max = 0, current = 3)
        assertNull(s.stepper.step(true))
        assertTrue(s.stepper.blocked)
        assertEquals(0, s.writes)
    }

    @Test
    fun 读回值与目标不符按被吞处理() {
        // 某些 ROM 会把写入夹到别的档位（如只允许偶数档）：读回 != 目标同样不可信
        var current = 8
        val writes = intArrayOf(0)
        val stepper = SystemStreamVolumeStepper(
            readMax = { 15 },
            readCurrent = { current },
            write = {
                writes[0]++
                current = 7
            }
        )
        assertNull(stepper.step(true))
        assertTrue(stepper.blocked)
        assertEquals(1, writes[0])
    }

    @Test
    fun 读最大档异常时不写且保留上次确认值() {
        var throwOnMax = false
        var current = 2
        var writes = 0
        val stepper = SystemStreamVolumeStepper(
            readMax = { if (throwOnMax) throw IllegalStateException("Binder died") else 5 },
            readCurrent = { current },
            write = { writes++; current = it },
        )
        assertEquals(60, stepper.step(true))
        throwOnMax = true
        assertNull(stepper.step(true))
        assertEquals(60, stepper.lastConfirmedPercent)
        assertTrue(stepper.blocked)
        assertFalse(stepper.unconfirmedWrite)
        assertEquals(1, writes)
        // 页面恢复后重新从系统读取，不用旧值猜测系统的新档位。
        throwOnMax = false
        current = 1
        stepper.reset()
        assertEquals(40, stepper.step(true))
    }

    @Test
    fun 首次读当前档异常不是静音且不写() {
        var writes = 0
        val stepper = SystemStreamVolumeStepper(
            readMax = { 5 },
            readCurrent = { throw SecurityException("Media service unavailable") },
            write = { writes++ },
        )
        assertNull(stepper.step(true))
        assertNull(stepper.lastConfirmedPercent)
        assertTrue(stepper.blocked)
        assertFalse(stepper.unconfirmedWrite)
        assertEquals(0, writes)
    }

    @Test
    fun 写入后读回失败不报目标档位也不重复写() {
        var current = 2
        var reads = 0
        var writes = 0
        val stepper = SystemStreamVolumeStepper(
            readMax = { 5 },
            readCurrent = { if (++reads == 2) throw IllegalStateException("Binder died") else current },
            write = { writes++; current = it },
        )
        assertNull(stepper.step(true))
        assertEquals(3, current) // 此次写入实际上成功，但调用方不能确认。
        assertEquals(40, stepper.lastConfirmedPercent)
        assertTrue(stepper.blocked)
        assertTrue(stepper.unconfirmedWrite) // 调用方须吞掉本次，避免再调一次软件增益。
        assertNull(stepper.step(true))
        assertFalse(stepper.unconfirmedWrite)
        assertEquals(1, writes)
        stepper.reset()
        assertEquals(80, stepper.step(true))
    }

    @Test
    fun 越界读数不作为可用档位() {
        var current = -1
        var reads = 0
        var writes = 0
        val stepper = SystemStreamVolumeStepper(
            readMax = { 5 },
            readCurrent = { reads++; current },
            write = { writes++; current = 6 },
        )
        assertNull(stepper.step(true))
        assertNull(stepper.lastConfirmedPercent)
        assertEquals(0, writes)
        stepper.reset()
        current = 2
        assertNull(stepper.step(true))
        assertEquals(40, stepper.lastConfirmedPercent)
        assertTrue(stepper.unconfirmedWrite)
        assertEquals(1, writes)
    }
}
