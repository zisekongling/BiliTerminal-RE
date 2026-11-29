package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 反馈 #287 的纯逻辑边界：输入解析、两位小数归一、区间钳制、最近档位。
 */
class PlayerSpeedPolicyTest {

    private val presets = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f)

    @Test
    fun parsesPlainNumber() {
        assertEquals(1.37f, PlayerSpeedPolicy.parse("1.37")!!, 0.0001f)
        assertEquals(2f, PlayerSpeedPolicy.parse(" 2 ")!!, 0.0001f)
        assertEquals(0.25f, PlayerSpeedPolicy.parse("0.25")!!, 0.0001f)
    }

    @Test
    fun parsesSuffixX() {
        assertEquals(1.5f, PlayerSpeedPolicy.parse("1.5x")!!, 0.0001f)
        assertEquals(1.5f, PlayerSpeedPolicy.parse("1.5X")!!, 0.0001f)
        assertEquals(1.5f, PlayerSpeedPolicy.parse("1.5×")!!, 0.0001f)
        assertEquals(1.5f, PlayerSpeedPolicy.parse("x1.5")!!, 0.0001f)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(PlayerSpeedPolicy.parse(null))
        assertNull(PlayerSpeedPolicy.parse(""))
        assertNull(PlayerSpeedPolicy.parse("   "))
        assertNull(PlayerSpeedPolicy.parse("abc"))
        assertNull(PlayerSpeedPolicy.parse("x"))
    }

    @Test
    fun roundsToTwoDecimalsSoLabelMatchesReality() {
        assertEquals(1.38f, PlayerSpeedPolicy.clamp(1.375f), 0.0001f)
        assertEquals("x 1.38", PlayerSpeedPolicy.label(1.375f))
    }

    @Test
    fun clampsIntoAllowedRange() {
        assertEquals(PlayerSpeedPolicy.MAX_SPEED, PlayerSpeedPolicy.clamp(9f), 0.0001f)
        assertEquals(PlayerSpeedPolicy.MIN_SPEED, PlayerSpeedPolicy.clamp(0.01f), 0.0001f)
        assertEquals(2.5f, PlayerSpeedPolicy.clamp(2.5f), 0.0001f)
    }

    @Test
    fun dirtyValuesFallBackToOne() {
        assertEquals(1f, PlayerSpeedPolicy.clamp(Float.NaN), 0.0001f)
        assertEquals(1f, PlayerSpeedPolicy.clamp(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun labelsMatchOldPresetTexts() {
        assertEquals("x 0.5", PlayerSpeedPolicy.label(0.5f))
        assertEquals("x 0.75", PlayerSpeedPolicy.label(0.75f))
        assertEquals("x 1.0", PlayerSpeedPolicy.label(1.0f))
        assertEquals("x 1.25", PlayerSpeedPolicy.label(1.25f))
        assertEquals("x 1.5", PlayerSpeedPolicy.label(1.5f))
        assertEquals("x 1.75", PlayerSpeedPolicy.label(1.75f))
        assertEquals("x 2.0", PlayerSpeedPolicy.label(2.0f))
        assertEquals("x 3.0", PlayerSpeedPolicy.label(3.0f))
    }

    @Test
    fun inputTextHasNoPrefix() {
        assertEquals("1.37", PlayerSpeedPolicy.inputText(1.37f))
        assertEquals("2.0", PlayerSpeedPolicy.inputText(2f))
    }

    @Test
    fun nearestIndexPicksClosestPreset() {
        assertEquals(3, PlayerSpeedPolicy.nearestIndex(1.37f, presets))
        assertEquals(3, PlayerSpeedPolicy.nearestIndex(1.25f, presets))
        assertEquals(0, PlayerSpeedPolicy.nearestIndex(0.25f, presets))
        assertEquals(7, PlayerSpeedPolicy.nearestIndex(4.0f, presets))
        assertEquals(2, PlayerSpeedPolicy.nearestIndex(1.0f, presets))
    }
}