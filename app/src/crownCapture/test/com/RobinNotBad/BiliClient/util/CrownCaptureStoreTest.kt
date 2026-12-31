package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * [CrownCaptureStore] 的纯 JVM 命名测试。
 *
 * 真实的 Context/MediaStore 写入属于设备运行时；这里把最容易在重试或自由模式改动时
 * 悄悄出错的文件名规则钉住，确保用户拿到的文件名可辨识且与实际返回值一致。
 */
class CrownCaptureStoreTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private val startWallMs = GregorianCalendar(utc).apply {
        set(2026, Calendar.DECEMBER, 30, 22, 48, 0)
        set(Calendar.MILLISECOND, 123)
    }.timeInMillis

    @Test
    fun 普通采集文件名包含本地开始时间和jsonl后缀() {
        assertEquals(
            "ReBili-Crown-20261230-224800-123.jsonl",
            CrownCaptureStore.fileNameFor(startWallMs, timeZone = utc)
        )
    }

    @Test
    fun 自由模式使用独立前缀() {
        assertEquals(
            "ReBili-Crown-Free-20261230-224800-123.jsonl",
            CrownCaptureStore.fileNameFor(startWallMs, free = true, timeZone = utc)
        )
    }

    @Test
    fun 同一毫秒重试使用可识别的碰撞后缀() {
        assertEquals(
            "ReBili-Crown-20261230-224800-123-2.jsonl",
            CrownCaptureStore.fileNameFor(startWallMs, collisionIndex = 2, timeZone = utc)
        )
        assertEquals(
            "ReBili-Crown-Free-20261230-224800-123-3.jsonl",
            CrownCaptureStore.fileNameFor(
                startWallMs,
                free = true,
                collisionIndex = 3,
                timeZone = utc
            )
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun 碰撞序号不能为负数() {
        CrownCaptureStore.fileNameFor(startWallMs, collisionIndex = -1, timeZone = utc)
    }
}
