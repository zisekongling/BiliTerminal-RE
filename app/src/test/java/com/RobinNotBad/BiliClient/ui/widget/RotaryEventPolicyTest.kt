package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [RotaryEventPolicy] 的纯 JVM 单测（反馈 #103/#107「视频详情-简介里表冠不适配」）。
 *
 * 为了让这层完全不依赖 android.jar，测试里的数值都写成字面量，来源标在注释上：
 * 框架侧事实见 `View.dispatchGenericMotionEvent`（只有 pointer 类才按坐标命中控件）与
 * `InputDevice.SOURCE_ROTARY_ENCODER == 0x00400000 | SOURCE_CLASS_NONE`。
 */
class RotaryEventPolicyTest {

    /** `MotionEvent.ACTION_SCROLL`。 */
    private val actionScroll = 8

    /** `MotionEvent.ACTION_MOVE`。 */
    private val actionMove = 2

    /** `InputDevice.SOURCE_ROTARY_ENCODER`（0x00400000 | SOURCE_CLASS_NONE）。 */
    private val sourceRotary = 0x00400000

    /** `InputDevice.SOURCE_TOUCHSCREEN`（pointer 类）。 */
    private val sourceTouchscreen = 0x1002

    /** `InputDevice.SOURCE_MOUSE`（pointer 类）——ROM 把表冠报成滚轮时就是它。 */
    private val sourceMouse = 0x2002

    private fun compat(axis: Float, v: Float = 0f, action: Int = actionScroll, source: Int = sourceRotary,
                       brand: String = "HUAWEI", watch: Boolean = true, device: String = "HWGLL") =
        RotaryEventPolicy.compatScrollRatio(axis, v, action, source, brand, watch, device)

    @Test fun 华为小轴复演保留方向和速度差且不强行整格() {
        for (sign in listOf(1, -1)) {
            val a = -0.01303f * sign
            val b = -0.02606f * sign
            assertEquals(2 * sign, RotaryEventPolicy.pixelDelta(a, 128f, 1f))
            assertEquals(3 * sign, RotaryEventPolicy.pixelDelta(b, 128f, 1f))
            assertEquals(5 * sign, RotaryEventPolicy.pixelDelta(compat(a), 128f, 1f))
            assertEquals(10 * sign, RotaryEventPolicy.systemFirstTargetDelta(compat(b), 128f, 1f))
            assertEquals(3 * sign, RotaryEventPolicy.topUpDelta(5 * sign, 2 * sign))
            assertEquals(0, RotaryEventPolicy.topUpDelta(5 * sign, 7 * sign))
        }
    }

    @Test fun 只调整华为手表兼容口径的真实编码器主轴() {
        val a = -0.01303f
        assertEquals(a, compat(a, source = sourceMouse), 0f)
        assertEquals(a, compat(a, source = sourceTouchscreen), 0f)
        assertEquals(a, compat(a, action = actionMove), 0f)
        assertEquals(a, compat(0f, v = a), 0f)
        assertEquals(a, compat(a, brand = "OPPO"), 0f)
        assertEquals(a, compat(a, brand = "HONOR"), 0f)
        assertEquals(a, compat(a, watch = false, device = "phone"), 0f)
        assertEquals(3f * a, compat(a, watch = false), 0f)
        assertEquals(3f * a, compat(a, brand = "Huawei", device = "otherWatch"), 0f)
        assertEquals(a, RotaryEventPolicy.rawScrollRatio(a, 0f), 0f)
    }

    @Test fun 小轴增益连续有界且常规输入不变() {
        var previous = 0f
        for (i in 0..1024) {
            val x = i / 1024f
            val y = compat(x)
            assertTrue(y >= previous && y >= x && y <= x * 3f)
            assertEquals(-y, compat(-x), 0f)
            if (x >= 0.125f) assertEquals(x, y, 0f)
            previous = y
        }
        assertEquals(2f, compat(2f), 0f)
        assertEquals(0, RotaryEventPolicy.pixelDelta(compat(0.01303f), 128f, 0f))
        assertEquals(0, RotaryEventPolicy.pixelDelta(compat(0.00001f), 128f, 1f))
    }

    // ---------- shouldSmoothScroll（反馈 #778） ----------

