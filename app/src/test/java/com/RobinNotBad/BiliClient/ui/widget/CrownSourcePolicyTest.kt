package com.RobinNotBad.BiliClient.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CrownSourcePolicy] 的纯 JVM 单测：认来源、滚轮换算、兼容模式下要不要自己接管。
 *
 * 这层不碰 android.jar，也就不用 Robolectric；数值写实参，由调用方决定封顶格数。
 */
class CrownSourcePolicyTest {

    /** `MotionEvent.ACTION_SCROLL`。 */
    private val actionScroll = 8

    /** `MotionEvent.ACTION_MOVE`。 */
    private val actionMove = 2

    /** `InputDevice.SOURCE_ROTARY_ENCODER`（0x00400000 | SOURCE_CLASS_NONE）。 */
    private val sourceRotary = 0x00400000

    /** `InputDevice.SOURCE_TOUCHSCREEN`（0x00001002，pointer 类）。 */
    private val sourceTouchscreen = 0x1002

    /** `InputDevice.SOURCE_MOUSE`（0x00002002，pointer 类）——表冠被 ROM 报成滚轮时就是它。 */
    private val sourceMouse = 0x2002

    /** `InputDevice.SOURCE_MOUSE_RELATIVE`（0x00020002，pointer 类）——注意与上一条差一位，别写混。 */
    private val sourceMouseRelative = 0x00020002

    // ---------- kindOf：认不认得出这一格 ----------

    @Test
    fun 编码器来源判成编码器() {
        assertEquals(CrownSourcePolicy.ENCODER, CrownSourcePolicy.kindOf(actionScroll, sourceRotary))
    }

    @Test
    fun 鼠标滚轮来源判成滚轮() {
        // 现场是这样的：action 仍是 ACTION_SCROLL，source 却是 SOURCE_MOUSE
        assertEquals(CrownSourcePolicy.WHEEL, CrownSourcePolicy.kindOf(actionScroll, sourceMouse))
    }

    @Test
    fun 相对位移鼠标也判成滚轮() {
        // SOURCE_MOUSE 是 0x00002002、SOURCE_MOUSE_RELATIVE 是 0x00020002，差一位；两种都要认
        assertEquals(
            CrownSourcePolicy.WHEEL,
            CrownSourcePolicy.kindOf(actionScroll, sourceMouseRelative)
        )
    }

    @Test
    fun 触屏来源不判成表冠() {
        // 触屏拖拽的 ACTION_SCROLL 不是表冠；0x1002 与两个鼠标掩码相与都只剩 0x2，不该被认成滚轮
        assertEquals(CrownSourcePolicy.NONE, CrownSourcePolicy.kindOf(actionScroll, sourceTouchscreen))
    }

    @Test
    fun 没有来源位时不判成表冠() {
        assertEquals(CrownSourcePolicy.NONE, CrownSourcePolicy.kindOf(actionScroll, 0))
    }

    @Test
    fun 动作不是滚动时不判成表冠() {
        assertEquals(CrownSourcePolicy.NONE, CrownSourcePolicy.kindOf(actionMove, sourceRotary))
        assertEquals(CrownSourcePolicy.NONE, CrownSourcePolicy.kindOf(actionMove, sourceMouse))
    }

    @Test
    fun 同时带表冠位与指针位时按编码器算() {
        // 编码器优先：真实编码器即使叠了 SOURCE_CLASS_POINTER 也走编码器口径，不让手感回退
        assertEquals(
            CrownSourcePolicy.ENCODER,
            CrownSourcePolicy.kindOf(actionScroll, sourceRotary or 0x0002)
        )
    }

    // ---------- wheelScrollDelta：保留量级，按调用方给的格数封顶 ----------

    @Test
    fun 一格滚轮按一倍滚动系数换算() {
        // factor 50、灵敏度 1.0：一格就是 50px。方向用滚动的语义（内容上移 = 负值），
        // 与 RotaryEventPolicy.pixelDelta 的符号约定保持一致。
        assertEquals(-50, CrownSourcePolicy.wheelScrollDelta(1f, 50f, 1f, 2f))
        assertEquals(50, CrownSourcePolicy.wheelScrollDelta(-1f, 50f, 1f, 2f))
    }

