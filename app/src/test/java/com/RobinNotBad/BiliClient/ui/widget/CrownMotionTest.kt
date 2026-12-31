package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * [CrownInputPolicy] / [CrownAccumulator] / [CrownSmoother] / [CrownSteps] 的纯 JVM 单测。
 *
 * 这些状态机不依赖 android.jar，因此这里只传原始数值，覆盖文档 §8.7.2 的用例表：
 * 来源识别、离散整格判定、像素线性、亚像素累积、逐帧平滑守恒/上限、整步与鼠标式限速。
 */
class CrownMotionTest {

    // ---------- CrownInputPolicy ----------

    @Test
    fun 设备名只有明确含表冠关键词才算() {
        assertTrue(CrownInputPolicy.isCrownDeviceName("oplus_crown"))
        assertTrue(CrownInputPolicy.isCrownDeviceName("rotary encoder"))
        assertTrue(CrownInputPolicy.isCrownDeviceName("bezel"))
        assertTrue(CrownInputPolicy.isCrownDeviceName("表冠"))
        assertFalse(CrownInputPolicy.isCrownDeviceName("Bluetooth mouse"))
        assertFalse(CrownInputPolicy.isCrownDeviceName(null))
    }

    @Test
    fun 轴值按固定优先级回退并过滤非法值() {
        assertEquals(-1f, CrownInputPolicy.axisValue(-1f, 2f), 0f)
        assertEquals(2f, CrownInputPolicy.axisValue(0f, 2f), 0f)
        assertEquals(3f, CrownInputPolicy.axisValue(0f, 0f, 3f), 0f)
        assertEquals(4f, CrownInputPolicy.axisValue(0f, 0f, 0f, 4f), 0f)
        assertEquals(0f, CrownInputPolicy.axisValue(Float.NaN, Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, CrownInputPolicy.axisValue(0f, 0f, 0f, 0f), 0f)
    }

    @Test
    fun 指针来源兜底排除鼠标与触屏() {
        // source = 0（未知源）+ 非零轴值 → 识别
        assertTrue(CrownInputPolicy.isRotaryEventSource(0, 1f, fromMouse = false, fromTouch = false))
        // 触屏（0x1002）即使带 pointer 位也必须是 false
        assertFalse(CrownInputPolicy.isRotaryEventSource(0x1002, 1f, fromMouse = false, fromTouch = true))
        // 鼠标与触屏必须拒绝
        assertFalse(CrownInputPolicy.isRotaryEventSource(0x2002, 1f, fromMouse = true, fromTouch = false))
        assertFalse(CrownInputPolicy.isRotaryEventSource(0x1002, 1f, fromMouse = false, fromTouch = true))
        // 轴值为 0 → 拒绝
        assertFalse(CrownInputPolicy.isRotaryEventSource(0, 0f, fromMouse = false, fromTouch = false))
    }

    @Test
    fun 鼠标式表冠要求单指且无编码器位() {
        assertTrue(
            CrownInputPolicy.isMouseStyleRotaryEvent(
                CrownInputPolicy.SOURCE_MOUSE, 1f, pointerCount = 1, fromTouch = false
            )
        )
        // 多指、触屏、有 ROTARY 位、轴为 0/NaN 都拒绝
        assertFalse(CrownInputPolicy.isMouseStyleRotaryEvent(CrownInputPolicy.SOURCE_MOUSE, 1f, 2, false))
        assertFalse(CrownInputPolicy.isMouseStyleRotaryEvent(CrownInputPolicy.SOURCE_MOUSE, 1f, 1, true))
        assertFalse(
            CrownInputPolicy.isMouseStyleRotaryEvent(
                CrownInputPolicy.SOURCE_MOUSE or CrownInputPolicy.SOURCE_ROTARY_ENCODER, 1f, 1, false
            )
        )
        assertFalse(CrownInputPolicy.isMouseStyleRotaryEvent(CrownInputPolicy.SOURCE_MOUSE, 0f, 1, false))
        assertFalse(CrownInputPolicy.isMouseStyleRotaryEvent(CrownInputPolicy.SOURCE_MOUSE, Float.NaN, 1, false))
    }

    @Test
    fun 离散整格判定只认可整数格() {
        assertTrue(CrownInputPolicy.isDiscreteDetentAxis(1f))
        assertTrue(CrownInputPolicy.isDiscreteDetentAxis(-1f))
        assertTrue(CrownInputPolicy.isDiscreteDetentAxis(2f))
        assertTrue(CrownInputPolicy.isDiscreteDetentAxis(-2f))
        assertTrue(CrownInputPolicy.isDiscreteDetentAxis(1.03f))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(0.125f))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(-0.25f))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(0.5f))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(0f))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(Float.NaN))
        assertFalse(CrownInputPolicy.isDiscreteDetentAxis(Float.POSITIVE_INFINITY))
    }

    @Test
    fun 逐帧平滑要求真实设备加编码器源加离散整格() {
        assertTrue(CrownInputPolicy.shouldFrameSmooth(true, true, 1f))
        assertFalse(CrownInputPolicy.shouldFrameSmooth(false, true, 1f))
        assertFalse(CrownInputPolicy.shouldFrameSmooth(true, false, 1f))
        assertFalse(CrownInputPolicy.shouldFrameSmooth(true, true, 0.25f))
    }

    @Test
    fun 像素公式随灵敏度线性且返回未取整小数() {
        val base = CrownInputPolicy.deltaPx(-1f, 10f, 2f, 1f)
        assertEquals(20f, base, 0.0001f)
        assertEquals(base * 0.5f, CrownInputPolicy.deltaPx(-1f, 10f, 2f, 0.5f), 0.0001f)
        assertEquals(base * 1.5f, CrownInputPolicy.deltaPx(-1f, 10f, 2f, 1.5f), 0.0001f)
        // 小轴值的差值保留小数，不被取整吞掉
        assertEquals(-0.3f, CrownInputPolicy.deltaPx(1f, 1f, 2f, 0.15f), 0.0001f)
        assertEquals(0f, CrownInputPolicy.deltaPx(0f, 10f, 2f, 1f), 0f)
    }

    // ---------- CrownAccumulator ----------

    @Test
    fun 小数像素跨事件累积成整数() {
        val acc = CrownAccumulator()
        val scope = Any()
        val target = Any()
        assertEquals(0, acc.take(scope, target, 100, 0.4f))
        assertEquals(1, acc.take(scope, target, 100, 0.4f))
        assertEquals(0, acc.take(scope, target, 100, 0.4f))
        assertEquals(1, acc.take(scope, target, 100, 0.4f))
    }

    @Test
    fun 累积方向对称且不应用反向像素() {
        val acc = CrownAccumulator()
        val scope = Any()
        val target = Any()
        assertEquals(0, acc.take(scope, target, 100, -0.3f))
        assertEquals(-1, acc.take(scope, target, 100, -0.3f))
        // 方向反转：丢弃旧余量，重新开始累积
        assertEquals(0, acc.take(scope, target, 100, 0.4f))
        assertEquals(1, acc.take(scope, target, 100, 0.4f))
        // 反向不足整像素时绝不吐反向像素，余量留着
        assertEquals(0, acc.take(scope, target, 100, -0.2f))
        assertEquals(-0.2f, acc.remainder(), 0.0001f)
    }

    @Test
    fun 作用域或目标或灵敏度变化即清空余量() {
        val acc = CrownAccumulator()
        val scopeA = Any()
        val scopeB = Any()
        val target = Any()
        assertEquals(0, acc.take(scopeA, target, 100, 0.3f))
        // 换作用域：旧余量 0.6 不能带到新页
        assertEquals(0, acc.take(scopeB, target, 100, 0.3f))
        // 换灵敏度：同理
        assertEquals(0, acc.take(scopeB, target, 150, 0.3f))
        // 非法输入重置
        assertEquals(0, acc.take(scopeB, target, 150, Float.NaN))
        assertEquals(0f, acc.remainder(), 0f)
    }

    // ---------- CrownSmoother ----------

    @Test
    fun 单格位移分摊多帧且总量守恒() {
        val smoother = CrownSmoother()
        val scope = Any()
        val target = Any()
        assertTrue(smoother.add(scope, target, 100, -19))
        val steps = ArrayList<Int>()
        while (smoother.hasPending()) {
            val step = smoother.nextStep()
            steps.add(step)
            smoother.consume(step)
        }
        // 首帧约一半，之后逐帧追剩余一半，约 5 帧收尾
        assertEquals(-10, steps.first())
        assertEquals(-19, steps.sum())
        assertTrue("帧数应在 4-8 之间，实际=${steps.size}", steps.size in 4..8)
        assertTrue(abs(steps.last()) == 1)
    }

    @Test
    fun 连续同向事件只累加不重启() {
        val smoother = CrownSmoother()
        val scope = Any()
        val target = Any()
        smoother.add(scope, target, 100, -10)
        val first = smoother.nextStep()
        smoother.consume(first)
        val remaining = smoother.pending()
        // 第二格到达：pending 继续累加，不覆盖也不清空
        smoother.add(scope, target, 100, -10)
        assertEquals(remaining - 10f, smoother.pending(), 0.0001f)
    }

    @Test
    fun 方向或目标变化丢弃旧余量() {
        val smoother = CrownSmoother()
        val scope = Any()
        val targetA = Any()
        val targetB = Any()
        smoother.add(scope, targetA, 100, 50)
        smoother.add(scope, targetB, 100, 10)
        assertEquals(10f, smoother.pending(), 0.0001f)
        smoother.add(scope, targetB, 100, -10)
        assertEquals(-10f, smoother.pending(), 0.0001f)
    }

    @Test
    fun 异常爆发被上限约束() {
        val smoother = CrownSmoother()
        val scope = Any()
        val target = Any()
        repeat(100) { smoother.add(scope, target, 100, 100) }
        assertEquals(CrownSmoother.MAX_PENDING_PX, smoother.pending(), 0.0001f)
        val steps = ArrayList<Int>()
        while (smoother.hasPending()) {
            val step = smoother.nextStep()
            steps.add(step)
            smoother.consume(step)
            if (steps.size > 100) break
        }
        assertEquals(CrownSmoother.MAX_PENDING_PX.toInt(), steps.sum())
    }

    @Test
    fun 方向不符的consume清空余量() {
        val smoother = CrownSmoother()
        val scope = Any()
        val target = Any()
        smoother.add(scope, target, 100, 10)
        smoother.consume(-1)
        assertEquals(0f, smoother.pending(), 0f)
        assertEquals(0, smoother.nextStep())
    }

    // ---------- CrownSteps ----------

    @Test
    fun 小数轴值按步累积且正负对称() {
        val steps = CrownSteps(CrownTarget.LIST.mouseStepIntervalMs)
        assertEquals(0, steps.take(0.4f, 1f, false, 0))
        assertEquals(0, steps.take(0.4f, 1f, false, 50))
        assertEquals(1, steps.take(0.4f, 1f, false, 100))
        steps.reset()
        assertEquals(0, steps.take(-0.4f, 1f, false, 0))
        assertEquals(0, steps.take(-0.4f, 1f, false, 50))
        assertEquals(-1, steps.take(-0.4f, 1f, false, 100))
    }

    @Test
    fun 灵敏度折算与整步向零截断() {
        val steps = CrownSteps(CrownTarget.LIST.mouseStepIntervalMs)
        // 150% 时一格 1.5 步：第 1 格 1 步（余 0.5），第 2 格 0.5+1.5=2 步 → 每 2 格 3 步
        val out = (1..4).map { steps.take(1f, 1.5f, false, it * 100L) }
        assertEquals(3, out.take(2).sum())
        steps.reset()
        // 2.5 → 2（向零截断）
        assertEquals(2, steps.take(2.5f, 1f, false, 0))
    }

    @Test
    fun 鼠标式表冠单次夹到一步并按间隔丢弃() {
        val steps = CrownSteps(CrownTarget.LIST.mouseStepIntervalMs)
        // 一次报 ±3 也只推进 1 步
        assertEquals(1, steps.take(3f, 1f, mouseStyle = true, eventTimeMs = 0))
        // 间隔不足 45ms：丢弃，不补发
        assertEquals(0, steps.take(1f, 1f, mouseStyle = true, eventTimeMs = 10))
        // 超过间隔：放行
        assertEquals(1, steps.take(1f, 1f, mouseStyle = true, eventTimeMs = 50))
    }

    @Test
    fun 真实编码器不限速只按灵敏度折算() {
        val steps = CrownSteps(CrownTarget.LIST.mouseStepIntervalMs)
        // 同一毫秒到达多格也照常出步
        assertEquals(1, steps.take(1f, 1f, mouseStyle = false, eventTimeMs = 0))
        assertEquals(1, steps.take(1f, 1f, mouseStyle = false, eventTimeMs = 0))
    }

    // ---------- CrownSmoother.matches ----------

    @Test
    fun smoother匹配判定覆盖四元组上下文() {
        val smoother = CrownSmoother()
        val scopeA = Any()
        val scopeB = Any()
        val targetA = Any()
        val targetB = Any()
        smoother.add(scopeA, targetA, 100, 20)
        assertTrue(smoother.matches(scopeA, targetA, 100, 10))
        assertFalse(smoother.matches(scopeB, targetA, 100, 10))
        assertFalse(smoother.matches(scopeA, targetB, 100, 10))
        assertFalse(smoother.matches(scopeA, targetA, 150, 10))
        assertFalse(smoother.matches(scopeA, targetA, 100, -10))
        assertFalse(smoother.matches(scopeA, targetA, 100, 0))
    }

    // ---------- findCurrentPagerChildIndex ----------

    @Test
    fun viewPager当前页按水平中心线匹配而非child下标() {
        // 模拟子视图添加顺序与逻辑页号不一致（例如从第 2 页进入，先挂第 2 页在 child 0）
        val lefts = intArrayOf(600, 300, 0)
        val rights = intArrayOf(900, 600, 300)
        val visible = booleanArrayOf(true, true, true)
        assertEquals(0, findCurrentPagerChildIndex(scrollX = 600, width = 300, lefts, rights, visible))
        assertEquals(1, findCurrentPagerChildIndex(scrollX = 300, width = 300, lefts, rights, visible))
        assertEquals(2, findCurrentPagerChildIndex(scrollX = 0, width = 300, lefts, rights, visible))
        // 不可见页不命中；视口无有效页或未布局返回 -1
        assertEquals(-1, findCurrentPagerChildIndex(600, 300, lefts, rights, booleanArrayOf(false, true, true)))
        assertEquals(-1, findCurrentPagerChildIndex(1200, 300, lefts, rights, visible))
        assertEquals(-1, findCurrentPagerChildIndex(0, 0, lefts, rights, visible))
    }
}
