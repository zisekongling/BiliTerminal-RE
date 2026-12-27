package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.view.ScreenProfile.DecodeError
import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import org.junit.Assert.*
import org.junit.Test

/**
 * [ScreenProfile] 的纯 JVM 边界：band 语义、越界夹取、换算、解码失败分类。
 *
 * band 的入参是**屏幕坐标**的纵向区间 `[yTop, yBottom]`（`docs/display-samples.md` §7），
 * 这一点由 [bandUsesScreenCoordinates] 与 [bandClampsInsteadOfThrowing] 钉死。
 */
class ScreenProfileTest {
    private val zero = RoundInsets.PaddingPercents(0, 0, 0)

    @Test fun rectangleAndLegacyPadding() {
        val p = ScreenProfile(640, 160, 0, left = 11, right = 23, bottom = 6)
        assertEquals(RoundInsets.Insets(11, 0, 23, 6), p.safe(zero))
        assertEquals(RoundInsets.Insets(32, 16, 32, 6), p.safe(RoundInsets.PaddingPercents(5, 10, 0)))
    }

    @Test fun independentCornersAndRotation() {
        val p = ScreenProfile(390, 450, 0, Shape.ROUNDED, 2, 4, 6, 8, listOf(40, 30, 0, 10))
        // 纵向区间贴着可视区上下沿：左上 R40 与右上 R30 各收各的
        assertEquals(RoundInsets.Insets(42, 4, 36, 8), p.band(4, 442))
        val rotated = p.atRotation(1)
        assertEquals(ScreenProfile(450, 390, 1, Shape.ROUNDED, 4, 6, 8, 2,
            listOf(30, 0, 10, 40)), rotated)
        assertEquals(p, rotated.atRotation(0))
        assertEquals(p, ScreenProfile.decode(p.encode()))
    }

    @Test fun circleAndEllipseContainWholeBand() {
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        // 屏幕中部的一小段：离上下沿都还有 227px 上下，只收 1px
        assertEquals(RoundInsets.Insets(7, 3, 7, 9), p.band(230, 236))
        for (profile in listOf(p, ScreenProfile(378, 496, 0, Shape.ELLIPSE))) {
            val box = profile.safe(zero)
            val x = 1.0 - 2.0 * (box.left - profile.left) / profile.w
            val y = 1.0 - 2.0 * (box.top - profile.top) / profile.h
            assertTrue(x * x + y * y <= 1.0000001)
            assertTrue(x > .68 && y > .68)
        }
    }

    @Test fun bandUsesScreenCoordinates() {
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        // 贴着上沿的一段：整段都在弧线里，左右内缩必须明显大于中部
        val top = p.band(3, 40)
        val middle = p.band(220, 246)
        assertTrue("上沿 band 应比中部窄", top.left > middle.left + 50)
        // 返回值的 top/bottom 是校准的纵向内缩，与入参无关
        assertEquals(p.top, top.top)
        assertEquals(p.bottom, top.bottom)
    }

    @Test fun bandClampsInsteadOfThrowing() {
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        // 列表行滚出屏幕上沿 / 下沿：夹进可视区后算，不抛
        val above = p.band(-80, -10)
        val below = p.band(500, 700)
        assertTrue(above.left >= p.left)
        assertTrue(below.left >= p.left)
        // 越界判定与夹取是两回事：判据要说「越界」
        assertFalse(p.containsVertical(-80, -10))
        assertFalse(p.containsVertical(500, 700))
        assertFalse(p.containsVertical(200, 100))
        assertTrue(p.containsVertical(3, 457))
        // 夹取后与「夹到边上的区间」结果一致
        assertEquals(p.band(3, 3).left, above.left)
        assertEquals(p.band(457, 457).left, below.left)
    }

    @Test fun middleBandIsWiderThanPageSafeBox() {
        // 圆屏中部空间浪费的根因就在这条：整页 safe() 收 72px，而中部一行只该收 7px
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        val safe = p.safe(zero)
        val middle = p.band(220, 246)
        assertTrue(safe.left >= 60)
        assertTrue(middle.left <= 10)
        assertTrue("中部应比整页安全框宽出 100px 以上",
            (safe.left - middle.left) * 2 > 100)
    }

    @Test fun asymmetricCornersAndEccentricCircle() {
        // 只有左上角有大圆角：左收右不收
        val corner = ScreenProfile(400, 400, 0, Shape.ROUNDED, radii = listOf(100, 0, 0, 0))
        val band = corner.band(0, 400)
        assertEquals(100, band.left)
        assertEquals(0, band.right)
        // 偏心圆屏：可视区整体偏左上，中部一行左右内缩不同
        val eccentric = ScreenProfile(466, 466, 0, Shape.CIRCLE, 40, 10, 10, 40)
        assertTrue(eccentric.valid())
        val mid = eccentric.band(213, 223)
        assertEquals(41, mid.left)
        assertEquals(11, mid.right)
    }