    @Test
    fun 快转的整格量按量级放大但单事件封顶() {
        // 量级要保留（抹成 ±1 就是「表冠失效」），但要封顶，否则一个事件就能跳满屏。
        assertEquals(-100, CrownSourcePolicy.wheelScrollDelta(16f, 50f, 1f, 2f))
        assertEquals(100, CrownSourcePolicy.wheelScrollDelta(-16f, 50f, 1f, 2f))
        // 量级在封顶以内仍原样保留
        assertEquals(-100, CrownSourcePolicy.wheelScrollDelta(2f, 50f, 1f, 2f))
    }

    @Test
    fun 封顶格数为一时整格量与细量都只算一格上限() {
        assertEquals(-50, CrownSourcePolicy.wheelScrollDelta(16f, 50f, 1f, 1f))
        assertEquals(50, CrownSourcePolicy.wheelScrollDelta(-16f, 50f, 1f, 1f))
        assertEquals(-50, CrownSourcePolicy.wheelScrollDelta(1f, 50f, 1f, 1f))
    }

    @Test
    fun 滚轮一格不走基准倍率() {
        // 守住「不乘基准倍率」这个决定：滚轮一格对齐框架口径（factor × 1），
        // 编码器一格才走 pixelDelta 的倍率（这里的 3 只是任取一个调用方倍率）。
        val factor = 50f
        val encoder = RotaryEventPolicy.pixelDelta(1f, factor, 1f, 3f)
        val wheel = CrownSourcePolicy.wheelScrollDelta(1f, factor, 1f, 2f)
        assertEquals(encoder / 3, wheel)
    }

    @Test
    fun 细量按比例换算而不是被当成整格() {
        // 触控板式 / 部分 ROM 的连续小量（|量| < 0.9）同样由 App 换算，不能整段交回框架。
        assertEquals(-10, CrownSourcePolicy.wheelScrollDelta(0.2f, 50f, 1f, 2f))
        assertEquals(-10, CrownSourcePolicy.wheelScrollDelta(0.2f, 50f, 1f, 1f))
    }

    @Test
    fun 细量乘灵敏度按比例放大且不在这里兜灵敏度() {
        // 公式对细量与整格量是同一套；灵敏度的上下限由读取方负责，不在这里偷偷加系数。
        assertEquals(-80, CrownSourcePolicy.wheelScrollDelta(0.2f, 50f, 8f, 2f))
    }

    @Test
    fun 细量不足半像素时算成零() {
        // 算成 0 不是错误：shouldConsume 会因此把事件交回框架，不至于「吃掉却不滚」。
        assertEquals(0, CrownSourcePolicy.wheelScrollDelta(0.01f, 50f, 1f, 2f))
    }

    @Test
    fun 方向为零或灵敏度为零时不产生位移() {
        assertEquals(0, CrownSourcePolicy.wheelScrollDelta(0f, 50f, 1f, 2f))
        assertEquals(0, CrownSourcePolicy.wheelScrollDelta(1f, 50f, 0f, 2f))
        assertEquals(0, CrownSourcePolicy.wheelScrollDelta(1f, 50f, -1f, 2f))
        assertEquals(0, CrownSourcePolicy.wheelScrollDelta(1f, 50f, 1f, 0f))
    }

    // ---------- needsCompatWheelFallback：兼容模式要不要自己接管这一格 ----------

    @Test
    fun 滚轮源且框架唯一会读的轴没有量时接管() {
        // 现场：表冠被当鼠标滚轮报，量在 AXIS_VSCROLL 上，AXIS_SCROLL 恒为 0，
        // 框架实现就靠这一根轴换算 → 框架必然不动，只能自己滚。
        assertTrue(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.WHEEL, 0f))
    }

    @Test
    fun 滚轮源但轴上有量时交给框架() {
        // 有量意味着这一版框架真会处理（部分 ROM 把滚轮量同时写在两根轴上），接管就会双倍速。
        assertFalse(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.WHEEL, -1f))
        assertFalse(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.WHEEL, -0.01f))
        assertFalse(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.WHEEL, 0.2f))
    }

    @Test
    fun 非滚轮来源一律不接管() {
        // 编码器机型框架根本不认，走老的 handle / handleSystemFirst，
        // 这条兜底只管「号称交给框架、框架却不处理」的那一类；NONE 更不该被它吞。
        assertFalse(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.ENCODER, 0f))
        assertFalse(CrownSourcePolicy.needsCompatWheelFallback(CrownSourcePolicy.NONE, 0f))
    }
}
