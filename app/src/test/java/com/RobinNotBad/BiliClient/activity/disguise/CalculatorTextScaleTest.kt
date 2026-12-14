package com.RobinNotBad.BiliClient.activity.disguise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 计算器伪装页的字号自适应系数（反馈 #329「按钮过小且数字被遮挡」）。
 *
 * 真机上很难把屏幕压到 225dp，而「夹下限」和「大屏不放大」这两条恰恰只在极端屏上才走到，
 * 所以这里把 [CalculatorTextScale.fit] 的边界全部钉死。
 */
class CalculatorTextScaleTest {

    private val baseRowDp = CalculatorTextScale.BASE_ROW_DP

    /** 把「单行 dp」换算成 [CalculatorTextScale.fit] 需要的入参。 */
    private fun scaleForRowDp(rowDp: Float, pxPerSp: Float = 2f): Float =
        CalculatorTextScale.fit(rowHeightPx = rowDp * pxPerSp, pxPerSp = pxPerSp)

    @Test
    fun 基准行高不缩放() {
        assertEquals(1f, scaleForRowDp(baseRowDp), 0.0001f)
    }

    @Test
    fun 行高宽松也不放大() {
        assertEquals(1f, scaleForRowDp(baseRowDp * 2), 0.0001f)
        assertEquals(1f, scaleForRowDp(baseRowDp * 10), 0.0001f)
    }

    @Test
    fun 行高不足时按比例缩小() {
        assertEquals(0.75f, scaleForRowDp(baseRowDp * 0.75f), 0.0001f)
        assertEquals(0.85f, scaleForRowDp(baseRowDp * 0.85f), 0.0001f)
    }

    @Test
    fun 极端小屏夹到下限() {
        assertEquals(0.7f, scaleForRowDp(baseRowDp * 0.45f), 0.0001f)
        assertEquals(0.7f, scaleForRowDp(1f), 0.0001f)
    }

    @Test
    fun 非法入参返回不缩放() {
        assertEquals(1f, CalculatorTextScale.fit(0f, 2f), 0.0001f)
        assertEquals(1f, CalculatorTextScale.fit(-100f, 2f), 0.0001f)
        assertEquals(1f, CalculatorTextScale.fit(880f, 0f), 0.0001f)
        assertEquals(1f, CalculatorTextScale.fit(880f, -1f), 0.0001f)
    }

    @Test
    fun 系数与密度无关() {
        // 同一「单行 dp」在不同 dpi 的设备上应当得到同一个系数，否则换个密度就换一套字号。
        for (density in listOf(1f, 1.5f, 2f, 3f, 4f)) {
            assertEquals(0.75f, scaleForRowDp(baseRowDp * 0.75f, density), 0.0001f)
        }
    }

    @Test
    fun 系统字体放大时按sp折算() {
        // 本页不走 BaseActivity 的 fontScale 归零，系统字体放大后同样的行高只能放更少的 sp：
        // 入参传 scaledDensity（= density × fontScale）时，系数应当比 fontScale=1 时更小。
        val density = 2f
        val rowPx = baseRowDp * density
        val atNormal = CalculatorTextScale.fit(rowPx, density)
        val atLargeFont = CalculatorTextScale.fit(rowPx, density * 1.3f)
        assertEquals(1f, atNormal, 0.0001f)
        assertEquals(1f / 1.3f, atLargeFont, 0.0001f)
    }

    @Test
    fun 用户那种小屏满屏时缩小但不缩过头() {
        // 450x450px @ 320dpi（反馈 #329 反馈者的屏幕量级）：扣掉根 padding 后 keypad 约占 3.6/4.7。
        val density = 2f
        val screenPx = 450f
        val keypadPx = (screenPx - 4 * 4 * density) * (3.6f / 4.7f)
        val rowPx = keypadPx / 5f
        val scale = CalculatorTextScale.fit(rowPx, density)

        assertTrue("小屏应当缩小，实际系数 $scale", scale < 1f)
        assertTrue("不该缩到下限以下，实际 $scale", scale >= CalculatorTextScale.MIN_SCALE)
        // 数字键原始 19sp，缩完还得看得清（13sp 是手表上单键字符的可读下限）。
        assertTrue("数字键缩完应仍有 13sp 以上，实际 ${19 * scale}sp", 19 * scale >= 13f)
    }
}
