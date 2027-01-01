package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CrownTuning] 的纯 JVM 单测：默认值、分场景优先级、灵敏度限幅、
 * 异常基准兜底与编码器大轴值封顶、缩放方向与步进限幅。
 */
class CrownTuningTest {

    @Test
    fun defaultsMatchPublicBaselineAndManualCompat() {
        assertEquals(1f, CrownTuning.SCROLL_SCALE, 0.0001f)
        assertTrue(CrownTuning.DEFAULT_ROTATION_HAPTICS)
        assertTrue(CrownTuning.DEFAULT_AUTO_ENABLE)
        assertFalse(CrownTuning.DEFAULT_COMPAT)
        assertTrue(CrownTuning.DEFAULT_REVERSE_ZOOM)
        assertEquals(2f, CrownTuning.wheelMaxSteps(reading = false), 0.0001f)
        assertEquals(1f, CrownTuning.wheelMaxSteps(reading = true), 0.0001f)
    }

    @Test
    fun routingDefaultsOnWithoutHardwareEnumerationAndHonorsManualChoice() {
        val values = mutableMapOf<String, Boolean>()
        fun enabled() = CrownTuning.resolveEnabled { key, fallback -> values[key] ?: fallback }

        assertTrue(enabled())
        values[SettingsKeys.UI_ROTATORY_AUTO_ENABLE] = false
        assertFalse(enabled())
        values[SettingsKeys.UI_ROTATORY_ENABLE] = true
        assertTrue(enabled())
        values[SettingsKeys.UI_ROTATORY_AUTO_ENABLE] = true
        values[SettingsKeys.UI_ROTATORY_ENABLE] = false
        assertFalse(enabled())
    }

    @Test
    fun manualCompatDoesNotInheritAutomaticSelection() {
        assertFalse(SettingsKeys.UI_ROTATORY_COMPAT == "ui_rotatory_compat")
        assertFalse(CrownTuning.DEFAULT_COMPAT)
    }

    @Test
    fun sceneSelectionPrioritizesCommentOverDetail() {
        assertEquals(CrownTuning.Scene.COMMENT, CrownTuning.scene(comment = true, detail = true))
        assertEquals(CrownTuning.Scene.COMMENT, CrownTuning.scene(comment = true, detail = false))
        assertEquals(CrownTuning.Scene.DETAIL, CrownTuning.scene(comment = false, detail = true))
        assertEquals(CrownTuning.Scene.GENERAL, CrownTuning.scene(comment = false, detail = false))
    }

    @Test
    fun sceneResolutionFallsBackToLegacyThenSpeedFallback() {
        val values = mutableMapOf<String, Float>(
            SettingsKeys.UI_ROTATORY_LIST to 1.6f
        )
        fun read(key: String, fallback: Float) = values[key] ?: fallback

        assertEquals(1.6f, CrownTuning.resolve(CrownTuning.Scene.COMMENT, ::read, 1.3f), 0.0001f)
        assertEquals(1.6f, CrownTuning.resolve(CrownTuning.Scene.GENERAL, ::read, 1.3f), 0.0001f)
        assertEquals(1.3f, CrownTuning.resolve(CrownTuning.Scene.DETAIL, ::read, 1.3f), 0.0001f)

        values[SettingsKeys.UI_ROTATORY_COMMENT] = 2.4f
        assertEquals(2.4f, CrownTuning.resolve(CrownTuning.Scene.COMMENT, ::read, 1.3f), 0.0001f)
    }

    @Test
    fun clampSensitivityPreservesZeroAndBoundsPositiveValues() {
        assertEquals(0f, CrownTuning.clampSensitivity(0f), 0.0001f)
        assertEquals(0f, CrownTuning.clampSensitivity(-3f), 0.0001f)
        assertEquals(1f, CrownTuning.clampSensitivity(Float.NaN), 0.0001f)
        assertEquals(1f, CrownTuning.clampSensitivity(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0.2f, CrownTuning.clampSensitivity(0.05f), 0.0001f)
        assertEquals(8f, CrownTuning.clampSensitivity(700f), 0.0001f)
        assertEquals(2.5f, CrownTuning.clampSensitivity(2.5f), 0.0001f)
    }

    @Test
    fun scrollFactorRescuesOnlyAbnormalRoms() {
        assertTrue(CrownTuning.isAbnormalScrollFactor(1f))
        assertTrue(CrownTuning.isAbnormalScrollFactor(0f))
        assertTrue(CrownTuning.isAbnormalScrollFactor(Float.NaN))
        assertFalse(CrownTuning.isAbnormalScrollFactor(8f))
        assertFalse(CrownTuning.isAbnormalScrollFactor(128f))

        // OPPO Watch 4 Pro: factorRaw=1px, density=2.0 -> 兜底 64dp*2 = 128px
        assertEquals(128f, CrownTuning.scrollFactor(1f, 2f), 0.0001f)
        assertEquals(128f, CrownTuning.scrollFactor(0f, 2f), 0.0001f)
        assertEquals(128f, CrownTuning.scrollFactor(Float.NaN, 2f), 0.0001f)
        // 正常基准 >= 8px 原值保留
        assertEquals(48f, CrownTuning.scrollFactor(48f, 2f), 0.0001f)
        assertEquals(160f, CrownTuning.scrollFactor(160f, 2f), 0.0001f)
    }

    @Test
    fun capAxisForAbnormalFactorPreventsJumpFullScreen() {
        // 异常基准（1px）下编码器大轴值也要按容器封顶，避免 16 * 128 = 2048px 跳满屏
        assertEquals(2f, CrownTuning.capAxisForAbnormalFactor(16f, 1f, reading = false), 0.0001f)
        assertEquals(-2f, CrownTuning.capAxisForAbnormalFactor(-32f, 1f, reading = false), 0.0001f)
        assertEquals(1f, CrownTuning.capAxisForAbnormalFactor(16f, 1f, reading = true), 0.0001f)
        assertEquals(-1f, CrownTuning.capAxisForAbnormalFactor(-16f, 1f, reading = true), 0.0001f)
        // 正常基准不封顶
        assertEquals(16f, CrownTuning.capAxisForAbnormalFactor(16f, 128f, reading = false), 0.0001f)
        assertEquals(-16f, CrownTuning.capAxisForAbnormalFactor(-16f, 64f, reading = true), 0.0001f)
    }

    @Test
    fun wheelCoarseAndZoomHelpersWork() {
        assertTrue(CrownTuning.isWheelCoarse(1f))
        assertTrue(CrownTuning.isWheelCoarse(-0.9f))
        assertFalse(CrownTuning.isWheelCoarse(0.5f))
        assertFalse(CrownTuning.isWheelCoarse(Float.NaN))

        assertEquals(-1.5f, CrownTuning.zoomAxis(1.5f, reverse = true), 0.0001f)
        assertEquals(1.5f, CrownTuning.zoomAxis(1.5f, reverse = false), 0.0001f)
        assertEquals(1.15f, CrownTuning.clampZoomStep(0f, CrownTuning.IMAGE_DEFAULT_STEP), 0.0001f)
        assertEquals(1.08f, CrownTuning.clampZoomStep(Float.NaN, CrownTuning.VIDEO_DEFAULT_STEP), 0.0001f)
        assertEquals(1.01f, CrownTuning.clampZoomStep(0.5f, CrownTuning.IMAGE_DEFAULT_STEP), 0.0001f)
        assertEquals(3f, CrownTuning.clampZoomStep(9f, CrownTuning.VIDEO_DEFAULT_STEP), 0.0001f)
    }
}
