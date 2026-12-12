package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发彩色弹幕的颜色表与落盘规则（[DanmakuSendColorPolicy]）。
 *
 * 钉两件事：**存档里任何乱七八糟的值都会回落到白色**（不然会发出一条服务端不认的颜色），
 * 以及**渐变彩色在请求 / 本地回显里各自的颜色口径**（请求固定白色 + `colorful=60001`）。
 */
class DanmakuSendColorPolicyTest {

    @Test
    fun 标准色表包含白色且不重复() {
        assertTrue(DanmakuSendColorPolicy.DEFAULT_COLOR in DanmakuSendColorPolicy.VIDEO_COLORS)
        assertEquals(
            "颜色表不许有重复项（界面会出现两个一样的色块）",
            DanmakuSendColorPolicy.VIDEO_COLORS.size,
            DanmakuSendColorPolicy.VIDEO_COLORS.toSet().size
        )
        assertEquals(0xFFFFFF, DanmakuSendColorPolicy.VIDEO_COLORS.first())
    }

    @Test
    fun 存档颜色非法时回落白色() {
        assertEquals(DanmakuSendColorPolicy.DEFAULT_COLOR, DanmakuSendColorPolicy.sanitize(0))
        assertEquals(DanmakuSendColorPolicy.DEFAULT_COLOR, DanmakuSendColorPolicy.sanitize(-1))
        assertEquals(
            DanmakuSendColorPolicy.DEFAULT_COLOR,
            DanmakuSendColorPolicy.sanitize(0x123456)
        )
        // 标准色原样保留（含 alpha 位，会被掩掉）
        assertEquals(0xFE0302, DanmakuSendColorPolicy.sanitize(0xFE0302))
        assertEquals(0xFE0302, DanmakuSendColorPolicy.sanitize(0xFFFE0302.toInt()))
    }

    @Test
    fun 判断是否标准色() {
        assertTrue(DanmakuSendColorPolicy.isStandard(0x00CD00))
        assertFalse(DanmakuSendColorPolicy.isStandard(0x123456))
    }

    @Test
    fun 渐变彩色的请求与回显各走各的颜色() {
        // 请求：color 固定白色（真正的渐变由 colorful=60001 决定）
        assertEquals(
            DanmakuSendColorPolicy.DEFAULT_COLOR,
            DanmakuSendColorPolicy.requestColor(0x00CD00, colorful = true)
        )
        // 回显：渐变只画白色，不假装自己是渐变
        assertEquals(
            DanmakuSendColorPolicy.GRADIENT_ECHO_COLOR,
            DanmakuSendColorPolicy.echoColor(0x00CD00, colorful = true)
        )
        // 普通彩色：请求与回显都用选中的颜色
        assertEquals(0x00CD00, DanmakuSendColorPolicy.requestColor(0x00CD00, colorful = false))
        assertEquals(0x00CD00, DanmakuSendColorPolicy.echoColor(0x00CD00, colorful = false))
        // 非标准色在普通路径上也会回落白色
        assertEquals(
            DanmakuSendColorPolicy.DEFAULT_COLOR,
            DanmakuSendColorPolicy.requestColor(0x123456, colorful = false)
        )
    }
}