    @Test
    fun 细量位移走立即滚动整格位移才走平滑动画() {
        for (dy in intArrayOf(0, 1, -1, 2, -2, 4, -4, 11, -11)) {
            assertFalse("dy=$dy 应直接 scrollBy", RotaryEventPolicy.shouldSmoothScroll(dy))
        }
        for (dy in intArrayOf(12, -12, 64, -150)) {
            assertTrue("dy=$dy 应走 smoothScrollBy", RotaryEventPolicy.shouldSmoothScroll(dy))
        }
    }

    @Test
    fun 高频微事件补差额逐条使用直接滚动() {
        // 模拟连续微事件，验证换算结果和分发策略，实际控件位移需另行验收。
        var total = 0
        for (i in 1..100) {
            val target = RotaryEventPolicy.systemFirstTargetDelta(-0.0131f, 152f, 1f)
            val topUp = RotaryEventPolicy.topUpDelta(target, 0)
            assertFalse(RotaryEventPolicy.shouldSmoothScroll(topUp))
            total += topUp
        }
        assertEquals(200, total)
    }

    // ---------- isRotaryEvent ----------

    @Test
    fun 表冠源加滚动动作才算表冠事件() {
        assertTrue(RotaryEventPolicy.isRotaryEvent(actionScroll, sourceRotary))
    }

    @Test
    fun 表冠源但动作不是滚动时不算() {
        assertFalse(RotaryEventPolicy.isRotaryEvent(actionMove, sourceRotary))
    }

    @Test
    fun 指针类来源不算表冠事件() {
        // 触屏拖拽与鼠标滚轮都会发 ACTION_SCROLL，但都不是表冠：不能走表冠的滚动换算
        assertFalse(RotaryEventPolicy.isRotaryEvent(actionScroll, sourceTouchscreen))
        assertFalse(RotaryEventPolicy.isRotaryEvent(actionScroll, sourceMouse))
    }

    @Test
    fun 表冠源叠加指针类时仍算表冠事件() {
        // source 是位或：某些输入设备会同时带 SOURCE_CLASS_POINTER 与表冠位
        assertTrue(RotaryEventPolicy.isRotaryEvent(actionScroll, sourceRotary or 0x0002))
    }

    @Test
    fun 滚动事件判定不看来源() {
        assertTrue(RotaryEventPolicy.isScrollEvent(actionScroll))
        assertFalse(RotaryEventPolicy.isScrollEvent(actionMove))
    }

    // ---------- rawScrollRatio ----------

    @Test
    fun 优先取AXIS_SCROLL() {
        assertEquals(-1f, RotaryEventPolicy.rawScrollRatio(-1f, 0f), 0f)
        assertEquals(2f, RotaryEventPolicy.rawScrollRatio(2f, -3f), 0f)
    }

    @Test
    fun AXIS_SCROLL为零时回落AXIS_VSCROLL() {
        // 把滚动量放在 VSCROLL 上的 ROM/滚轮：回落前恒为 0，回落才有位移
        assertEquals(-1f, RotaryEventPolicy.rawScrollRatio(0f, -1f), 0f)
    }

    @Test
    fun 两轴都为零时没有位移() {
        assertEquals(0f, RotaryEventPolicy.rawScrollRatio(0f, 0f), 0f)
    }

    // ---------- pixelDelta ----------

    @Test
    fun 像素位移按灵敏度线性放大() {
        // 基准倍率由调用方给：没接可调参数时用中性值 1，接了就用调用方传入的倍率
        assertEquals(1, RotaryEventPolicy.pixelDelta(-1f, 1f, 1f))
        assertEquals(-1, RotaryEventPolicy.pixelDelta(1f, 1f, 1f))
        assertEquals(1, RotaryEventPolicy.pixelDelta(-1f, 1f, 0.5f))
        assertEquals(6, RotaryEventPolicy.pixelDelta(-1f, 1f, 2f, 3f))
    }

    @Test
    fun 滚动因子参与换算() {
        assertEquals(1, RotaryEventPolicy.pixelDelta(-1f, 0.5f, 1f))
        // 0.2：-(-1)×0.2×2 = 0.4 → 四舍五入 0，即「滚了但不足 1 像素」→ 不消费事件
        assertEquals(0, RotaryEventPolicy.pixelDelta(-1f, 0.2f, 1f))
    }

    @Test
    fun 灵敏度为零时位移为零() {
        assertEquals(0, RotaryEventPolicy.pixelDelta(-1f, 1f, 0f))
    }

    // ---------- shouldConsume ----------

