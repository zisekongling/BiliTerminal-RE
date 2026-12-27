package com.RobinNotBad.BiliClient.util.view

import com.RobinNotBad.BiliClient.util.view.CalibrationRecoveryPolicy.Reason
import com.RobinNotBad.BiliClient.util.view.ScreenProfile.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 自动回退判据的单测。
 *
 * 覆盖三类：
 * 1. 正常设备（圆屏 / 椭圆 / 方屏 / 大 R 角 / 四角不对称 / 偏心圆屏 / 词典笔横屏 / 旋转）**不回退**；
 * 2. 能真正触发的两条判据：`INVALID`、`SHORT_EDGE_TOO_SMALL`（含 96px 边界）；
 * 3. 可视区与内接框那四条判据**在当前约束下恒不触发**——`valid()` 的 70% 下限加上
 *    「圆角不超过 maxRadius」已经把它们挡在前面，这里用构造出来的配置把这条结论钉住，
 *    免得以后有人放宽 `valid()` 时忘了这四条会重新变成第一道防线。
 */
class CalibrationRecoveryPolicyTest {

    private fun circle(size: Int) = ScreenProfile(size, size, 0, Shape.CIRCLE)

    // ---------- 正常设备：不回退 ----------

    @Test fun roundWatchScreensNeverRollBack() {
        // 三种真实圆屏尺寸：240 / 320 / 466
        assertNull(CalibrationRecoveryPolicy.rollbackReason(circle(240)))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(circle(320)))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(circle(466)))
    }

    @Test fun eccentricCircleNeverRollsBack() {
        // 偏心圆屏：可视区不居中（左 40 / 右 10 / 上 40 / 下 10），圆屏要求 w == h
        val p = ScreenProfile(466, 466, 0, Shape.CIRCLE, left = 40, top = 40, right = 10, bottom = 10)
        assertEquals(416, p.w)
        assertEquals(416, p.h)
        assertNull(CalibrationRecoveryPolicy.rollbackReason(p))
    }

    @Test fun ellipseAndRectNeverRollBack() {
        val ellipse = ScreenProfile(640, 480, 0, Shape.ELLIPSE, left = 20, top = 10, right = 20, bottom = 10)
        assertNull(CalibrationRecoveryPolicy.rollbackReason(ellipse))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(320, 320, 0, Shape.RECT)))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(800, 240, 0, Shape.RECT)))
    }

    @Test fun dictionaryPenLandscapeIsNotJudgedByAspectRatio() {
        // 词典笔横屏：可视区本来就接近 4:1，那是设备形态不是错误配置
        val pen640 = ScreenProfile(640, 160, 0, Shape.RECT, left = 8, top = 6, right = 8, bottom = 6)
        val pen800 = ScreenProfile(800, 240, 0, Shape.ROUNDED, left = 10, top = 8, right = 10, bottom = 8,
            radii = listOf(24, 24, 24, 24))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(pen640))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(pen800))
    }

    @Test fun largeRadiusAndAsymmetricCornersNeverRollBack() {
        // 大 R 角：圆角取满 maxRadius（内接框最窄的合法配置）
        val bigR = ScreenProfile(240, 240, 0, Shape.ROUNDED, radii = listOf(120, 120, 120, 120))
        assertEquals(120, bigR.maxRadius)
        assertNull(CalibrationRecoveryPolicy.rollbackReason(bigR))
        // 四角半径不一致：左上大、右上小
        val asymmetric = ScreenProfile(466, 466, 0, Shape.ROUNDED, radii = listOf(200, 30, 120, 60))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(asymmetric))
    }

    @Test fun profileAtTheVisibleFloorStillPasses() {
        // 可视区正好压在 70% 下限上：40% 的可视区判据必然不触发
        val p = ScreenProfile(200, 200, 0, Shape.RECT, left = 30, top = 30, right = 30, bottom = 30)
        assertEquals(140, p.w)
        assertEquals(140, p.h)
        assertNull(CalibrationRecoveryPolicy.rollbackReason(p))
    }

    @Test fun rotatedProfileBehavesTheSame() {
        val p = ScreenProfile(640, 160, 0, Shape.ROUNDED, left = 8, top = 6, right = 8, bottom = 6,
            radii = listOf(20, 20, 20, 20))
        for (target in 0..3) assertNull(CalibrationRecoveryPolicy.rollbackReason(p.atRotation(target)))
    }

    // ---------- 真正能触发的两条 ----------

    @Test fun invalidProfileRollsBack() {
        // 可视区不足 70%
        val tooNarrow = ScreenProfile(240, 240, 0, Shape.RECT, left = 60, top = 0, right = 60, bottom = 0)
        assertEquals(Reason.INVALID, CalibrationRecoveryPolicy.rollbackReason(tooNarrow))
        // 圆角超过 maxRadius
        val hugeRadius = ScreenProfile(240, 240, 0, Shape.ROUNDED, radii = listOf(121, 0, 0, 0))
        assertEquals(Reason.INVALID, CalibrationRecoveryPolicy.rollbackReason(hugeRadius))
        // 圆屏但 w != h
        val brokenCircle = ScreenProfile(240, 240, 0, Shape.CIRCLE, left = 20, top = 0, right = 0, bottom = 0)
        assertEquals(Reason.INVALID, CalibrationRecoveryPolicy.rollbackReason(brokenCircle))
        // 尺寸越界
        assertEquals(Reason.INVALID, CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(8, 8, 0, Shape.RECT)))
        assertEquals(Reason.INVALID,
            CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(240, 240, 4, Shape.RECT)))
    }

    @Test fun invalidWinsOverShortEdge() {
        // 既不合法又极小：先报 INVALID（判据顺序）
        val p = ScreenProfile(16, 16, 0, Shape.RECT, left = 8, top = 8, right = 8, bottom = 8)
        assertEquals(Reason.INVALID, CalibrationRecoveryPolicy.rollbackReason(p))
    }

    @Test fun tinyButValidProfileRollsBackOnShortEdge() {
        // 合法（可视区 70%）但最短边只有 95px：连一行字都放不下
        val p = ScreenProfile(135, 135, 0, Shape.RECT, left = 20, top = 20, right = 20, bottom = 20)
        assertEquals(95, p.w)
        assertEquals(95, p.h)
        assertEquals(Reason.SHORT_EDGE_TOO_SMALL, CalibrationRecoveryPolicy.rollbackReason(p))
        // 极端小屏：16×16 全可视
        assertEquals(Reason.SHORT_EDGE_TOO_SMALL,
            CalibrationRecoveryPolicy.rollbackReason(ScreenProfile(16, 16, 0, Shape.RECT)))
    }

    @Test fun shortEdgeBoundaryIs96() {
        // 95px 回退，96px 不回退
        val below = ScreenProfile(135, 135, 0, Shape.RECT, left = 20, top = 0, right = 20, bottom = 0)
        val exact = ScreenProfile(137, 137, 0, Shape.RECT, left = 20, top = 0, right = 21, bottom = 0)
        assertEquals(95, below.w)
        assertEquals(96, exact.w)
        assertEquals(Reason.SHORT_EDGE_TOO_SMALL, CalibrationRecoveryPolicy.rollbackReason(below))
        assertNull(CalibrationRecoveryPolicy.rollbackReason(exact))
    }

    // ---------- 恒不触发的四条（防御性兜底） ----------

    @Test fun visibleChecksAreUnreachableUnderThe70PercentFloor() {
        // valid() 已经保证可视区 ≥ 70%，所以 40% 的可视区判据不可能触发：
        // 这里取「合法且可视区最窄」的几种配置，结果都必须是 null（而不是 VISIBLE_TOO_*）。
        val cases = listOf(
            ScreenProfile(200, 200, 0, Shape.RECT, left = 30, top = 30, right = 30, bottom = 30),
            ScreenProfile(320, 320, 0, Shape.ROUNDED, left = 48, top = 48, right = 48, bottom = 48,
                radii = listOf(112, 112, 112, 112)),
            circle(240),
            ScreenProfile(466, 466, 0, Shape.ELLIPSE, left = 68, top = 68, right = 68, bottom = 68)
        )
        cases.forEach { p ->
            assertEquals(true, p.valid())
            assertNull(CalibrationRecoveryPolicy.rollbackReason(p))
        }
    }

    @Test fun inscribedBoxChecksAreUnreachableUnderMaxRadius() {
        // 圆角被 maxRadius = min(w,h)/2 封顶，纵向内缩 dy = r*(1-√0.5) 时横向切割 ≈ 0.2929r，
        // 内接框宽度 ≈ 物理宽的 70.7%，远高于 40%；高度同理（≥ 0.707*h ≥ 49.5% 物理高）。
        // 也就是说 INSCRIBED_BOX_TOO_NARROW / _SHORT 只有在 valid() 放宽后才可能触发。
        val shapes = listOf(
            ScreenProfile(240, 240, 0, Shape.ROUNDED, radii = listOf(120, 120, 120, 120)),
            ScreenProfile(466, 466, 0, Shape.ROUNDED, radii = listOf(233, 233, 233, 233)),
            ScreenProfile(640, 160, 0, Shape.ROUNDED, radii = listOf(80, 80, 80, 80)),
            circle(466),
            ScreenProfile(640, 480, 0, Shape.ELLIPSE)
        )
        shapes.forEach { p ->
            assertEquals(true, p.valid())
            assertNull(CalibrationRecoveryPolicy.rollbackReason(p))
        }
    }

    @Test fun reasonEnumKeepsItsSixEntries() {
        // 判据名字会被设置页文案与日志按名字取，改动枚举要同步改文案与单测
        assertEquals(6, Reason.values().size)
        assertEquals(
            listOf("INVALID", "VISIBLE_TOO_NARROW", "VISIBLE_TOO_SHORT", "SHORT_EDGE_TOO_SMALL",
                "INSCRIBED_BOX_TOO_NARROW", "INSCRIBED_BOX_TOO_SHORT"),
            Reason.values().map { it.name }
        )
    }
}
