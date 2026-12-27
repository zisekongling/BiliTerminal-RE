package com.RobinNotBad.BiliClient.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态玻璃分辨率与明暗曝光参数的单测。
 */
class LiquidGlassTuningTest {

    private fun luma(rgb: FloatArray): Float = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2]

    @Test
    fun backdropScale_keepsWatchScreensSharpAndCapsPhoneMemory() {
        assertEquals(1f, LiquidGlassTuning.backdropScale(466, 466), 0.0001f)
        assertEquals(1f, LiquidGlassTuning.backdropScale(416, 468), 0.0001f)
        assertEquals(1f, LiquidGlassTuning.backdropScale(240, 240), 0.0001f)
        assertEquals(720f / 2400f, LiquidGlassTuning.backdropScale(1080, 2400), 0.0001f)
    }

    @Test
    fun lightMode_avoidsOverexposureAndProtectsDarkTextReadability() {
        val optics = LiquidGlassTuning.optics(light = true)
        val mid = LiquidGlassTuning.shadeGlass(0.75f, 0.78f, 0.82f, optics)
        val bright = LiquidGlassTuning.shadeGlass(1f, 1f, 1f, optics)
        val dark = LiquidGlassTuning.shadeGlass(0f, 0f, 0f, optics)

        assertTrue("亮色中灰背景不应过曝成纯白：${luma(mid)}", luma(mid) < 0.85f)
        assertTrue("亮色纯白背景也应受上限约束：${luma(bright)}", luma(bright) <= optics.lumaCap + 0.005f)
        assertTrue("亮色纯黑背景应抬升到可读下限：${luma(dark)}", luma(dark) >= optics.lumaFloor - 0.005f)
    }

    @Test
    fun darkMode_avoidsUnderexposureAndProtectsLightTextReadability() {
        val optics = LiquidGlassTuning.optics(light = false)
        val mid = LiquidGlassTuning.shadeGlass(0.25f, 0.20f, 0.30f, optics)
        val dark = LiquidGlassTuning.shadeGlass(0f, 0f, 0f, optics)
        val bright = LiquidGlassTuning.shadeGlass(0.95f, 0.95f, 0.95f, optics)

        assertTrue("暗色中暗背景应保住层次而不是发黑：${luma(mid)}", luma(mid) > 0.22f)
        assertTrue("暗色纯黑背景应轻微抬亮：${luma(dark)}", luma(dark) >= optics.lumaFloor - 0.005f)
        assertTrue("暗色高光背景应受上限约束保住白字可读：${luma(bright)}", luma(bright) <= optics.lumaCap + 0.005f)
    }
}
