package com.RobinNotBad.BiliClient.util.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/** 在机型矩阵上调用产品算法。计量单位是 px，实际 View 与字号另由设备测试验证。 */
@RunWith(Parameterized::class)
class WatchDeviceInsetsTest(
    private val profile: String,
    private val shape: String,
    private val width: Int,
    private val height: Int
) {
    @Test
    fun 边距按对应轴取整且圆屏只在底部让位() {
        val ordinary = RoundInsets.compute(width, height, 5, 7, 1, round = false)
        assertEquals(
            RoundInsets.Insets(width / 20, height * 7 / 100, width / 20, height / 100),
            ordinary
        )

        if (shape == "round") {
            val adapted = RoundInsets.compute(width, height, 5, 7, 1, round = true)
            assertEquals(ordinary.copy(bottom = height / 100 + height * 3 / 100), adapted)
            assertInscribedSquare()
        } else {
            assertTrue(RoundInsets.compute(width, height, 0, 0, 0, round = false).isEmpty)
        }
    }

    private fun assertInscribedSquare() {
        assertEquals(profile, width, height)
        val inset = RoundInsets.inscribedInsetPx(width)
        // 内接方形的对角线必须不大于表盘直径；再少一个像素的边距则会越界。
        fun diagonalSquared(padding: Int): Long {
            val side = width.toLong() - 2L * padding
            assertTrue(side > 0)
            return 2L * side * side
        }
        val diameterSquared = width.toLong() * width
        assertTrue(diagonalSquared(inset) <= diameterSquared)
        assertTrue(diagonalSquared(inset - 1) > diameterSquared)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun profiles(): List<Array<Any>> {
            val resource = checkNotNull(WatchDeviceInsetsTest::class.java
                .getResourceAsStream("/watch-ui/device-profiles.tsv"))
            return resource.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.drop(1).filter { it.isNotBlank() }.map { line ->
                    val parts = line.split('\t')
                    require(parts.size == 9 && parts[1] in setOf("round", "square")) { line }
                    arrayOf<Any>(parts[0], parts[1], parts[2].toInt(), parts[3].toInt())
                }.toList().also { require(it.isNotEmpty()) }
            }
        }
    }
}