    @Test
    fun 位移为零时不消费事件() {
        // 关键回归点：26.11.07 之前控件级 handle() 在 dy==0 时仍 return true，
        // 事件被吞、画面不动，父级与 DecorView 兜底接不到 —— 与「表冠不适配」同现象
        assertFalse(RotaryEventPolicy.shouldConsume(0))
    }

    @Test
    fun 位移非零时消费事件() {
        assertTrue(RotaryEventPolicy.shouldConsume(2))
        assertTrue(RotaryEventPolicy.shouldConsume(-3))
    }

    // ---------- shouldConsumeAfterFramework（issue #21） ----------

    @Test
    fun 框架自己说处理了就吞事件() {
        // NestedScrollView / ScrollView 滚完返回 true，再冒泡给兜底就是「叠加」
        assertTrue(RotaryEventPolicy.shouldConsumeAfterFramework(frameworkHandled = true, frameworkMoved = true))
        assertTrue(RotaryEventPolicy.shouldConsumeAfterFramework(frameworkHandled = true, frameworkMoved = false))
    }

    @Test
    fun 框架滚了却说没处理时也要吞() {
        // RecyclerView.onGenericMotionEvent（androidx 1.3.2，RecyclerView.java:3985）恒 return false，
        // 只靠返回值判断会把「已经滚过」当成「没处理」，于是兜底再滚一遍 = 反馈里的叠加
        assertTrue(RotaryEventPolicy.shouldConsumeAfterFramework(frameworkHandled = false, frameworkMoved = true))
    }

    @Test
    fun 框架没动才轮到补位() {
        assertFalse(RotaryEventPolicy.shouldConsumeAfterFramework(frameworkHandled = false, frameworkMoved = false))
    }

    // ---------- topUpDelta（反馈 #132：系统优先模式下补足差额，而不是整段吞掉） ----------

    /** 反馈 #132 的实机参数：density 2.4（384dpi），64dp 的竖直滚动缩放值 = 153.6px。 */
    private val scrollFactor = 153.6f

    /** 反馈 #132 日志里的一格滚动量（`axisScroll=-0.0524`）。 */
    private val oneNotchRatio = -0.0524f

