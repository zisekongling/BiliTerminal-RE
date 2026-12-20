package com.RobinNotBad.BiliClient.ui.appearance

import com.RobinNotBad.BiliClient.util.UiScaleInput
import com.RobinNotBad.BiliClient.util.view.RoundGeometry
import com.RobinNotBad.BiliClient.util.view.RoundInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** 统计中的 SDK 是候选集合，PPI 是物理参数。JVM 只验证像素几何，不模拟系统版本。 */
@RunWith(Parameterized::class)
class AppearanceDeviceSamplesTest(
    private val shape: String,
    private val width: Int,
    private val height: Int,
    private val ppi: String,
    private val sdks: String
) {
    @Test
    fun 长短边分别计算且未知形状不自动开启圆屏适配() {
        val round = shape == "round"
        val actual = RoundInsets.compute(width, height, 7, 5, 9, round)
        assertEquals(width * 7 / 100, actual.left)
        assertEquals(actual.left, actual.right)
        assertEquals(height * 5 / 100, actual.top)
        assertEquals(height * 9 / 100 + (if (round) height * 3 / 100 else 0), actual.bottom)
        assertTrue(actual.left + actual.right < width && actual.top + actual.bottom < height)
        if (round) {
            assertEquals(width, height)
            // 标题上边缘两端都要落在圆内。用圆方程独立验证最大可用弦长。
            val y = actual.top
            val available = RoundGeometry.fitWidthPx(width, width, y.toFloat())
            val squared = 4 * y * (height - y)
            assertTrue(available * available <= squared)
            assertTrue((available + 1) * (available + 1) > squared)
        }
    }

    @Test
    fun 逻辑密度独立取值且压力档仍保留可用区域() {
        if (shape == "unknown") {
            assertEquals("-", ppi)
        }
        val matching = matrix.filter { it[1] == shape && it[2].toInt() == width && it[3].toInt() == height }
        if (shape != "unknown") assertTrue("缺少对应屏幕的设备测试配置", matching.isNotEmpty())
        // 缺失形状的面板只作合成密度压力测试，不推断实际系统配置。
        val densities = matching.map { it[4].toInt() }.ifEmpty { listOf(160, 240, 320) }
        for (dpi in densities) {
            for (scale in listOf(0.5f, 1f, 1.5f)) {
                val effective = UiScaleInput.resolveDensityDpi(dpi, -1, scale)
                assertEquals((dpi * scale).toInt(), effective)
                assertEquals((240 * scale).toInt(), UiScaleInput.resolveDensityDpi(dpi, 240, scale))
                val topPx = 19f * effective / 160f
                val wanted = 116 * effective / 160
                val actual = if (shape == "round") RoundGeometry.fitWidthPx(width, wanted, topPx)
                             else minOf(width, wanted)
                assertTrue(actual in 1..width && topPx < height)
            }
        }
    }

    companion object {
        private fun rows(name: String) = checkNotNull(AppearanceDeviceSamplesTest::class.java
            .getResourceAsStream("/watch-ui/$name.tsv")).bufferedReader().useLines { lines ->
            lines.drop(1).filter(String::isNotBlank).map { it.split('\t') }.toList()
        }

        private val matrix = rows("device-profiles")

        @JvmStatic
        @Parameterized.Parameters(name = "{0}-{1}x{2}-ppi{3}-sdk{4}")
        fun samples(): List<Array<Any>> {
            val samples = rows("appearance-samples")
            require(samples.isNotEmpty() && samples.distinct().size == samples.size)
            return samples.flatMap { fields ->
                require(fields.size == 4)
                val (shape, sizes, ppi, sdks) = fields
                require(shape in setOf("round", "square", "unknown"))
                require(ppi == "-" || ppi.toInt() > 0)
                require(sdks.split(',').all { it.toInt() > 0 })
                sizes.split('|').map { size ->
                    val (w, h) = size.split('x').map(String::toInt)
                    require(w > 0 && h > 0)
                    arrayOf<Any>(shape, w, h, ppi, sdks)
                }
            }
        }
    }
}