    @Test fun bandSurvivesRotation() {
        val p = ScreenProfile(390, 450, 0, Shape.ROUNDED, 2, 4, 6, 8, listOf(40, 30, 0, 10))
        val r = p.atRotation(1)
        // 整段可视区的 band 就是「这一侧的边界 + 该侧两个角半径的最大值」；
        // 转 90° 后四边与四角半径一起换位，所以数值跟着换、不是简单互换
        assertEquals(2 + maxOf(40, 10), p.band(4, 442).left)
        assertEquals(4 + maxOf(30, 40), r.band(6, 388).left)
        assertEquals(6 + maxOf(30, 0), p.band(4, 442).right)
        assertEquals(8 + maxOf(0, 10), r.band(6, 388).right)
        assertEquals(p, r.atRotation(0))
    }

    @Test fun horizontalFloorIsTheWidestBand() {
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, 6, 3, 6, 9)
        val floor = p.horizontalFloor(zero)
        assertEquals(6, floor.left)
        assertEquals(6, floor.right)
        // 任何一段的 band 都不会比下界更窄
        for (y in 0..466 step 20) {
            val band = p.band(y, y + 20)
            assertTrue(band.left >= floor.left)
            assertTrue(band.right >= floor.right)
        }
        // 用户显式设的百分比留白是下限，band 不把它收回去
        val padded = p.horizontalFloor(RoundInsets.PaddingPercents(20, 0, 0))
        assertEquals(93, padded.left)
    }

    @Test fun dictionaryPenLandscape() {
        // 词典笔横屏：极端长宽比不是错误配置，四边照收
        for (p in listOf(
            ScreenProfile(640, 160, 0, left = 4, right = 4, top = 2, bottom = 2),
            ScreenProfile(800, 240, 0, Shape.ROUNDED, 4, 2, 4, 2, listOf(30, 30, 30, 30))
        )) {
            assertTrue(p.valid())
            val full = p.band(p.top, p.height - p.bottom)
            assertTrue(full.left >= p.left && full.right >= p.right)
            assertTrue(full.left <= p.left + 30)
            assertNull(CalibrationRecoveryPolicy.rollbackReason(p))
        }
        // 方屏词典笔没有圆角：整段可视区的 band 就是四边本身
        val rect = ScreenProfile(640, 160, 0, left = 4, right = 4, top = 2, bottom = 2)
        assertEquals(RoundInsets.Insets(4, 2, 4, 2), rect.band(2, 158))
    }

    @Test fun scaledToKeepsProportions() {
        val p = ScreenProfile(240, 240, 0, Shape.ROUNDED, 10, 10, 10, 10, listOf(30, 30, 30, 30))
        val scaled = p.scaledTo(480, 480)
        assertNotNull(scaled)
        assertEquals(480, scaled!!.width)
        assertEquals(20, scaled.left)
        assertEquals(listOf(60, 60, 60, 60), scaled.radii)
        // 同尺寸换算是恒等
        assertEquals(p, p.scaledTo(240, 240))
        // 换算后不合法（取整把可视区压到 70% 以下）→ null，由上层清除并提示
        val tight = ScreenProfile(240, 240, 0, Shape.ROUNDED, 36, 36, 36, 36)
        assertTrue(tight.valid())
        assertNull(tight.scaledTo(90, 90))
        assertNull(p.scaledTo(0, 0))
    }

    @Test fun decodeClassifiesFailures() {
        val p = ScreenProfile(320, 320, 0)
        assertEquals(p, ScreenProfile.decode(p.encode()))
        assertEquals(DecodeError.EMPTY, ScreenProfile.parse("").error)
        assertEquals(DecodeError.EMPTY, ScreenProfile.parse("   ").error)
        for (malformed in listOf("1,2,3", "320,320,0,0,0,0,0,0,0,0,x,0",
            "320,320,0,9,0,0,0,0,0,0,0,0", "2,320,320,0,0,0,0,0,0,0,0,0,0")) {
            assertEquals("应判为串损坏: $malformed", DecodeError.MALFORMED, ScreenProfile.parse(malformed).error)
            assertNull(ScreenProfile.decode(malformed))
        }
        for (invalid in listOf(p.copy(rotation = -1).encode(), p.copy(left = 97).encode(),
            p.copy(right = -1).encode(), p.copy(shape = Shape.CIRCLE, top = 1).encode(),
            p.copy(radii = listOf(0, 161, 0, 0)).encode())) {
            assertEquals("应判为配置不合法: $invalid", DecodeError.INVALID, ScreenProfile.parse(invalid).error)
            assertNull(ScreenProfile.decode(invalid))
        }
        assertNull(ScreenProfile.parse(p.encode()).error)
    }
}