    @Test
    fun 框架一点没滚时整段由App给() {
        // 1789a853 的补位：AXIS_VSCROLL 的 ROM、或事件根本没沿焦点链到容器
        assertEquals(16, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = 0))
        assertEquals(-16, RotaryEventPolicy.topUpDelta(targetDy = -16, frameworkDelta = 0))
    }

    @Test
    fun 框架滚不够时只补差额() {
        // 反馈 #132 的两个算例（target = 16px，见下面 systemFirstTargetDelta 的用例）：
        // 详情页 NestedScrollView 用主题的 listPreferredItemHeight≈48dp → 框架只给 6px，补 10px；
        // 列表页 ScrollView/RecyclerView 用 config_verticalScrollFactor=64dp → 框架给 8px，补 8px
        assertEquals(10, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = 6))
        assertEquals(8, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = 8))
        assertEquals(-10, RotaryEventPolicy.topUpDelta(targetDy = -16, frameworkDelta = -6))
    }

    @Test
    fun 框架滚够了一分都不补() {
        // issue #21 那类「框架本来就滚得比 App 多」的机型：必须与改动前完全一致，绝不能叠加
        assertEquals(0, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = 16))
        assertEquals(0, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = 24))
        assertEquals(0, RotaryEventPolicy.topUpDelta(targetDy = -16, frameworkDelta = -40))
    }

    @Test
    fun 框架方向相反时按整段补() {
        // 框架把这一格吃掉时方向是反的（正在回弹/惯性）：若照符号相减会互相抵消，
        // 手感上等于丢了半格，所以按整段补
        assertEquals(16, RotaryEventPolicy.topUpDelta(targetDy = 16, frameworkDelta = -4))
        assertEquals(-16, RotaryEventPolicy.topUpDelta(targetDy = -16, frameworkDelta = 4))
    }

    @Test
    fun 目标为零时不补() {
        // 与 shouldConsume 同一语义：算出 0 就不该有动作
        assertEquals(0, RotaryEventPolicy.topUpDelta(targetDy = 0, frameworkDelta = 0))
        assertEquals(0, RotaryEventPolicy.topUpDelta(targetDy = 0, frameworkDelta = 8))
    }

    @Test
    fun 框架位移加补位恒等于目标() {
        // 「同一次手势不被算两次」的核心断言：框架滚的那份被如实抵扣掉
        val target = 16
        for (framework in listOf(0, 2, 6, 8, 16)) {
            assertEquals(target, framework + RotaryEventPolicy.topUpDelta(target, framework))
        }
    }

    // ---------- systemFirstTargetDelta（反馈 #132：目标口径 = 开启表冠适配时的距离） ----------

    @Test
    fun 系统优先的目标口径等于开启适配时的位移() {
        assertEquals(
            RotaryEventPolicy.pixelDelta(oneNotchRatio, scrollFactor, 1f),
            RotaryEventPolicy.systemFirstTargetDelta(oneNotchRatio, scrollFactor, 1f)
        )
        // 调用方传入基准倍率时，目标位移就按同一倍率放大
        assertEquals(
            RotaryEventPolicy.pixelDelta(oneNotchRatio, scrollFactor, 1f, 3f),
            RotaryEventPolicy.systemFirstTargetDelta(oneNotchRatio, scrollFactor, 1f, 3f)
        )
        // 没有可调参数时按中性倍率 1 换算
        assertEquals(8, RotaryEventPolicy.systemFirstTargetDelta(oneNotchRatio, scrollFactor, 1f))
    }

    @Test
    fun 系统优先的目标口径仍然吃灵敏度() {
        // 目标只是「同一条换算 × 缩放系数」，倍率语义与 App 先接管一致
        assertEquals(4, RotaryEventPolicy.systemFirstTargetDelta(oneNotchRatio, scrollFactor, 0.5f))
        assertEquals(0, RotaryEventPolicy.systemFirstTargetDelta(oneNotchRatio, scrollFactor, 0f))
    }

    // ---------- clampToViewport（反馈 #235：灵敏度填到 700 时「一卡一卡、粘住」） ----------

    @Test
    fun 一屏封顶不放过跨屏位移() {
        // 4 Pro 的可视高：378×496 的屏，扣除系统栏后约 496px
        val viewport = 496
        // 灵敏度 700、滚轮一格 -16 的极端值：7000px ≫ 一屏
        assertEquals(-viewport, RotaryEventPolicy.clampToViewport(-7000, viewport))
        assertEquals(viewport, RotaryEventPolicy.clampToViewport(7000, viewport))
    }

    @Test
    fun 一屏以内的位移原样保留() {
        val viewport = 496
        // 慢转的几像素、列表的一整格、刚好一屏——都不该被动过
        assertEquals(-8, RotaryEventPolicy.clampToViewport(-8, 496))
        assertEquals(-32, RotaryEventPolicy.clampToViewport(-32, 496))
        assertEquals(viewport, RotaryEventPolicy.clampToViewport(viewport, viewport))
    }

    @Test
    fun 量不出可视高时不封顶() {
        // 布局还没完成（height==0）或内容比容器还窄时，封顶会误伤首屏手势，此时原样放行
        assertEquals(-7000, RotaryEventPolicy.clampToViewport(-7000, 0))
        assertEquals(-7000, RotaryEventPolicy.clampToViewport(-7000, -12))
    }

    @Test
    fun 零位移不受封顶影响() {
        assertEquals(0, RotaryEventPolicy.clampToViewport(0, 496))
    }

    // ---------- shouldEmitHaptic（统一表冠震动节流） ----------

    @Test
    fun 首次和达到间隔后允许震动反馈() {
        assertEquals(true, RotaryEventPolicy.shouldEmitHaptic(-1L, 100L))
        assertEquals(true, RotaryEventPolicy.shouldEmitHaptic(100L, 100L + RotaryEventPolicy.ROTARY_HAPTIC_INTERVAL_MS))
        assertEquals(true, RotaryEventPolicy.shouldEmitHaptic(100L, 1000L))
    }

    @Test
    fun 间隔内重复表冠事件不触发震动() {
        assertEquals(false, RotaryEventPolicy.shouldEmitHaptic(100L, 100L))
        assertEquals(false, RotaryEventPolicy.shouldEmitHaptic(100L, 100L + RotaryEventPolicy.ROTARY_HAPTIC_INTERVAL_MS - 1L))
    }

    @Test
    fun 时钟回拨时重置并允许震动() {
        assertEquals(true, RotaryEventPolicy.shouldEmitHaptic(500L, 100L))
    }
}
